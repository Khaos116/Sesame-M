#!/usr/bin/env python3
"""被动拼图扫描的开销上限：主线程每秒一次的 scanOnce 不能走完整棵视图树，切回同一页面也不能重复连续扫描。

回放的是生产代码里真实的 findWebView/isWebView（从 PuzzleCaptchaSolver.java 原文切出来），配一组
假的 View/ViewGroup 节点，断言：
- 命中最上层（倒序）的 WebView，而不是底下那张页面；
- 嵌套优先于自身；
- 命中即返回：访问的节点数远少于整棵树（庄园是 XRiver 小程序页，树很大，这是主线程开销）。

另外静态断言被动扫描的轮数上限、同页面冷却，以及通知栏刷新不在主线程调用。
"""
from pathlib import Path
import re
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
sys.dont_write_bytecode = True
sys.path.insert(0, str(ROOT / "checks"))
from audit_regressions.run import method

SOLVER = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/hook/PuzzleCaptchaSolver.java").read_text(encoding="utf-8")
HOOKS = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/hook/ApplicationHook.java").read_text(encoding="utf-8")
PAGES = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/hook/SimplePageManager.java").read_text(encoding="utf-8")

# 1) 被动扫描的轮数与冷却
polls = int(re.search(r"PASSIVE_POLLS\s*=\s*(\d+)", SOLVER).group(1))
assert polls <= 3, f"被动扫描 {polls} 轮：每轮都是全窗口 PixelCopy + 整张位图分析，恢复前台会卡"
cooldown = int(re.search(r"PASSIVE_COOLDOWN_MS\s*=\s*([0-9_]+)", SOLVER).group(1).replace("_", ""))
assert cooldown >= 30_000, "同页面冷却不足 30 秒：切后台再回来会反复连续扫描"
assert "PASSIVE_LAST" in SOLVER and "WeakHashMap" in SOLVER, "冷却表必须是弱引用，不能把 Activity 留到进程结束"
assert "armPassive(\"Activity \" + activity.getClass().getSimpleName(), activity)" in PAGES, \
    "页面恢复要把 Activity 传进 armPassive，否则冷却没有 key"
# 保留 DecorView 扫描：页内嵌的拼图验证码不在弹窗里
assert "top.getWindow().getDecorView()" in SOLVER, "不能只扫弹窗：页内嵌的拼图会漏"

# 2) 通知栏刷新不在主线程（sendText 要抢 Statistics.class 监视器，save() 持锁写外部存储）
assert "postNotification(NotificationUtil::setRunning)" in HOOKS
assert "getControlHandler().post" in HOOKS.split("private static void postNotification")[1][:400], \
    "postNotification 必须投到控制线程"
for block in ("private static final Runnable MAIN_TICK", "private static void execHandler()"):
    body = HOOKS.split(block)[1][:800]
    assert "NotificationUtil.setRunning();" not in body, f"{block} 仍在主线程直接刷通知"

HARNESS = r'''
package io.github.aw1y2z.sesame.hook;

public class PassiveScanCheck {
    static int visited;
    /** findWebView 实际下探了多少个子节点：命中即返回的证据 */
    static int walked;

    static class View {
        final String name;
        View(String name) { this.name = name; visited++; }
        String getClassName() { return name; }
        java.lang.CharSequence getAccessibilityClassName() { return name; }
    }

    static class ViewGroup extends View {
        final View[] children;
        ViewGroup(String name, View... children) { super(name); this.children = children; }
        int getChildCount() { return children.length; }
        View getChildAt(int i) { walked++; return children[i]; }
    }

    // 生产代码按 instanceof android.webkit.WebView / 类名 / 无障碍类名判定，这里只保留后两条
    static boolean isWebView(View view) {
        String name = view.getClassName();
        if ("android.webkit.WebView".equals(name) || "com.alipay.mywebview.sdk.WebView".equals(name)) {
            return true;
        }
        java.lang.CharSequence accessibility = view.getAccessibilityClassName();
        return accessibility != null && accessibility.toString().contains("WebView");
    }

__FIND_WEB_VIEW__

    static View leaf(String name) { return new View(name); }

    static ViewGroup deep(String name, int depth, int width) {
        if (depth == 0) return new ViewGroup(name, leaf("android.widget.TextView"));
        View[] kids = new View[width];
        for (int i = 0; i < width; i++) kids[i] = deep(name + "." + i, depth - 1, width);
        return new ViewGroup(name, kids);
    }

    public static void main(String[] args) {
        // 底下是页面本体的 WebView，上面盖着验证码弹窗的 WebView：必须命中上面那个
        View page = new View("com.alipay.mywebview.sdk.WebView");
        View captcha = new View("android.webkit.WebView");
        ViewGroup decor = new ViewGroup("DecorView",
                new ViewGroup("page", page),
                new ViewGroup("dialog", captcha));
        assert findWebView(decor) == captcha : "命中了底下那张页面的 WebView";

        // 嵌套优先于自身
        View inner = new View("android.webkit.WebView");
        ViewGroup outer = new ViewGroup("com.alipay.mywebview.sdk.WebView", inner);
        assert findWebView(outer) == inner;

        // 命中即返回：最上层子树里就有，左边那棵大树一个子节点都不该下探
        ViewGroup big = deep("big", 6, 4);          // 5000+ 个节点
        ViewGroup root = new ViewGroup("DecorView", big, new ViewGroup("top", new View("android.webkit.WebView")));
        walked = 0;
        assert findWebView(root) != null;
        assert walked <= 2 : "命中即返回失效，下探了 " + walked + " 个子节点";

        // 对照：同一棵大树里没有 WebView 时才会走全树，证明上面的 2 次不是因为树本身小
        walked = 0;
        assert findWebView(big) == null;
        assert walked > 5000 : walked;
        System.out.println("PASS 被动拼图扫描：命中最上层 WebView、嵌套优先、命中即返回不走全树");
    }
}
'''

find = method("hook/PuzzleCaptchaSolver.java", "    private static View findWebView(View view)")
assert "for (int i = group.getChildCount() - 1; i >= 0; i--)" in find, \
    "findWebView 必须倒序遍历：正序会命中底下那张页面，而不是盖在上面的验证码"
assert "return candidate;" in find, "findWebView 必须命中即返回，不能走完整棵树"
code = HARNESS.replace("__FIND_WEB_VIEW__", "    static " + find.strip().replace("private static ", "", 1))

with tempfile.TemporaryDirectory(prefix="sesame-passive-") as directory:
    work = Path(directory)
    package = work / "io/github/aw1y2z/sesame/hook"
    package.mkdir(parents=True)
    source = package / "PassiveScanCheck.java"
    source.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory, str(source)], check=True)
    subprocess.run(["java", "-ea", "-cp", directory, "io.github.aw1y2z.sesame.hook.PassiveScanCheck"], check=True)
