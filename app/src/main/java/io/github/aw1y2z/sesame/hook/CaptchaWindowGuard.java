package io.github.aw1y2z.sesame.hook;

import android.app.ActivityManager;
import android.app.Dialog;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import io.github.aw1y2z.sesame.data.AppConfig;
import io.github.aw1y2z.sesame.util.Log;

/**
 * 处理宿主在后台弹出的风控验证窗口。
 *
 * <p>任务在后台触发风控时，宿主照样会建验证窗口，但后台没人能操作，接口约 20 秒后就按「要求验证」失败返回。
 * 窗口若留到回前台，会挡在页面上吞掉触摸和返回键，只能杀进程。因此后台弹出的直接取消，漏网的在回前台时清理。
 *
 * <p>回前台后还会把全部窗口的状态写进 freeze 日志：主线程没卡却点不动时，只有这份记录能说明是谁挡在上面。
 */
final class CaptchaWindowGuard {
    private static final String TAG = "CaptchaWindowGuard";

    /** 验证请求约 20 秒就超时，超过这个时间的窗口做完也没用；没到的留给用户操作 */
    private static final long STALE_MS = 60_000L;
    /** 回前台后分别在这些时刻记录窗口状态：刚回来时和用户已经开始操作时 */
    private static final long[] REPORT_DELAYS_MS = {3_000L, 20_000L};
    private static final long REPORT_COOLDOWN_MS = 60_000L;
    private static final int STACK_FRAMES = 40;

    private static final class Pending {
        /** 验证弹窗，或装着验证页的 WebView */
        final WeakReference<Object> target;
        final long at;

        Pending(Object target, long at) {
            this.target = new WeakReference<>(target);
            this.at = at;
        }
    }

    private static final List<Pending> PENDING = new ArrayList<>();
    private static boolean stackLogged;
    private static long lastReportAt;

    /** 卡住的人会反复点屏幕或按返回：这段时间内达到次数就记一次现场，不依赖切后台 */
    private static final long TAP_WINDOW_MS = 8_000L;
    private static final int TAP_LIMIT = 8;
    private static final long TAP_COOLDOWN_MS = 5 * 60_000L;
    private static long tapWindowStart;
    private static int taps;
    private static long lastTapReportAt;

    private CaptchaWindowGuard() {
    }

