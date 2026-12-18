package com.aosp.carrier;

import android.content.Context;
import android.provider.Settings;

/**
 * 通知图标修复相关的配置读写，键都挂在 {@link Sys#PREFIX} 后面。
 * 注入进程只读，设置页（system uid）负责写，两边都走 Settings.System，不需要 root。
 */
public final class Cfg {

    /** 图标加载失败 / 只剩白块时用应用图标兜底 */
    public static final String KEY_FALLBACK = "nfix_fallback";
    /** 一律使用应用图标 */
    public static final String KEY_FORCE = "nfix_force";
    /** 隐藏状态栏那一排通知图标（通知本身照常） */
    public static final String KEY_HIDE_STATUS = "nfix_hide_statusbar";

    private Cfg() {
    }

    public static boolean bool(String key, boolean def) {
        String v = Sys.get(key);
        if (v == null || v.isEmpty()) return def;
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    public static void put(Context ctx, String key, boolean value) {
        try {
            Settings.System.putString(ctx.getContentResolver(), Sys.PREFIX + key,
                    value ? "1" : "0");
        } catch (Throwable ignored) {
        }
    }
}
