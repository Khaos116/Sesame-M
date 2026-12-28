package io.github.aw1y2z.sesame.hook;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import java.util.Locale;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

/**
 * 发现宿主打开“风险/验证”类 H5 页面：写一条验证记录（只记域名+路径，不记参数，避免带出令牌），并让
 * {@link PuzzleCaptchaSolver} 开始监视窗口。用来覆盖不经过接口报错、也不是 CaptchaDialog 的验证码出现方式
 * （例如做任务时宿主自己拉起验证页）。思路来自 GR 的 H5RiskOpenHook，但那边是纯诊断，这里额外触发拼图处理。
 */
final class H5RiskTrigger {
    private static final String TAG = "H5RiskTrigger";
    private static final String SDK_WEBVIEW = "com.alipay.mywebview.sdk.WebView";
    private static boolean installed;

    private H5RiskTrigger() {
    }

    static synchronized void setup(ClassLoader classLoader) {
        if (installed || classLoader == null) {
            return;
        }
        installed = true;
        int hooks = 0;
        hooks += hookLoadUrl(android.webkit.WebView.class, "android.webkit.WebView");
        try {
            hooks += hookLoadUrl(XHelpers.findClass(SDK_WEBVIEW, classLoader), SDK_WEBVIEW);
        } catch (Throwable t) {
            Log.record(TAG + "：找不到 " + SDK_WEBVIEW + "，只监视 android.webkit.WebView");
        }
        hooks += hookStartActivity("startActivity", new Class<?>[]{Intent.class});
        hooks += hookStartActivity("startActivityForResult", new Class<?>[]{Intent.class, int.class});
        Log.record(TAG + "：H5 验证页监视已挂载 " + hooks + " 个钩子");
    }

