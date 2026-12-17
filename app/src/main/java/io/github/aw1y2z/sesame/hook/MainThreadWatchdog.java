package io.github.aw1y2z.sesame.hook;

import android.app.Activity;
import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.github.aw1y2z.sesame.util.Log;

/**
 * 宿主主线程的看门狗：后台线程定期给主线程发一个 ping，超时没回就把**主线程调用栈**和当时的界面状态
 * 写进 {@code freeze.<date>.log}。
 *
 * <p>弹窗快照只覆盖 {@code android.app.Dialog}（SimplePageManager 钩了它的构造函数）：PopupWindow、
 * 纯 View 浮层和别的进程的窗口都不在内，那类情况仍然只能靠 {@code adb shell dumpsys window}。
 *
 * <p>为什么要有它：用户反馈「切后台过夜、早上回前台，画面和 gif 都正常，但触摸和返回键都没反应，
 * 只能杀进程」。模块自己的日志只看得见模块的线程，宿主主线程是死是活、窗口焦点在谁身上，全都看不到，
 * 只能靠 adb。这个探针把那一刻的现场留在 freeze 日志里：有栈 = 主线程被卡住（栈里就是卡住的地方）；
 * 整段时间一条都没有 = 主线程是活的，问题在窗口/焦点，得另查。
 *
 * <p>自身开销：每 {@link #PING_INTERVAL_MS} 往主线程队列丢一个空 Runnable，正常情况下微秒级。
 */
final class MainThreadWatchdog {
    private static final String TAG = "MainThreadWatchdog";

    /** 两次 ping 的间隔 */
    private static final long PING_INTERVAL_MS = 30_000L;
    /** ping 多久没回就认定主线程卡住 */
    private static final long BLOCK_THRESHOLD_MS = 5_000L;
    /** 同一段卡顿只在这个间隔内记一次栈，避免持续卡住时刷屏 */
    private static final long REPORT_COOLDOWN_MS = 5 * 60_000L;
    /** 栈太长没意义，只留最上面这些帧 */
    private static final int STACK_FRAMES = 40;
    /** 弹窗类名最多列这么多个，其余只计数 */
    private static final int DIALOG_NAMES_LIMIT = 5;

    private static Thread worker;
    private static long lastReportAt;

    private MainThreadWatchdog() {
    }

    /** 重复调用只会启动一个探针线程。 */
    static synchronized void start() {
        if (worker != null && worker.isAlive()) {
            return;
        }
        Thread thread = new Thread(MainThreadWatchdog::loop, "Sesame-MainWatch");
        thread.setDaemon(true);
        worker = thread;
        thread.start();
    }

    private static void loop() {
        Handler main = new Handler(Looper.getMainLooper());
        boolean announced = false;
        while (true) {
            try {
                Thread.sleep(PING_INTERVAL_MS);
                if (!announced) {
                    // 第一条故意等到这里再写：start() 是在宿主前台服务 onCreate 里调的，那时账号还没解析，
                    // 日志会落到 log/default/ 找不着。睡过第一轮后账号目录已经定了。
                    announced = true;
                    Log.freeze("主线程看门狗已启动（每 " + PING_INTERVAL_MS / 1000 + " 秒探测一次，超过 "
                            + BLOCK_THRESHOLD_MS + "ms 不回就记现场）");
                }
                probe(main);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                // 探针自身不能把进程带崩，也不能因为一次失败就停掉
                Log.err(TAG, "主线程探测异常:", t);
            }
        }
    }

    private static void probe(Handler main) throws InterruptedException {
        CountDownLatch pong = new CountDownLatch(1);
        long sentAt = SystemClock.uptimeMillis();
        if (!main.post(pong::countDown)) {
            return; // 主线程 Looper 已退出（进程正在结束），不是卡顿
        }
        if (pong.await(BLOCK_THRESHOLD_MS, TimeUnit.MILLISECONDS)) {
            return;
        }
        report(sentAt);
        // 卡住期间不要继续堆 ping：等它真的回来，顺带量出这次卡了多久
        pong.await();
        long blockedMs = SystemClock.uptimeMillis() - sentAt;
        Log.freeze("宿主主线程恢复响应#本次阻塞 " + blockedMs + "ms");
    }

    /** 记一次现场：主线程栈 + 顶层界面状态。按 {@link #REPORT_COOLDOWN_MS} 限流。 */
    private static void report(long sentAt) {
        long now = SystemClock.uptimeMillis();
        if (lastReportAt != 0 && now - lastReportAt < REPORT_COOLDOWN_MS) {
            return;
        }
        lastReportAt = now;
        StringBuilder detail = new StringBuilder();
        detail.append("宿主主线程超过 ").append(now - sentAt).append("ms 未响应#").append(uiState()).append('\n');
        try {
            Thread mainThread = Looper.getMainLooper().getThread();
            detail.append("主线程状态=").append(mainThread.getState()).append('\n');
            StackTraceElement[] stack = mainThread.getStackTrace();
            int limit = Math.min(stack.length, STACK_FRAMES);
            for (int i = 0; i < limit; i++) {
                detail.append("    at ").append(stack[i]).append('\n');
            }
            if (stack.length > limit) {
                detail.append("    ...（共 ").append(stack.length).append(" 帧）\n");
            }
        } catch (Throwable t) {
            detail.append("取主线程栈失败：").append(t).append('\n');
        }
        Log.freeze(detail.toString());
        Log.record("宿主主线程无响应，已记录调用栈到 freeze 日志");
    }

    /** 顶层 Activity、窗口焦点与仍在显示的验证弹窗——和主线程栈一起才能分辨「卡住」还是「窗口失效」。 */
    private static String uiState() {
        StringBuilder state = new StringBuilder();
        try {
            state.append("前台=").append(SimplePageManager.isAppForeground());
            Activity top = SimplePageManager.getTopActivity();
            state.append("#顶层页面=").append(top == null ? "null" : top.getClass().getName());
            if (top != null) {
                state.append("#窗口焦点=").append(top.hasWindowFocus())
                        .append("#finishing=").append(top.isFinishing());
            }
        } catch (Throwable t) {
            state.append("#界面状态获取失败：").append(t);
        }
        try {
            // SimplePageManager 钩了 android.app.Dialog 的构造函数，这份名单覆盖进程里所有 Dialog
            // （它自己去重、每次读都清掉已回收的引用），不只验证弹窗。PopupWindow 和纯 View 浮层不在内。
            int showing = 0;
            StringBuilder names = new StringBuilder();
            for (WeakReference<Dialog> ref : SimplePageManager.getDialogs()) {
                Dialog dialog = ref.get();
                boolean alive;
                try {
                    alive = dialog != null && dialog.isShowing();
                } catch (Throwable ignored) {
                    continue;
                }
                if (!alive) {
                    continue;
                }
                showing++;
                if (showing <= DIALOG_NAMES_LIMIT) {
                    names.append('[').append(dialog.getClass().getName()).append(']');
                }
            }
            state.append("#正在显示的弹窗=").append(showing).append(names);
        } catch (Throwable t) {
            state.append("#弹窗状态获取失败：").append(t);
        }
        return state.toString();
    }
}
