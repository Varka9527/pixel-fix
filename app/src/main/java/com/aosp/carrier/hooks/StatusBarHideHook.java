package com.aosp.carrier.hooks;

import android.view.View;
import android.view.ViewParent;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

import com.aosp.carrier.MainHook;

/**
 * 只把状态栏那一排通知图标藏起来，通知本身、悬浮横幅、下拉面板照常显示。
 *
 * 在 view 挂到窗口上时判断：只有挂在 NotificationIconContainer（状态栏那排通知图标的容器）
 * 下面、且不属于通知行 / 横幅 / 面板的图标才会被收起；系统图标（闹钟、蓝牙、电量…）不动。
 */
public final class StatusBarHideHook {

    /** 已经收起的 view，后面系统想摆回来时拦住 */
    private static final Set<View> HIDDEN = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
    /** 已经打过日志的宿主链，避免刷屏 */
    private static final Set<String> LOGGED = Collections.newSetFromMap(new WeakHashMap<String, Boolean>());

    private StatusBarHideHook() {
    }

    public static String install(LoadPackageParam lp) {
        Class<?> sbiv = IconTintHook.findView(lp.classLoader);
        if (sbiv == null) {
            return "no-view";
        }

        // StatusBarIconView 没自己实现 onAttachedToWindow，只能挂在 View 上再按类型过滤；
        // 挂上窗口的那一刻父容器已经就位，这时候判断最准。
        final Class<?> viewClass = sbiv;
        XposedHelpers.findAndHookMethod(View.class, "onAttachedToWindow", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object o = param.thisObject;
                if (!viewClass.isInstance(o)) return;
                try {
                    apply((View) o, "attach");
                } catch (Throwable ignored) {
                }
            }
        });

        // 系统后面还会自己调 setVisibility 把它摆回来，这里挡住
        XposedHelpers.findAndHookMethod(sbiv, "setVisibility", int.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                View v = (View) param.thisObject;
                if (!HIDDEN.contains(v)) return;
                if (!com.aosp.carrier.Cfg.bool(com.aosp.carrier.Cfg.KEY_HIDE_STATUS, true)) return;
                param.args[0] = View.GONE;
            }
        });

        XposedBridge.log(MainHook.TAG + " statusbar hide hook ok");
        return "ok";
    }

    private static void apply(View v, String from) {
        if (!com.aosp.carrier.Cfg.bool(com.aosp.carrier.Cfg.KEY_HIDE_STATUS, true)) return;
        String chain = chain(v);
        boolean want = chain.contains("NotificationIconContainer")
                && !chain.contains("ExpandableNotificationRow")
                && !chain.contains("HeadsUp")
                && !chain.contains("NotificationShelf")
                && !chain.contains("ShadeHeader");
        if (!want) return;
        HIDDEN.add(v);
        if (v.getVisibility() != View.GONE) v.setVisibility(View.GONE);
        if (LOGGED.size() < 12 && LOGGED.add("hid:" + chain)) {
            XposedBridge.log(MainHook.TAG + " hide " + from + " chain=" + chain);
        }
    }

    private static String chain(View v) {
        StringBuilder sb = new StringBuilder();
        ViewParent p = v.getParent();
        int depth = 0;
        while (p != null && depth++ < 20) {
            if (p instanceof View) {
                String simple = p.getClass().getSimpleName();
                if (sb.indexOf(simple) < 0) sb.append(simple).append('>');
            }
            p = p.getParent();
        }
        return sb.toString();
    }
}
