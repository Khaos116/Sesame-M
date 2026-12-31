"""Compiles the production CaptchaWindowGuard against stub android classes: a captcha dialog raised while the
host is in background is cancelled, leftovers older than 60s are cleared on return, foreground and fresh ones stay."""
from pathlib import Path
import re, subprocess, sys, tempfile
sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/java/io/github/aw1y2z/sesame"
PKG = "io.github.aw1y2z.sesame"
stubs = {
    "android.app.ActivityManager": "public class ActivityManager {public static int importance;public static boolean fail;public static class RunningAppProcessInfo {public static final int IMPORTANCE_FOREGROUND=100;public int importance;}"
        "public static void getMyMemoryState(RunningAppProcessInfo i){if(fail)throw new IllegalStateException();i.importance=importance;}}",
    "android.app.Dialog": "public class Dialog {public boolean showing=true,cancelable=true;public int cancels;public android.view.View decor=new android.view.View();public boolean isShowing(){return showing;}"
        "public void cancel(){cancels++;if(cancelable)showing=false;}public void dismiss(){showing=false;}public android.view.Window getWindow(){return new android.view.Window(decor);}}",
    "android.view.Window": "public class Window {final View v;public Window(View v){this.v=v;}public View peekDecorView(){return v;}}",
    "android.view.View": "public class View {public static final int VISIBLE=0;public View root;public View getRootView(){return root==null?this:root;}public boolean hasWindowFocus(){return true;}public int getVisibility(){return 0;}public int getWidth(){return 1;}public int getHeight(){return 1;}public ViewGroup.LayoutParams getLayoutParams(){return null;}}",
    "android.view.ViewGroup": "public class ViewGroup extends View {public static class LayoutParams {}}",
    "android.view.WindowManager": "public interface WindowManager {class LayoutParams extends ViewGroup.LayoutParams {public int type,flags;public float alpha;}}",
    "android.view.WindowManagerGlobal": "public class WindowManagerGlobal {public static WindowManagerGlobal getInstance(){return new WindowManagerGlobal();}public String[] getViewRootNames(){return new String[]{\"overlay\"};}public View getRootView(String n){return new View();}}",
    "android.os.SystemClock": "public class SystemClock {public static long now=1000;public static long elapsedRealtime(){return now;}}",
    PKG + ".data.AppConfig": "public class AppConfig {public static boolean risk;public static boolean shouldRiskForeground(){return risk;}}",
    PKG + ".util.Log": "public class Log {public static java.util.List<String> lines=new java.util.ArrayList<>();public static void freeze(String s){lines.add(s);}public static void err(String t,String s,Throwable e){throw new AssertionError(s,e);}}",
    PKG + ".hook.MainThreadWatchdog": "class MainThreadWatchdog {static String uiState(){return \"state\";}}",
    PKG + ".hook.SimplePageManager": "class SimplePageManager {static class H {java.util.List<Runnable> q=new java.util.ArrayList<>();void post(Runnable r){q.add(r);}void postDelayed(Runnable r,long d){q.add(r);}void run(){java.util.List<Runnable> c=q;q=new java.util.ArrayList<>();c.forEach(Runnable::run);}}"
        "static H handler=new H();static java.util.List<java.lang.ref.WeakReference<android.app.Dialog>> dialogs=new java.util.ArrayList<>();static java.util.List<java.lang.ref.WeakReference<android.app.Dialog>> getDialogs(){return dialogs;}}",
    PKG + ".hook.PuzzleCaptchaSolver": "class PuzzleCaptchaSolver {static String topPage(android.view.View v){return \" page=x\";}}",
    PKG + ".hook.GuardCheck": r'''public class GuardCheck {
 static void bg(boolean b){android.app.ActivityManager.importance=b?325:100;}
 static android.app.Dialog dialog(){android.app.Dialog d=new android.app.Dialog();SimplePageManager.dialogs.add(new java.lang.ref.WeakReference<>(d));return d;}
 static void back(long ms){android.os.SystemClock.now+=ms;bg(false);CaptchaWindowGuard.onForeground();}
 public static void main(String[] a){
  android.app.Dialog d=dialog();bg(false);assert !CaptchaWindowGuard.onDialogShown(d);SimplePageManager.handler.run();assert d.showing:"foreground captcha belongs to the user";
  bg(true);android.app.ActivityManager.fail=true;assert !CaptchaWindowGuard.onDialogShown(d)&&d.showing:"unknown state must not close";android.app.ActivityManager.fail=false;
  assert CaptchaWindowGuard.onDialogShown(d)&&d.showing:"close only after show() returned";SimplePageManager.handler.run();assert !d.showing&&d.cancels==1:"cancel like the back key";
  android.app.Dialog stubborn=dialog();stubborn.cancelable=false;CaptchaWindowGuard.onDialogShown(stubborn);SimplePageManager.handler.run();assert !stubborn.showing;
  io.github.aw1y2z.sesame.data.AppConfig.risk=true;android.app.Dialog kept=dialog();assert !CaptchaWindowGuard.onDialogShown(kept);SimplePageManager.handler.run();
  back(5000);assert kept.showing:"fresh captcha stays solvable";back(60000);assert !kept.showing:"stale captcha is cleared on return";
  bg(true);android.app.Dialog host=dialog(),other=dialog();android.view.View web=new android.view.View(),page=new android.view.View();web.root=host.decor;
  CaptchaWindowGuard.onRiskPage(web);CaptchaWindowGuard.onRiskPage(page);back(61000);assert !host.showing&&other.showing:"only the dialog holding the risk page is closed";
  SimplePageManager.handler.run();java.util.List<String> l=io.github.aw1y2z.sesame.util.Log.lines;
  assert l.stream().filter(s->s.startsWith("后台打开风控验证页")).count()==1:"stack once per process";
  assert l.stream().anyMatch(s->s.startsWith("回到前台")&&s.contains("overlay")):"window dump missing";
  l.clear();android.os.SystemClock.now+=600000;for(int i=0;i<7;i++)CaptchaWindowGuard.onUserInput();android.os.SystemClock.now+=9000;CaptchaWindowGuard.onUserInput();SimplePageManager.handler.run();assert l.isEmpty():"normal use must not log";
  for(int i=0;i<30;i++)CaptchaWindowGuard.onUserInput();SimplePageManager.handler.run();assert l.size()==1&&l.get(0).startsWith("连续点击")&&l.get(0).contains("page=x"):"one report per frantic tapping "+l;
  System.out.println("PASS background captcha cancelled, stale leftovers cleared, foreground/fresh/unknown kept, window dump written");
 }}''',
}
page = (SRC / "hook/SimplePageManager.java").read_text(encoding="utf-8")
assert re.search(r"startedActivityCount\+\+ == 0\)\s*\{\s*CaptchaWindowGuard\.onForeground\(\)", page)
assert "CaptchaWindowGuard.onDialogShown(dialog)" in (SRC / "hook/CaptchaHook.java").read_text(encoding="utf-8")
assert 'CaptchaWindowGuard.close(dialog, "可屏蔽提示")' in (SRC / "hook/CaptchaHook.java").read_text(encoding="utf-8")
assert "CaptchaWindowGuard.onRiskPage(param.thisObject)" in (SRC / "hook/H5RiskTrigger.java").read_text(encoding="utf-8")
# Android 的 ICU 正则不接受未转义的 }，桌面 JVM 却能通过，只能静态拦
for path in SRC.rglob("*.java"):
    for literal in re.findall(r'(?:matches|compile|replaceAll|replaceFirst|split)\(\s*"((?:[^"\\]|\\.)*)"', path.read_text(encoding="utf-8")):
        bare = re.sub(r"\\\\.|\[(?:\\\\.|[^\]])*\]|\{\d+(?:,\d*)?\}", "", literal)
        assert "}" not in bare, f"{path.name}: unescaped }} in regex {literal}"
with tempfile.TemporaryDirectory(prefix="sesame-captcha-guard-") as tmp:
    files = []
    for name, body in stubs.items():
        file = Path(tmp) / (name.replace(".", "/") + ".java")
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text("package " + name.rsplit(".", 1)[0] + ";\n" + body, encoding="utf-8")
        files.append(str(file))
    files.append(str(SRC / "hook/CaptchaWindowGuard.java"))
    subprocess.run(["javac", "-J-Duser.language=en", "-encoding", "UTF-8", "-d", tmp, *files], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp, PKG + ".hook.GuardCheck"], check=True, timeout=60)
