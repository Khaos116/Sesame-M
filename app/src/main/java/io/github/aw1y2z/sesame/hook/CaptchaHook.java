package io.github.aw1y2z.sesame.hook;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 支付宝滑块验证码Hook工具类（UI层拦截）
 * <p>
 * 核心策略：
 * Hook CaptchaDialog.show() - 阻止验证码对话框显示（UI层拦截）
 * <p>
 * 独立开关：
 * - enableCaptchaUIHook：UI层拦截开关（阻止对话框显示）
 * <p>
 * 使用方式：
 * CaptchaHook.setupHook(classLoader)
 * CaptchaHook.updateHooks(enableUI)  // 动态更新开关状态
 *
 * @author ghostxx
 * @since 2025-10-23
 */
public class CaptchaHook {
    
    // 定义静态实例
    public static final CaptchaHook INSTANCE = new CaptchaHook();
    
    // 私有构造方法，确保单例
    private CaptchaHook() {
    }
    
    private static final String TAG = "CaptchaHook";
    
    /**
     * 验证码对话框类名
     */
    private static final String CLASS_CAPTCHA_DIALOG = "com.alipay.rdssecuritysdk.v3.captcha.view.CaptchaDialog";
    
    /**
     * UI层Hook卸载器（用于动态控制）
     */
    private static XC_MethodHook.Unhook uiHookUnhook;
    
    /**
     * 保存ClassLoader供后续使用
     */
    private static ClassLoader savedClassLoader;
    
    /**
     * 初始化Hook系统
     *
     * @param classLoader 目标应用的ClassLoader
     */
    public static void setupHook(ClassLoader classLoader) {
        savedClassLoader = classLoader;
        
        // 注意：此时配置文件还未加载，不能立即应用Hook
        // 实际的Hook应用会在BaseModel.boot()中进行
        hookCaptchaDialogArm(classLoader);
        H5RiskTrigger.setup(classLoader);
    }

    private static boolean armHookInstalled;

    /**
     * 出现过的验证弹窗，弱引用。用来回答「现在还有没有没关掉的验证窗口」——后台弹出、又没被自动关掉的
     * 验证弹窗是 modal 的，会把宿主的触摸和返回键一起吞掉，{@link MainThreadWatchdog} 记现场时要带上它。
     */
    private static final List<WeakReference<Dialog>> seenDialogs = new CopyOnWriteArrayList<>();

    /** @return 仍在显示的验证弹窗（顺带清掉已回收和已关闭的） */
    static List<WeakReference<Dialog>> showingDialogs() {
        List<WeakReference<Dialog>> showing = new ArrayList<>();
        for (WeakReference<Dialog> ref : seenDialogs) {
            Dialog dialog = ref.get();
            boolean alive = false;
            try {
                alive = dialog != null && dialog.isShowing();
            } catch (Throwable ignored) {
            }
            if (alive) {
                showing.add(ref);
            } else {
                seenDialogs.remove(ref);
            }
        }
        return showing;
    }

