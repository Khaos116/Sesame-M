"""Static guard: the host main-thread watchdog must stay a diagnostic, never a new failure mode.

It exists because the module's own logs cannot see the host's UI: a user hit "come back from
background,画面和 gif 正常 but touch and back are both dead, only killing the app helps" and the
logs of that night showed healthy module threads, no leftover captcha dialog and no injected
touch -- i.e. nothing. The watchdog pings the host main thread from a worker and, when the ping
is not answered, writes the main thread's stack plus the UI state to the error log, which is what
tells a blocked main thread apart from a dead window.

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
assert "Log.error(" in report, "the stack belongs in the error log, where the user collects it"
assert "catch (Throwable t)" in report, "failing to read the stack must still leave the report"

ui = DOG[DOG.index("/** 顶层 Activity"):]
for needle in ("isAppForeground()", "getTopActivity()", "hasWindowFocus()", "showingDialogs()"):
    assert needle in ui, f"the UI snapshot must report {needle}: it is what separates a blocked main thread from a dead window"
assert ui.count("catch (Throwable") >= 2, "every part of the snapshot must survive the others failing"

assert "MainThreadWatchdog.start();" in HOOK, "the watchdog must actually be started from ApplicationHook"
hook_start = HOOK.index("MainThreadWatchdog.start();")
assert "catch (Throwable t)" in HOOK[hook_start:hook_start + 400], \
    "a watchdog that fails to start must not stop module initialization"

assert "WeakReference<Dialog>" in CAPTCHA and "showingDialogs()" in CAPTCHA, \
    "CaptchaHook must track shown dialogs weakly so the snapshot can list the ones still showing"
shown = CAPTCHA[CAPTCHA.index("static List<WeakReference<Dialog>> showingDialogs()"):]
assert "dialog.isShowing()" in shown[:900], "report only dialogs that are still showing"
assert "seenDialogs.remove(ref)" in shown[:900], "drop collected and closed dialogs, or the list grows forever"

print("PASS main-thread watchdog: daemon probe, bounded wait, throttled stack dump, UI snapshot")