    private static int hookLoadUrl(Class<?> webView, String label) {
        try {
            XHelpers.findAndHookMethod(webView, "loadUrl", String.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String url = param.args != null && param.args.length > 0 ? String.valueOf(param.args[0]) : "";
                    inspect(label + ".loadUrl", url);
                    if (isRiskUrl(url)) {
                        CaptchaWindowGuard.onRiskPage(param.thisObject);
                    }
                }
            });
            return 1;
        } catch (Throwable t) {
            Log.record(TAG + "：挂钩 " + label + ".loadUrl 失败：" + t.getClass().getSimpleName());
            return 0;
        }
    }

    private static int hookStartActivity(String method, Class<?>[] types) {
        try {
            Object[] args = new Object[types.length + 1];
            System.arraycopy(types, 0, args, 0, types.length);
            args[types.length] = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object first = param.args != null && param.args.length > 0 ? param.args[0] : null;
                    if (first instanceof Intent) {
                        inspectIntent("Activity." + method, (Intent) first);
                    }
                }
            };
            XHelpers.findAndHookMethod(Activity.class, method, args);
            return 1;
        } catch (Throwable t) {
            Log.record(TAG + "：挂钩 Activity." + method + " 失败：" + t.getClass().getSimpleName());
            return 0;
        }
    }

    /**
     * 这个 hook 挂在 {@code Activity.startActivity}/{@code startActivityForResult} 上，是宿主**主线程**的热路径。
     * {@code intent.getExtras()} 会把整个 Bundle 强制反序列化、再 {@code toString()} 拼成长字符串，小程序容器的
     * extras 很大，每次启动都付这份钱足以拖出卡顿。所以分两步：先看不需要解包的 action/data/component，
     * 命中关键词就直接处理；没命中时只有「目标本来就是 H5/小程序容器」才去读 extras——验证页正是由这些容器承载的。
     */
    private static void inspectIntent(String source, Intent intent) {
        try {
            String head = intentHead(intent);
            if (isRiskUrl(head)) {
                inspect(source, head);
                return;
            }
            if (!looksLikeWebContainer(head)) {
                return;
            }
            String extras = intentExtras(intent);
            if (!extras.isEmpty()) {
                inspect(source, head + "extras=" + extras);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /** action/data/component：都不需要解包 Bundle。 */
    private static String intentHead(Intent intent) {
        StringBuilder builder = new StringBuilder();
        try {
            builder.append("action=").append(intent.getAction()).append(' ');
            Uri data = intent.getData();
            if (data != null) {
                builder.append("data=").append(data).append(' ');
            }
            if (intent.getComponent() != null) {
                builder.append("component=").append(intent.getComponent().flattenToShortString()).append(' ');
            }
        } catch (Throwable ignored) {
            // 取不到的部分就不拼
        }
        return builder.toString();
    }

    /** 目标是否 H5/小程序容器（与 SimplePageManager 的页面判断同一组关键字）。 */
    private static boolean looksLikeWebContainer(String head) {
        String lower = head.toLowerCase(Locale.ROOT);
        return lower.contains("xriver") || lower.contains("nebula")
                || lower.contains("h5activity") || lower.contains("h5container")
                || lower.contains("webview") || lower.contains("thirdpartyweb");
    }

    /**
     * 只取字符串类型的 extra 并逐个截断：URL 一定是字符串，而 {@code Bundle.toString()} 会把所有
     * Parcelable 一起打出来，长度不可控。
     */
    private static String intentExtras(Intent intent) {
        StringBuilder builder = new StringBuilder();
        try {
            android.os.Bundle extras = intent.getExtras();
            if (extras == null) {
                return "";
            }
            for (String key : extras.keySet()) {
                Object value = extras.get(key);
                if (!(value instanceof CharSequence)) {
                    continue;
                }
                // 先截断再判断：Bundle 按 key 字母序遍历，容器 Intent 前面几个长参数就能把
                // MAX_EXTRAS_LEN 占满，把真正要看的 url=... 挤到 break 之后。只留像地址的值。
                // isRiskUrl 的指纹不全带 scheme（disposeApplication / captcha 可能在 alipays:// 里），
                // 所以不能只认 http。截断后再判，toLowerCase 的开销也被限在 MAX_EXTRA_LEN 内。
                String text = StringUtil.truncate(value.toString(), MAX_EXTRA_LEN);
                if (!text.contains("http") && !isRiskUrl(text)) {
                    continue;
                }
                builder.append(key).append('=').append(text).append(' ');
                if (builder.length() >= MAX_EXTRAS_LEN) {
                    break;
                }
            }
        } catch (Throwable ignored) {
            // 解包失败（宿主自定义 Parcelable 不在本 ClassLoader 里）时只用已拼好的部分
        }
        return builder.toString();
    }

    /** 单个 extra 与整串 extras 的长度上限：够放下一条 URL，又不会把超长参数整份拼进来 */
    private static final int MAX_EXTRA_LEN = 512;
    private static final int MAX_EXTRAS_LEN = 4096;

    /** 命中风险/验证关键词才处理；同一页面 30 秒内只记一次（CaptchaTriggerStats 内去重）。 */
    private static void inspect(String source, String url) {
        try {
            if (StringUtil.isEmpty(url) || !isRiskUrl(url)) {
                return;
            }
            String summary = summarize(url);
            CaptchaTriggerStats.recordH5(source, summary);
            PuzzleCaptchaSolver.arm(source + " " + summary);
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    static boolean isRiskUrl(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        // 与 GR H5RiskOpenHook 的指纹一致：captcha 覆盖 captcha.alipay.com / captcha_ / aicaptcha。
        // 不再用 risk/verify/validate/slider 这类通用词：普通页面也会命中，导致不停启动 60 秒监视并截图
        return lower.contains("captcha")
                || lower.contains("180020010001270421") || lower.contains("x-dispose-trace")
                || lower.contains("disposeapplication") || lower.contains("disposedname")
                || lower.contains("disposename");
    }

    private static final java.util.regex.Pattern URL_IN_TEXT = java.util.regex.Pattern.compile("https?://[^\\s,}\\]\"']+");
    private static final java.util.regex.Pattern COMPONENT_IN_TEXT = java.util.regex.Pattern.compile("component=(\\S+)");

    /** 只留域名+路径；输入是 Intent 文本时先取其中的 URL，取不到就用 component。 */
    static String summarize(String url) {
        try {
            java.util.regex.Matcher found = URL_IN_TEXT.matcher(url);
            if (found.find()) {
                url = found.group();
            } else if (url.startsWith("action=")) {
                java.util.regex.Matcher component = COMPONENT_IN_TEXT.matcher(url);
                return component.find() ? "intent " + component.group(1) : "intent(无URL)";
            }
            Uri uri = Uri.parse(url);
            String host = uri.getHost() == null ? "" : uri.getHost();
            String path = uri.getPath() == null ? "" : uri.getPath();
            String summary = host + path;
            if (summary.isEmpty()) {
                summary = url.length() > 80 ? url.substring(0, 80) : url;
                int query = summary.indexOf('?');
                summary = query >= 0 ? summary.substring(0, query) : summary;
            }
            return StringUtil.truncate(summary, 160);
        } catch (Throwable t) {
            return "unparseable";
        }
    }
}
