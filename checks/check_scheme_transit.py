"""Static guard: the alipays:// transit page (SchemeLauncherActivity) must never strand a
transparent, touch-eating window on top of the host.

Regression: the ongoing notification's content intent was
`alipays://platformapi/startapp?appId=` (empty appId). Alipay could not route it, so the transit
page never finished; because the module also forces it translucent, it sat on top of the real UI
-- the page below stayed visible (only paused, not stopped) and kept animating, while every touch
went to the empty window. Two guards here: the notification must not launch the host via a scheme
at all, and the translucent theme plus the finish() fallback must only apply to the transit page
the module itself started (that page is global: external apps, auth and payment flows use it too,
and killing a slow cold-start route would break them).

Same bug class, second site: showVerification() used to hand-build `ACTION_VIEW` aimed straight at
`AlipayLogin` (the splash) with no data and only FLAG_ACTIVITY_NEW_TASK. The splash cannot route
that, so it stacks on top and never finishes -- and a splash swallows Back too, which is why touch
*and* Back died together while the page below kept animating. It must use the launcher intent, so
the existing task is brought forward instead of a second splash being pushed on top.
"""
from pathlib import Path
import sys

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parent.parent
HOOK = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/hook/ApplicationHook.java").read_text(encoding="utf-8")
NOTIFY = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/NotificationUtil.java").read_text(encoding="utf-8")

# 1. The notification brings the host up through its launcher intent, never through a scheme.
start = NOTIFY.index("public static void start(Context context)")
end = NOTIFY.index("\n    }\n", start)
body = NOTIFY[start:end]
code = "\n".join(line for line in body.splitlines() if not line.strip().startswith("//"))
assert "getLaunchIntentForPackage" in body, \
    "the ongoing notification must launch the host with getLaunchIntentForPackage, not a scheme"
assert "alipays://" not in code, \
    "no alipays:// in the notification intent: an unroutable scheme strands the transit page on top"
assert "FLAG_ACTIVITY_NEW_TASK" in body, "notification intent needs FLAG_ACTIVITY_NEW_TASK"

# 2. Theme override and the finish() fallback are gated on the module's own scheme launch.
hook_start = HOOK.index('"com.alipay.mobile.quinox.SchemeLauncherActivity", classLoader, "onCreate"')
hook_end = HOOK.index('Log.err(TAG, "hook SchemeLauncherActivity err:", t);', hook_start)
hook = HOOK[hook_start:hook_end]
theme = hook.index("setTheme(android.R.style.Theme_Translucent_NoTitleBar)")
assert "claimSchemeTransit()" in hook[:theme], \
    "only make the transit page translucent when the module itself started it"
finish = hook.index("transit.finish()")
assert "claimedSchemeTransit.get() != param.thisObject" in hook[:finish], \
    "only finish() the transit page the module claimed; other callers' routing may be slow"
assert "postDelayed" in hook[:finish] and "SCHEME_TRANSIT_TIMEOUT_MS" in hook, "the fallback finish() must be delayed, not immediate"
assert "WeakReference<Activity> transitRef" in hook, \
    "hold the transit page weakly: the delayed fallback must not keep a destroyed Activity alive"

claim_start = HOOK.index("private static synchronized boolean claimSchemeTransit()")
claim = HOOK[claim_start:HOOK.index("\n    }\n", claim_start)]
assert "SCHEME_TRANSIT_CLAIM_WINDOW_MS" in claim, "a claim must expire; a stale one would hit someone else's page"
assert "schemeTransitExpectAt = 0L" in claim, "one scheme launch claims at most one transit page"

scheme_start = HOOK.index("private static boolean startProfileScheme(")
scheme = HOOK[scheme_start:HOOK.index("\n    }\n", scheme_start)]
assert scheme.index("schemeTransitExpectAt = System.currentTimeMillis()") < scheme.index("startActivity("), \
    "mark the expected transit page before starting the activity, or the hook runs first and misses it"
assert "schemeTransitExpectAt = 0L" in scheme, \
    "clear the mark when startActivity fails, or a later unrelated transit page gets claimed"

# 3. Bringing the host forward reuses its launcher intent; a hand-built ACTION_VIEW at the splash
#    stacks a window that eats both touch and Back.
verify_start = HOOK.index("public static void showVerification()")
verify = HOOK[verify_start:HOOK.index("private static Intent foregroundIntent(")]
assert "foregroundIntent(" in verify, "showVerification must go through the shared foreground intent"
assert "ACTION_VIEW" not in verify, \
    "no ACTION_VIEW at AlipayLogin: the splash cannot route it, stays on top and swallows touch and Back"

fg_start = HOOK.index("private static Intent foregroundIntent(")
fg = HOOK[fg_start:HOOK.index("\n    }\n", fg_start)]
assert "getLaunchIntentForPackage" in fg, "bring the host forward the way the launcher icon does"
assert "FLAG_ACTIVITY_NEW_TASK" in fg, "starting an activity from a non-activity context needs NEW_TASK"
assert "FLAG_ACTIVITY_CLEAR_TOP" in fg and "FLAG_ACTIVITY_RESET_TASK_IF_NEEDED" in fg, \
    "the fallback names the splash directly, so it must not add a second instance on top of the task"

print("PASS host foreground launches: launcher-intent notification and verification, module-scoped transit page")
