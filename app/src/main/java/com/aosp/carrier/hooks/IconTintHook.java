package com.aosp.carrier.hooks;

import android.graphics.ColorFilter;
import android.view.View;
import android.widget.ImageView;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

import com.aosp.carrier.MainHook;

/**
 * 只给「已经换成应用图标」的通知图标免掉系统刷的单色 tint。
 *
 * 原生 tint 会跟着状态栏深浅变成深色或浅色 —— 应用自带的白色小图标正是靠它才看得见，
 * 所以不能一刀切去掉；只有换成彩色应用图标之后，再叠一层单色才会变成色块，这时才需要免 tint。
 */
public final class IconTintHook {

    private static final String SBIV_NEW = "com.android.systemui.statusbar.StatusBarIconView";
    private static final String SBIV_OLD = "com.android.systemui.statusbar.phone.StatusBarIconView";

    /** 已经被兜底换成应用图标的 view */
    private static final Set<View> FALLBACK_ICONS =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    private IconTintHook() {
    }

    static Class<?> findView(ClassLoader cl) {
        Class<?> c = XposedHelpers.findClassIfExists(SBIV_NEW, cl);
        if (c == null) {
            c = XposedHelpers.findClassIfExists(SBIV_OLD, cl);
        }
        return c;
    }

    static void markFallback(View view) {
        if (view != null) {
            synchronized (FALLBACK_ICONS) {
                FALLBACK_ICONS.add(view);
            }
        }
    }

    static boolean isFallback(View view) {
        synchronized (FALLBACK_ICONS) {
            return FALLBACK_ICONS.contains(view);
        }
    }

    public static String install(LoadPackageParam lp) {
        Class<?> sbiv = findView(lp.classLoader);
        if (sbiv == null) {
            return "no-view";
        }

        XposedBridge.hookAllMethods(ImageView.class, "setImageTintList", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args == null || param.args.length != 1 || param.args[0] == null) return;
                if (!(param.thisObject instanceof ImageView)) return;
                if (!isNotificationIcon(param.thisObject)) return;
                if (!isFallback((View) param.thisObject)) return;
                param.args[0] = null;
            }
        });

        XposedHelpers.findAndHookMethod(sbiv, "updateIconColor", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (!isNotificationIcon(param.thisObject)) return;
                if (!isFallback((View) param.thisObject)) return;
                try {
                    ((ImageView) param.thisObject).setColorFilter((ColorFilter) null);
                } catch (Throwable ignored) {
                }
                param.setResult(null);
            }
        });

        XposedBridge.log(MainHook.TAG + " tint hook ok");
        return "ok";
    }

    static boolean isNotificationIcon(Object view) {
        if (!(view instanceof ImageView)) return false;
        String cls = view.getClass().getName();
        if (!cls.endsWith("StatusBarIconView")) return false;
        try {
            return XposedHelpers.getObjectField(view, "mNotification") != null;
        } catch (Throwable t) {
            return false;
        }
    }
}