    /**
     * 常开的 CaptchaDialog.show() 钩子（不受“关闭代理/VPN 弹窗”开关控制）：弹出真验证窗口时记一条验证记录，
     * 并让 {@link PuzzleCaptchaSolver} 开始监视窗口。VPN/代理提示也是同一个 Dialog 类，含 VPN/代理字样的跳过。
     */
    private static synchronized void hookCaptchaDialogArm(ClassLoader classLoader) {
        if (armHookInstalled) {
            return;
        }
        try {
            Class<?> captchaDialogClass = XHelpers.findClass(CLASS_CAPTCHA_DIALOG, classLoader);
            XHelpers.findAndHookMethod(captchaDialogClass, "show", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    // 先记录再取细节：取弹窗对象/收集文字任何一步失败都不能让这次验证静默丢失
                    Object dialogObject = param.thisObject;
                    Dialog dialog = null;
                    String text = "";
                    try {
                        dialog = getDialogInstance(dialogObject);
                        if (dialog != null) {
                            StringBuilder info = new StringBuilder();
                            collectDialogInfo(dialog, info);
                            text = info.toString();
                        }
                    } catch (Throwable t) {
                        text = "";
                    }
                    if (text.contains("VPN") || text.contains("代理")) {
                        return;
                    }
                    if (dialog != null) {
                        seenDialogs.add(new WeakReference<>(dialog));
                    }
                    CaptchaTriggerStats.recordDialogText(dialogObject.getClass().getSimpleName(), text);
                    PuzzleCaptchaSolver.arm("CaptchaDialog.show()", dialog);
                }
            });
            armHookInstalled = true;
            Log.record(TAG + "：CaptchaDialog.show() 验证监视钩子已挂载");
        } catch (Throwable e) {
            Log.record(TAG + "：CaptchaDialog.show() 验证监视钩子挂载失败（稍后配置加载时会重试）：" + e.getClass().getSimpleName());
            Log.printStackTrace(TAG, e);
        }
    }
    
    /**
     * 动态更新Hook开关状态
     *
     * @param enableUI 是否启用UI层拦截
     */
    public static void updateHooks(boolean enableUI) {
        ClassLoader classLoader = savedClassLoader;
        if (classLoader == null) {
            Log.i("⚠️ ClassLoader未初始化，请先调用setupHook()");
            return;
        }
        // 先卸载所有现有Hook
        unhookAll();
        // 根据开关状态重新Hook
        if (enableUI) {
            //uiHookUnhook = hookCaptchaDialogShow(classLoader);
            uiHookUnhook = hookCaptchaDialogShowAndClose(classLoader);
        }
    }
    
    /**
     * 卸载所有Hook
     */
    private static void unhookAll() {
        if (uiHookUnhook != null) {
            uiHookUnhook.unhook();
            uiHookUnhook = null;
        }
    }
    
    
    
    /**
     * 拦截逻辑：在show()执行后关闭对话框
     */
    private static XC_MethodHook.Unhook hookCaptchaDialogShowAndClose(ClassLoader classLoader) {
        try {
            Class<?> captchaDialogClass = XHelpers.findClass(CLASS_CAPTCHA_DIALOG, classLoader);

            return XHelpers.findAndHookMethod(captchaDialogClass, "show", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object dialogObj = param.thisObject;
                    Dialog dialog = getDialogInstance(dialogObj);
                    if (dialog == null) return;

                    // 收集对话框信息用于判断是否为VPN/代理弹窗
                    StringBuilder dialogAllInfo = new StringBuilder();
                    collectDialogInfo(dialog, dialogAllInfo);
                    String info = dialogAllInfo.toString();

                    // 宽松匹配：包含"VPN"或"代理"即视为需拦截的弹窗
                    if (info.contains("VPN") || info.contains("代理")
                            || info.contains("人气太旺")) {
                        Log.record("检测到可屏蔽弹窗，自动关闭: " + info.replaceAll("\n", " | "));
                        dialog.dismiss();
                    }
                }
            });
        } catch (Throwable e) {
            Log.i("⚠️ Hook CaptchaDialog.show() 失败");
            Log.printStackTrace(TAG, e);
            return null;
        }
    }
    
    /**
     * 获取Dialog实例（兼容直接实例和反射获取）
     */
    private static Dialog getDialogInstance(Object dialogObj) {
        if (dialogObj instanceof Dialog) {
            return (Dialog) dialogObj;
        }
        // 尝试反射获取内部Dialog实例
        try {
            Field dialogField = dialogObj.getClass().getDeclaredField("mDialog");
            dialogField.setAccessible(true);
            return (Dialog) dialogField.get(dialogObj);
        } catch (Exception e) {
            Log.i("反射获取Dialog实例失败：" + e.getMessage());
            return null;
        }
    }
    
    /**
     * 收集对话框信息（复用原有逻辑）
     */
    static void collectDialogInfo(Dialog dialog, StringBuilder info) {
        // 获取上下文
        try {
            Field mContextField = dialog.getClass().getSuperclass().getDeclaredField("mContext");
            mContextField.setAccessible(true);
            Context context = (Context) mContextField.get(dialog);
            info.append("所属上下文：").append(context != null ? context.getClass().getName() : "null").append("\n");
        } catch (Exception e) {
            info.append("所属上下文：获取失败 - ").append(e.getMessage()).append("\n");
        }
        
        // 系统标准控件信息
        TextView titleView = dialog.findViewById(android.R.id.title);
        info.append("系统标题：").append(titleView != null ? titleView.getText().toString().trim() : "无").append("\n");
        
        TextView messageView = dialog.findViewById(android.R.id.message);
        info.append("系统消息：").append(messageView != null ? messageView.getText().toString().trim() : "无").append("\n");
        
        // 收集所有TextView内容
        info.append("===== 自定义布局文本 =====\n");
        View rootView = dialog.getWindow().getDecorView().getRootView();
        collectAllTextViewText(rootView, info);
    }
    
    public static void collectAllTextViewText(View rootView, StringBuilder info) {
        if (rootView instanceof ViewGroup) {
            ViewGroup viewGroup = (ViewGroup) rootView;
            for (int i = 0; i < viewGroup.getChildCount(); i++) {
                collectAllTextViewText(viewGroup.getChildAt(i), info);
            }
        } else if (rootView instanceof TextView) {
            TextView textView = (TextView) rootView;
            String text = textView.getText().toString().trim();
            if (!text.isEmpty()) {
                info.append("TextView：").append(text).append("\n");
            }
        }
    }
    
    
}
