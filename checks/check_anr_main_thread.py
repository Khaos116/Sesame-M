"""Static guard: the module's hooks must not do blocking or unbounded work on the host's main
thread. Each assertion below pins one concrete regression that was removed because it could park
Alipay's main thread long enough to ANR (symptom: "退到后台回前台卡死"、"打开支付宝偶发 ANR，杀掉重启就好"):

1. ApplicationHook: the FgBg/front-desk hooks used to call param.callOriginal() on EVERY
   invocation. MiscUtils.isAtFrontDesk(Context) sits in the host's transport layer and is asked
   once per RPC; the host implementation queries ActivityManager (a binder round trip to
   system_server). With the module driving RPCs in the background that is a binder storm, and the
   main thread's own call on resume queues behind it. Now the real value is cached per hooked
   method for REAL_STATE_TTL_MS.
2. PuzzleCaptchaSolver.isEnabled(): AppConfig.shouldAutoPuzzleSlider() is `synchronized` on
   AppConfig.class and its first call migrates the legacy switch -- it reads and Jackson-parses the
   whole config_v2.json, then save()s appConfig.json. It was called from the main thread on every
   XRiver/Nebula resume (armPassive). The main thread now only reads the already-migrated field.
3. MiniProgramHook: the deferred ClassLoader.loadClass listener is on the host's hottest main
   thread path (every class load). It used to be removed only once BOTH target classes had been
   seen, so seeing one (or neither) left it installed for the life of the process. Now it expires.
4. H5RiskTrigger: the startActivity hooks used to build the whole intent text -- including
   intent.getExtras(), which force-unparcels the entire Bundle, plus Bundle.toString() -- before
   any keyword filter. Extras are now read only when the target is an H5/mini-program container.
5. CaptchaTriggerStats.scanActivity(): collecting every TextView's text walks the whole decor tree
   (huge on a mini-program page) and the captcha handler chain reaches it up to 11 times per
   resume, only for record() to drop the result as a duplicate. The throttle now runs first.
"""
from pathlib import Path
import sys

sys.dont_write_bytecode = True
from audit_regressions.run import method

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "app/src/main/java/io/github/aw1y2z/sesame"


def source(relative):
    return (SOURCE / relative).read_text(encoding="utf-8")


# ---- 1. host foreground/background questions are answered from a short-lived cache ----
hook = source("hook/ApplicationHook.java")
assert "private static final long REAL_STATE_TTL_MS" in hook, \
    "the real fg/bg value must be cached; calling the host original on every question is a binder storm"
for state in ("IN_BACKGROUND", "IN_BACKGROUND_WITH_ARG", "IN_BACKGROUND_V2", "AT_FRONT_DESK"):
    assert "RealState " + state + " = new RealState()" in hook, \
        state + " needs its own cache slot: the hooked methods answer different questions"

real_boolean = method("hook/ApplicationHook.java",
                      "    private static Boolean realBoolean(RealState state, XC_MethodHook.MethodHookParam param, String what)")
assert "REAL_STATE_TTL_MS" in real_boolean and "originalBoolean(param, what)" in real_boolean, \
    "realBoolean() must serve from cache inside the TTL and only then call the original"

in_background = method("hook/ApplicationHook.java",
                       "    private static boolean answerInBackgroundQuestion(XC_MethodHook.MethodHookParam param, RealState state)")
front_desk = method("hook/ApplicationHook.java",
                    "    private static boolean answerAtFrontDeskQuestion(XC_MethodHook.MethodHookParam param)")
for body, name in ((in_background, "answerInBackgroundQuestion"), (front_desk, "answerAtFrontDeskQuestion")):
    assert "realBoolean(" in body, name + " must go through realBoolean(), not originalBoolean()"
    assert "originalBoolean(" not in body, name + " must not call the host original directly"
    assert "Looper.getMainLooper()" in body, name + " must still answer honestly on the main thread"
# every hook site passes a distinct cache slot
for marker in ('answerInBackgroundQuestion(param, IN_BACKGROUND)',
               'answerInBackgroundQuestion(param, IN_BACKGROUND_WITH_ARG)',
               'answerInBackgroundQuestion(param, IN_BACKGROUND_V2)',
               'answerAtFrontDeskQuestion(param)'):
    assert marker in hook, "missing hook site: " + marker
print("PASS: fg/bg questions reuse a cached real value instead of calling the original every time")


# ---- 2. the puzzle switch is never migrated (disk read + write) on the main thread ----
is_enabled = method("hook/PuzzleCaptchaSolver.java", "    private static boolean isEnabled()")
assert "AppConfig.INSTANCE.getAutoPuzzleSlider()" in is_enabled, \
    "isEnabled() must read the already-migrated field first (plain field read, takes no lock)"
assert "Looper.myLooper() == Looper.getMainLooper()" in is_enabled, \
    "isEnabled() must detect the main thread before falling back to the migrating call"
main_branch = is_enabled.split("Looper.myLooper() == Looper.getMainLooper()")[1]
assert "WORKER.execute(AppConfig::shouldAutoPuzzleSlider)" in main_branch, \
    "on the main thread the migration must be handed to the worker, not executed inline"
assert "private volatile Boolean autoPuzzleSlider" in source("data/AppConfig.java"), \
    "autoPuzzleSlider is read from the main thread without a lock, so it must be volatile"
