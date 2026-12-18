package com.aosp.carrier.hooks;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

import com.aosp.carrier.MainHook;
import com.aosp.carrier.Sys;

/**
 * 状态栏图标隐藏：面板里「图标管理」勾上的槽位，这里把对应的图标按住不让显示。
 *
 * 各家 controller 最终都走 StatusBarIconControllerImpl：
 *  - setIconVisibility(slot, visible)：显隐开关，直接把 visible 改成 false
 *  - setIcon / addIcon(slot, holder)：新图标进来时补一次隐藏
 */
public final class IconHideHook {

    private static volatile Set<String> hidden = Collections.emptySet();
    private static long lastCheck;
    private static final long TTL_MS = 2000L;

    private IconHideHook() {
    }

    private static Set<String> hidden() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastCheck < TTL_MS) {
            return hidden;
        }
        lastCheck = now;
        try {
            Set<String> set = new LinkedHashSet<>();
            String v = Sys.get("hide_icons");
            if (v != null) {
                for (String s : v.split(",")) {
                    String t = s.trim();
                    if (!t.isEmpty()) {
                        set.add(t);
                    }
                }
            }
            hidden = set;
        } catch (Throwable ignored) {
        }
        return hidden;
    }

    public static void install(LoadPackageParam lp) {
        Class<?> impl = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.phone.StatusBarIconControllerImpl", lp.classLoader);
        if (impl == null) {
            XposedBridge.log(MainHook.TAG + " icon hide: controller not found");
            return;
        }
        try {
            XposedBridge.hookAllMethods(impl, "setIconVisibility", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        String slot = slotOf(param.args);
                        if (slot == null || !hidden().contains(slot)) {
                            return;
                        }
                        int n = param.args.length;
                        if (n > 0 && param.args[n - 1] instanceof Boolean
                                && Boolean.TRUE.equals(param.args[n - 1])) {
                            param.args[n - 1] = Boolean.FALSE;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            forceHide(impl, "setIcon");
            forceHide(impl, "addIcon");
            XposedBridge.log(MainHook.TAG + " icon hide hooked");
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + " icon hide hook fail: " + t);
        }
    }

    private static void forceHide(Class<?> impl, String method) {
        XposedBridge.hookAllMethods(impl, method, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    String slot = slotOf(param.args);
                    if (slot == null || !hidden().contains(slot)) {
                        return;
                    }
                    XposedHelpers.callMethod(param.thisObject, "setIconVisibility", slot, false);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static String slotOf(Object[] args) {
        if (args == null || args.length == 0 || !(args[0] instanceof String)) {
            return null;
        }
        return (String) args[0];
    }
}
