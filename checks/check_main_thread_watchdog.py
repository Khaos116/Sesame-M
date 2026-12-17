"""Static guard: the host main-thread watchdog must stay a diagnostic, never a new failure mode.

It exists because the module's own logs cannot see the host's UI: a user hit "come back from
background,画面和 gif 正常 but touch and back are both dead, only killing the app helps" and the
logs of that night showed healthy module threads, no leftover captcha dialog and no injected
touch -- i.e. nothing. The watchdog pings the host main thread from a worker and, when the ping
is not answered, writes the main thread's stack plus the UI state to its own freeze log, which is
what tells a blocked main thread apart from a dead window. Its own file, unconditional and
separate from every log switch, is what the user hands over after a freeze.

Guards: it must not run on the main thread, must not crash the host, must not spam the log, and
must not keep piling pings onto an already blocked main thread.
"""
from pathlib import Path
import sys

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/java/io/github/aw1y2z/sesame/hook"
DOG = (SRC / "MainThreadWatchdog.java").read_text(encoding="utf-8")
HOOK = (SRC / "ApplicationHook.java").read_text(encoding="utf-8")
CAPTCHA = (SRC / "CaptchaHook.java").read_text(encoding="utf-8")

start = DOG[DOG.index("static synchronized void start()"):DOG.index("private static void loop()")]
assert "setDaemon(true)" in start, "the watchdog thread must be a daemon: it must never hold the process up"
assert "worker.isAlive()" in start, "start() must be idempotent; it is called on every module init"

loop = DOG[DOG.index("private static void loop()"):DOG.index("private static void probe(")]
assert "Thread.sleep(PING_INTERVAL_MS)" in loop, "probe on an interval, not in a busy loop"
assert "catch (Throwable t)" in loop, "a diagnostic must never crash the host process"
assert "Thread.currentThread().interrupt()" in loop, "restore the interrupt flag and stop on interrupt"
# The "watchdog started" line is written from the worker after the first sleep, not from start():
# start() runs inside the host's foreground-service onCreate, where UserIdMap.getCurrentUid() is
# still null, so the line would land in log/default/ and the user would never find it.
assert "Log.freeze(" in loop and "announced" in loop, \
    "announce the watchdog from the worker, after the first sleep, so the line lands in the account's log dir"
assert "Log.record(" not in start and "Log.freeze(" not in start, \
    "start() must not log: the account's log directory is not resolved yet at that point"

probe = DOG[DOG.index("private static void probe("):DOG.index("/** 记一次现场")]
assert "if (!main.post(" in probe, \
    "a Handler.post that returns false means the looper is gone (process dying), not a stall"
assert "pong.await(BLOCK_THRESHOLD_MS, TimeUnit.MILLISECONDS)" in probe, \
    "wait for the pong with a timeout, never indefinitely before reporting"
assert probe.index("report(sentAt)") < probe.index("pong.await();"), \
    "report first, then wait out the stall: that unbounded await is what stops pings piling up"

report = DOG[DOG.index("/** 记一次现场"):DOG.index("/** 顶层 Activity")]
assert "REPORT_COOLDOWN_MS" in report, "throttle the report; a long stall must not flood the log"
assert "Math.min(stack.length, STACK_FRAMES)" in report, "cap the dumped stack"
assert "Log.freeze(" in report, "the stack belongs in the dedicated freeze log, which the user hands over"
assert "catch (Throwable t)" in report, "failing to read the stack must still leave the report"

ui = DOG[DOG.index("/** 顶层 Activity"):]
for needle in ("isAppForeground()", "getTopActivity()", "hasWindowFocus()", "SimplePageManager.getDialogs()"):
    assert needle in ui, f"the UI snapshot must report {needle}: it is what separates a blocked main thread from a dead window"
assert ui.count("catch (Throwable") >= 2, "every part of the snapshot must survive the others failing"

assert "MainThreadWatchdog.start();" in HOOK, "the watchdog must actually be started from ApplicationHook"
hook_start = HOOK.index("MainThreadWatchdog.start();")
assert "catch (Throwable t)" in HOOK[hook_start:hook_start + 400], \
    "a watchdog that fails to start must not stop module initialization"

# The snapshot reads SimplePageManager's dialog list (it hooks android.app.Dialog's constructors,
# dedupes on add and drops collected refs on every read) instead of CaptchaHook keeping a second
# list: a private list would only ever be pruned while reporting, so it would grow for the life of
# the process, and it would see captcha dialogs only.
assert "seenDialogs" not in CAPTCHA, \
    "do not keep a second dialog list in CaptchaHook: it is pruned only when reporting, and misses non-captcha dialogs"
assert "dialog.isShowing()" in ui, "report only dialogs that are still showing"
assert "DIALOG_NAMES_LIMIT" in ui, "cap how many dialog class names one report prints"

# The freeze log must not sit behind a log switch: the first record of a freeze is the whole point,
# and a user who turned the runtime log off would collect nothing.
LOG = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/Log.java").read_text(encoding="utf-8")
freeze = LOG[LOG.index("public static void freeze(String s)"):]
freeze = freeze[:freeze.index("\n    }\n")]
assert "AppConfig" not in freeze, "freeze() must write unconditionally: no log switch may hide a freeze"
assert 'getUserLogger("freeze"' in LOG, "freeze records need their own file, not a shared category"

# Bringing the host to the foreground is the module's only deliberate change to the window stack,
# so it is recorded in the same file: without it the watchdog's snapshot has no timeline to sit in.
verify = HOOK[HOOK.index("public static void showVerification()"):]
verify = verify[:verify.index("private static Intent foregroundIntent(")]
assert "Log.freeze(" in verify, "record the foreground launch in the freeze log, next to the watchdog's snapshot"

# The freeze file is only useful if the user can hand it over, so it is reachable in the app:
# its own row (no switch -- a missed freeze cannot be recovered) and the viewer's share action.
VIEWER = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixLogViewerActivity.kt").read_text(encoding="utf-8")
MAIN = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixMainActivity.kt").read_text(encoding="utf-8")
assert "FREEZE -> FileUtil.getFreezeLogFile()" in VIEWER, "the viewer must resolve the freeze log's file"
assert "logType == LogType.FREEZE" in VIEWER, "the freeze log must be shareable: handing it over is the point"
assert "LogType.FREEZE" in MAIN, "the main page needs a row that opens the freeze log"
assert "enableFreeze" not in MAIN and "clearLog = if (!it) \"freeze\"" not in MAIN, \
    "the freeze log must have no switch and must not be cleared by one"

print("PASS main-thread watchdog: daemon probe, bounded wait, throttled stack dump, UI snapshot, dedicated freeze log")