print("PASS: puzzle switch migration (config_v2.json read + appConfig.json write) stays off the main thread")


# ---- 3. the ClassLoader.loadClass listener expires ----
mini = source("hook/MiniProgramHook.java")
assert "private static final long DEFERRED_TTL_MS" in mini, \
    "the ClassLoader.loadClass listener must have a lifetime cap"
expire = method("hook/MiniProgramHook.java", "    private static boolean expireDeferredIfStale()")
assert "DEFERRED_TTL_MS" in expire and "unhookDeferred" in expire, \
    "expireDeferredIfStale() must unhook once the cap is reached"
assert "new Thread(MiniProgramHook::unhookDeferred" in expire, \
    "do not unhook inline inside the loadClass callback: that edits the hook chain mid-dispatch"
install_deferred = method("hook/MiniProgramHook.java", "    private static void installDeferredNetworkHook()")
assert "expireDeferredIfStale()" in install_deferred, \
    "the loadClass callback must check for expiry before doing any work"
assert "deferredInstalledAt = System.currentTimeMillis()" in install_deferred, \
    "installDeferredNetworkHook() must stamp the install time the expiry is measured from"
assert "deferredInstalledAt = 0" in method("hook/MiniProgramHook.java",
                                           "    private static void markNetworkHookInstalled(String className)"), \
    "stop the expiry clock once both targeted hooks landed and the listener is gone"
print("PASS: ClassLoader.loadClass listener is time-boxed instead of living for the whole process")


# ---- 4. intent extras are unparcelled only for web containers ----
risk = source("hook/H5RiskTrigger.java")
assert "intentToText" not in risk, \
    "intentToText() unparcelled every intent's extras on the main thread; it must stay removed"
head = method("hook/H5RiskTrigger.java", "    private static String intentHead(Intent intent)")
assert "getExtras" not in head, "intentHead() must stay free of Bundle access"
inspect_intent = method("hook/H5RiskTrigger.java",
                        "    private static void inspectIntent(String source, Intent intent)")
assert "isRiskUrl(head)" in inspect_intent and "looksLikeWebContainer(head)" in inspect_intent, \
    "inspectIntent() must filter on action/data/component before touching extras"
assert inspect_intent.index("looksLikeWebContainer(head)") < inspect_intent.index("intentExtras(intent)"), \
    "the container check has to gate the extras read, not follow it"
extras = method("hook/H5RiskTrigger.java", "    private static String intentExtras(Intent intent)")
assert "instanceof CharSequence" in extras and "StringUtil.truncate" in extras, \
    "only string extras are URLs; everything else just inflates the string"
assert "MAX_EXTRAS_LEN" in extras, "the joined extras string needs a length cap"
assert 'text.contains("http")' in extras and "isRiskUrl(text)" in extras, \
    "Bundle iterates in key order: skip values that look like neither a URL nor a risk fingerprint, or long extras eat the whole budget"
print("PASS: startActivity hooks no longer unparcel every intent's Bundle on the main thread")


# ---- 5. the decor-tree text sweep is throttled before it walks ----
scan = method("hook/CaptchaTriggerStats.java", "    static void scanActivity(Activity activity)")
assert "scanThrottled(via)" in scan, "scanActivity() must throttle before collecting text"
assert scan.index("scanThrottled(via)") < scan.index("collectAllTextViewText"), \
    "throttling after the tree walk saves nothing: the walk is the expensive part"
throttle = method("hook/CaptchaTriggerStats.java", "    private static boolean scanThrottled(String via)")
assert "DEDUP_MS" in throttle and "SCAN_AT" in throttle, \
    "the scan throttle needs its own map: LAST_AT's signature includes the collected text"
print("PASS: captcha stats throttle the decor-tree text sweep before walking it")

# ---- 6. the foreground service teardown runs off the main thread ----
hook_src = source("hook/ApplicationHook.java")
destroy = hook_src.split('"onDestroy"')[1].split('"hook service onDestroy err:"')[0]
assert "new Thread(" in destroy and "Sesame-ServiceDestroy" in destroy, \
    "Service.onDestroy is a main-thread callback: the teardown must be handed to a worker thread"
for call in ("destroyHandler(true)", "FriendWatch.unload()", "Statistics.unload()",
             "NotificationUtil.updateStatusText"):
    assert destroy.index("new Thread(") < destroy.index(call), \
        "%s waits on locks shared with file IO; keep it inside the worker thread" % call
assert destroy.count("serviceEpoch.get()") >= 2, \
    "the deferred teardown must bail out when a new service has already taken over"
assert "synchronized (ApplicationHook.class)" in destroy, \
    "the epoch check and the teardown must be one critical section, on the monitor the new service's initializeHandler also takes"
assert destroy.index("synchronized (ApplicationHook.class)") < destroy.index("destroyHandler(true)"), \
    "entering the monitor after the teardown started leaves the race open"
assert "serviceEpoch.incrementAndGet()" in hook_src, "Service.onCreate has to bump the service epoch"
assert destroy.index("restartSelf(true)") > destroy.index("destroyHandler(true)"), \
    "the restart has to stay ordered after the teardown"
print("PASS: foreground service teardown no longer blocks the host main thread")


print("All main-thread ANR guards passed")
