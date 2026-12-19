"""静态检查：模块主动改变宿主窗口栈的那几个动作，都不许在栈顶留下一个吞触摸的窗口。

起因（通知栏）：常驻通知的 content intent 原来是 `alipays://platformapi/startapp?appId=`（appId 为空）。
支付宝路由不到任何页面，中转页 SchemeLauncherActivity 就不会 finish；模块又把它强制改成透明主题，于是它
透明地压在真正的界面上面——底下的页面只 pause 不 stop，画面和 gif 照常动，手指却点不动。这里管两件事：
通知栏不许用 scheme 拉宿主，透明主题和兜底 finish() 只能作用于模块自己启动的那个中转页（中转页是全局的，
外部应用、授权、支付都走它，误杀一个冷启动慢的路由会把这些全弄坏）。

同一类 bug 的第二处（风控拉前台）：showVerification() 原来手搓不带 data 的 `ACTION_VIEW` 直接点名
`AlipayLogin`（闪屏页），只带 FLAG_ACTIVITY_NEW_TASK。闪屏页路由不到目标就压在栈顶不 finish，而且闪屏页
连返回键一起吞——这就是「触摸和返回同时失效、底下画面照常渲染」的由来。注意 `AlipayLogin` 本身就是支付宝
的 launcher activity，所以 getLaunchIntentForPackage 拿到的 component 和手搓点名它完全一样，光换 action
解决不了问题，必须改成复用栈顶 Activity。

第三处（重登录）：reLogin() 同样用不带 data 的 ACTION_VIEW 点名闪屏页。它和前两处不同，必须真的重开闪屏页
走一遍 onCreate 才能刷新 currentUid，所以只能换成桌面图标那条 intent + CLEAR_TOP，不能复用栈顶。
"""
from pathlib import Path
import sys

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parent.parent
HOOK = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/hook/ApplicationHook.java").read_text(encoding="utf-8")
NOTIFY = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/NotificationUtil.java").read_text(encoding="utf-8")

# 1. 通知栏用桌面图标那条 intent 拉宿主，绝不用 scheme。
start = NOTIFY.index("public static void start(Context context)")
end = NOTIFY.index("\n    }\n", start)
body = NOTIFY[start:end]
code = "\n".join(line for line in body.splitlines() if not line.strip().startswith("//"))
assert "getLaunchIntentForPackage" in body, \
    "常驻通知必须用 getLaunchIntentForPackage 拉宿主，不能用 scheme"
assert "alipays://" not in code, \
    "通知 intent 里不许有 alipays://：路由不到的 scheme 会把中转页留在栈顶"
assert "FLAG_ACTIVITY_NEW_TASK" in body, "通知 intent 需要 FLAG_ACTIVITY_NEW_TASK"
assert "FLAG_ACTIVITY_RESET_TASK_IF_NEEDED" in body, \
    "桌面图标本来就带它；少了它点通知栏会在已有任务之上再叠一个 AlipayLogin"

# 2. 透明主题和兜底 finish() 只认模块自己发起的那次 scheme 启动。
hook_start = HOOK.index('"com.alipay.mobile.quinox.SchemeLauncherActivity", classLoader, "onCreate"')
hook_end = HOOK.index('Log.err(TAG, "hook SchemeLauncherActivity err:", t);', hook_start)
hook = HOOK[hook_start:hook_end]
theme = hook.index("setTheme(android.R.style.Theme_Translucent_NoTitleBar)")
assert "claimSchemeTransit()" in hook[:theme], \
    "只有模块自己启动的中转页才能改成透明主题"
finish = hook.index("transit.finish()")
assert "claimedSchemeTransit.get() != param.thisObject" in hook[:finish], \
    "只 finish() 模块认领的那个中转页；别的调用方路由可能本来就慢"
assert "postDelayed" in hook[:finish] and "SCHEME_TRANSIT_TIMEOUT_MS" in hook, \
    "兜底 finish() 必须延迟执行，不能立即"
assert "WeakReference<Activity> transitRef" in hook, \
    "中转页要弱引用持有：延迟兜底不能让一个已销毁的 Activity 活着"

claim_start = HOOK.index("private static synchronized boolean claimSchemeTransit()")
claim = HOOK[claim_start:HOOK.index("\n    }\n", claim_start)]
assert "SCHEME_TRANSIT_CLAIM_WINDOW_MS" in claim, "认领必须会过期，过期的认领会打到别人的页面上"
assert "schemeTransitExpectAt = 0L" in claim, "一次 scheme 启动最多认领一个中转页"

scheme_start = HOOK.index("private static boolean startProfileScheme(")
scheme = HOOK[scheme_start:HOOK.index("\n    }\n", scheme_start)]
assert scheme.index("schemeTransitExpectAt = System.currentTimeMillis()") < scheme.index("startActivity("), \
    "要在 startActivity 之前打标记，否则 hook 先跑完就错过了"