    /**
     * 宿主是否确实不在前台。不用 Activity 计数：模块挂钩前已启动的页面没计入，会把前台误判成后台，
     * 进而关掉用户正在做的验证。取不到状态时按前台处理。
     */
    private static boolean hostInBackground() {
        try {
            ActivityManager.RunningAppProcessInfo info = new ActivityManager.RunningAppProcessInfo();
            ActivityManager.getMyMemoryState(info);
            return info.importance > ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 验证弹窗已显示（主线程）。@return true = 后台弹出，已安排取消 */
    static boolean onDialogShown(Dialog dialog) {
        if (dialog == null || !hostInBackground()) {
            return false;
        }
        remember(dialog);
        if (AppConfig.shouldRiskForeground()) {
            return false; // 用户要求拉到前台做验证，窗口得留着
        }
        // 等 show() 的调用方执行完再取消，避免它接着操作一个已关闭的窗口
        SimplePageManager.handler.post(() -> close(dialog, "后台弹出"));
        return true;
    }

    /** 正在打开风控验证页。 */
    static void onRiskPage(Object webView) {
        if (!hostInBackground()) {
            return;
        }
        remember(webView);
        synchronized (PENDING) {
            if (stackLogged) {
                return;
            }
            stackLogged = true;
        }
        StringBuilder detail = new StringBuilder("后台打开风控验证页#容器=").append(webView.getClass().getName()).append('\n');
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        for (int i = 2; i < Math.min(stack.length, STACK_FRAMES); i++) {
            detail.append("    at ").append(stack[i]).append('\n');
        }
        Log.freeze(detail.toString());
    }

    private static void remember(Object target) {
        long now = SystemClock.elapsedRealtime();
        synchronized (PENDING) {
            PENDING.removeIf(p -> p.target.get() == null || p.target.get() == target);
            PENDING.add(new Pending(target, now));
        }
    }

    /** 宿主从后台回到前台（主线程）。 */
    static void onForeground() {
        try {
            closeStale();
            long now = SystemClock.elapsedRealtime();
            if (lastReportAt != 0 && now - lastReportAt < REPORT_COOLDOWN_MS) {
                return;
            }
            lastReportAt = now;
            for (long delay : REPORT_DELAYS_MS) {
                SimplePageManager.handler.postDelayed(() -> Log.freeze("回到前台 " + delay / 1000 + " 秒#"
                        + MainThreadWatchdog.uiState() + windows()), delay);
            }
        } catch (Throwable t) {
            Log.err(TAG, "回前台检查验证窗口失败:", t);
        }
    }

    /** 任一窗口收到按下/返回键（主线程，每次触摸都会走到，保持轻量）。 */
    static void onUserInput() {
        long now = SystemClock.elapsedRealtime();
        if (now - tapWindowStart > TAP_WINDOW_MS) {
            tapWindowStart = now;
            taps = 0;
        }
        if (++taps < TAP_LIMIT || lastTapReportAt != 0 && now - lastTapReportAt < TAP_COOLDOWN_MS) {
            return;
        }
        lastTapReportAt = now;
        SimplePageManager.handler.post(() -> Log.freeze("连续点击#" + MainThreadWatchdog.uiState() + windows()));
    }

    private static void closeStale() {
        long now = SystemClock.elapsedRealtime();
        List<Object> stale = new ArrayList<>();
        synchronized (PENDING) {
            PENDING.removeIf(p -> {
                Object target = p.target.get();
                if (target != null && now - p.at < STALE_MS) {
                    return false;
                }
                if (target != null) {
                    stale.add(target);
                }
                return true;
            });
        }
        for (Object target : stale) {
            Dialog dialog = target instanceof Dialog ? (Dialog) target : dialogOf(target);
            if (dialog != null) {
                close(dialog, "后台遗留");
            }
        }
    }

    /** 找出装着这个 WebView 的弹窗；验证页直接开在 Activity 里时返回 null，不去关宿主页面。 */
    private static Dialog dialogOf(Object webView) {
        if (!(webView instanceof View)) {
            return null;
        }
        View root = ((View) webView).getRootView();
        for (WeakReference<Dialog> ref : SimplePageManager.getDialogs()) {
            Dialog dialog = ref.get();
            if (dialog != null && dialog.isShowing() && dialog.getWindow() != null
                    && dialog.getWindow().peekDecorView() == root) {
                return dialog;
            }
        }
        return null;
    }

    static void close(Dialog dialog, String reason) {
        try {
            if (!dialog.isShowing()) {
                return;
            }
            // 走 cancel 等同按返回键：宿主能收到「用户取消」并结束等待；不可取消的再强制关
            dialog.cancel();
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
            Log.freeze("已关闭风控验证弹窗（" + reason + "）#" + dialog.getClass().getName());
        } catch (Throwable t) {
            Log.err(TAG, "关闭验证弹窗失败:", t);
        }
    }

    /** 进程内全部窗口：Dialog 名单看不到 PopupWindow 和直接 addView 的浮层。 */
    private static String windows() {
        StringBuilder out = new StringBuilder("#全部窗口=");
        try {
            Class<?> type = Class.forName("android.view.WindowManagerGlobal");
            Object global = type.getMethod("getInstance").invoke(null);
            String[] names = (String[]) type.getMethod("getViewRootNames").invoke(global);
            for (String name : names) {
                View view = (View) type.getMethod("getRootView", String.class).invoke(global, name);
                if (view == null) {
                    continue;
                }
                out.append("\n    ").append(name).append(" 焦点=").append(view.hasWindowFocus())
                        .append(" 可见=").append(view.getVisibility() == View.VISIBLE)
                        .append(' ').append(view.getWidth()).append('x').append(view.getHeight());
                ViewGroup.LayoutParams params = view.getLayoutParams();
                if (params instanceof WindowManager.LayoutParams) {
                    WindowManager.LayoutParams window = (WindowManager.LayoutParams) params;
                    out.append(" type=").append(window.type).append(" flags=0x").append(Integer.toHexString(window.flags))
                            .append(" alpha=").append(window.alpha);
                }
                out.append(PuzzleCaptchaSolver.topPage(view));
            }
        } catch (Throwable t) {
            out.append("获取失败：").append(t);
        }
        return out.toString();
    }
}