assert "schemeTransitExpectAt = 0L" in scheme, \
    "startActivity 失败时要清掉标记，否则后面某个不相干的中转页会被认领"

# 3. 拉前台不许点名 AlipayLogin：它既是 launcher activity 也是闪屏页，启动它就会在栈顶叠一个
#    同时吞触摸和返回键的窗口。改成复用栈顶那个 Activity。
verify_start = HOOK.index("public static void showVerification()")
verify = HOOK[verify_start:HOOK.index("private static Intent foregroundIntent(")]
assert "foregroundIntent(" in verify, "showVerification 必须走公用的拉前台 intent"
assert "ACTION_VIEW" not in verify, \
    "不许用 ACTION_VIEW 点名 AlipayLogin：闪屏页路由不到它，会赖在栈顶吞掉触摸和返回键"
assert "SimplePageManager.isAppForeground()" in verify, \
    "已经在前台就没有要做的事；再拉一次只会多叠一层窗口"
assert verify.index("SimplePageManager.isAppForeground()") < verify.index("lastVerificationLaunch <"), \
    "前台判断要放在节流之前，否则一次跳过就白白占掉 10 分钟冷却"

fg_start = HOOK.index("private static Intent foregroundIntent(")
fg = HOOK[fg_start:HOOK.index("\n    }\n", fg_start)]
assert "SimplePageManager.getTopActivity()" in fg and "FLAG_ACTIVITY_SINGLE_TOP" in fg, \
    "复用栈顶 Activity + SINGLE_TOP，命中就只走 onNewIntent，绝不新建实例"
assert "isFinishing()" in fg and "isDestroyed()" in fg, \
    "栈顶是弱引用，可能已经没了；这时要走兜底，不能对着一个死掉的 Activity 发 intent"
assert "launcherIntent(" in fg, "兜底要按桌面图标那条路来"
assert "FLAG_ACTIVITY_NEW_TASK" in fg, "在非 Activity 的 context 上启动 Activity 需要 NEW_TASK"
assert "FLAG_ACTIVITY_RESET_TASK_IF_NEEDED" in fg, \
    "桌面图标本来就带它；少了它系统不做 task reset，照样新建一个闪屏页叠上去"
assert "FLAG_ACTIVITY_CLEAR_TOP" not in fg, \
    "CLEAR_TOP 会把闪屏页之上的页面全清掉，那正好就是卡死时的状态"

# 4. reLogin() 必须真的重开闪屏页走 onCreate 才能刷新 uid，所以不能复用栈顶；但也不许用不带 data 的
#    ACTION_VIEW，不许叠出第二个实例，而且要在同一份卡死日志里留痕。
relogin_start = HOOK.index("public static void reLogin()")
relogin = HOOK[relogin_start:HOOK.index("\n    }\n", relogin_start)]
relogin_code = "\n".join(l for l in relogin.splitlines() if not l.strip().startswith("//"))
assert "FLAG_ACTIVITY_CLEAR_TOP" in relogin, \
    "CLEAR_TOP 保证任务里最多一个 AlipayLogin，而不是每调一次叠一个"
assert "FLAG_ACTIVITY_SINGLE_TOP" not in relogin_code, \
    "加了 SINGLE_TOP 就会复用实例只走 onNewIntent，重登录永远不重走 onCreate"
assert "foregroundIntent(" not in relogin_code, \
    "重登录要重开闪屏页，不能复用栈顶，否则 currentUid 永远不刷新"
assert "ACTION_VIEW" not in relogin_code, \
    "不带 data 的 ACTION_VIEW 支付宝路由不了，闪屏页会赖在栈顶吞掉触摸和返回键"
assert "launcherIntent(" in relogin_code, "重登录走公用的桌面图标 intent"
assert "Log.freeze(" in relogin, \
    "第二个会动窗口栈的动作也要写同一份 freeze 日志，否则卡死时分不清是谁干的"
assert "catch (Throwable" in relogin, \
    "这里的 startActivity 跑在宿主主线程上，不接住异常就是支付宝闪退"

launcher_start = HOOK.index("private static Intent launcherIntent(")
launcher = HOOK[launcher_start:HOOK.index("\n    }\n", launcher_start)]
assert "getLaunchIntentForPackage" in launcher and "FLAG_ACTIVITY_NEW_TASK" in launcher, \
    "公用的启动 intent 就是桌面图标那条：ACTION_MAIN + CATEGORY_LAUNCHER + NEW_TASK"

print("PASS 宿主拉前台：通知栏与风控验证走启动 intent、重登录走闪屏页不叠层、中转页只认模块自己发起的")
