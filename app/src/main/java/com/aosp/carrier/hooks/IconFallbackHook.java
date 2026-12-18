package com.aosp.carrier.hooks;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

import com.aosp.carrier.MainHook;

/**
 * 兜底：应用给的小图标根本加载不出来，或者加载出来只是一整块实心底色（白块/空框），
 * 这时改用应用自己的图标来显示，至少能看出是哪条通知。
 *
 * 判定不看原图，而是把 drawable 实际画到一张小位图上再采样：
 * 圆角方块四角透明，只看整图会漏判，所以整图和中心各判一次。
 */
public final class IconFallbackHook {

    private static final String STATUS_BAR_ICON = "com.android.internal.statusbar.StatusBarIcon";
    private static final int PROBE = 24;
    private static final java.util.WeakHashMap<ImageView, String> LAST = new java.util.WeakHashMap<>();
    private static final int TOL = 14;

    private IconFallbackHook() {
    }

    public static String install(LoadPackageParam lp) {
        Class<?> sbiv = IconTintHook.findView(lp.classLoader);
        if (sbiv == null) {
            return "no-view";
        }
        Class<?> iconCls = XposedHelpers.findClassIfExists(STATUS_BAR_ICON, lp.classLoader);
        if (iconCls == null) {
            return "no-icon-class";
        }
        // 所有重绘最终都走 updateDrawable（配置变化、夜间切换都会调），这里兜一道才不会被覆盖
        try {
            XposedHelpers.findAndHookMethod(sbiv, "updateDrawable", boolean.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.getResult() == null) return;
                    if (!com.aosp.carrier.Cfg.bool(com.aosp.carrier.Cfg.KEY_FALLBACK, true) && !com.aosp.carrier.Cfg.bool(com.aosp.carrier.Cfg.KEY_FORCE, true)) return;
                    try {
                        repair((ImageView) param.thisObject);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + " updateDrawable not hooked: " + t);
        }

        XposedHelpers.findAndHookMethod(sbiv, "set", iconCls, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!com.aosp.carrier.Cfg.bool(com.aosp.carrier.Cfg.KEY_FALLBACK, true)) return;
                try {
                    repair((ImageView) param.thisObject);
                } catch (Throwable ignored) {
                }
            }
        });
        XposedBridge.log(MainHook.TAG + " fallback hook ok");
        return "ok";
    }

    private static void repair(ImageView view) {
        Object sbn = XposedHelpers.getObjectField(view, "mNotification");
        if (sbn == null) {
            return;
        }
        Drawable current = view.getDrawable();
        boolean force = com.aosp.carrier.Cfg.bool(com.aosp.carrier.Cfg.KEY_FORCE, true);
        if (!force && current != null && !looksBroken(current)) {
            return;
        }
        String pkg = (String) XposedHelpers.callMethod(sbn, "getPackageName");
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        Context ctx = view.getContext();
        if (ctx == null) {
            return;
        }
        Drawable appIcon;
        try {
            appIcon = ctx.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + " fallback icon fail " + pkg + ": " + t);
            return;
        }
        if (appIcon == null) {
            return;
        }
        view.setImageDrawable(IconShaper.apply(ctx, appIcon, pkg));
        IconTintHook.markFallback(view);
        String last = LAST.get(view);
        if (!pkg.equals(last)) {
            LAST.put(view, pkg);
            XposedBridge.log(MainHook.TAG + " fallback icon for " + pkg
                    + " (was " + (current == null ? "null" : current.getClass().getSimpleName()) + ")");
        }
    }

    /** true = 画出来是废的：全透明什么都没画，或者是一块平的纯色（白块 / 空框） */
    private static boolean looksBroken(Drawable d) {
        Bitmap probe = render(d);
        if (probe == null) {
            return false;
        }
        try {
            int opaque = 0;
            int total = 0;
            int first = 0;
            boolean hasFirst = false;
            boolean flat = true;
            for (int y = 0; y < PROBE; y++) {
                for (int x = 0; x < PROBE; x++) {
                    int px = probe.getPixel(x, y);
                    total++;
                    if (Color.alpha(px) < 250) {
                        continue;
                    }
                    opaque++;
                    if (!hasFirst) {
                        first = px;
                        hasFirst = true;
                    } else if (!close(first, px)) {
                        flat = false;
                    }
                }
            }
            if (opaque == 0) {
                return true;
            }
            float ratio = opaque / (float) total;
            if (ratio >= 0.55f && flat) {
                return true;
            }
            if (fullBleed(probe)) {
                return true;               // 四角都是实色 = 满幅图标，画出来就是一块
            }
            return ratio >= 0.30f && centerIsFlat(probe);
        } catch (Throwable t) {
            return false;
        } finally {
            probe.recycle();
        }
    }

    /** 四个角（内缩一格）是否全不透明：正常的通知小图标四周一定有留白 */
    private static boolean fullBleed(Bitmap probe) {
        int[] xs = {1, PROBE - 2};
        int[] ys = {1, PROBE - 2};
        for (int x : xs) {
            for (int y : ys) {
                if (Color.alpha(probe.getPixel(x, y)) < 240) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 中心 32%~68% 区域是否同一种浅色（白块的特征） */
    private static boolean centerIsFlat(Bitmap probe) {
        int from = PROBE * 32 / 100;
        int to = PROBE * 68 / 100;
        int first = 0;
        boolean hasFirst = false;
        for (int y = from; y < to; y++) {
            for (int x = from; x < to; x++) {
                int px = probe.getPixel(x, y);
                if (Color.alpha(px) < 250) {
                    return false;
                }
                if (!hasFirst) {
                    first = px;
                    hasFirst = true;
                } else if (!close(first, px)) {
                    return false;
                }
            }
        }
        if (!hasFirst) {
            return false;
        }
        int lum = (Color.red(first) * 299 + Color.green(first) * 587 + Color.blue(first) * 114) / 1000;
        return lum >= 150;
    }

    private static boolean close(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) <= TOL
                && Math.abs(Color.green(a) - Color.green(b)) <= TOL
                && Math.abs(Color.blue(a) - Color.blue(b)) <= TOL;
    }

    /** 把 drawable 画到一张小位图上（硬件位图、自适应图标都适用） */
    private static Bitmap render(Drawable d) {
        if (d == null) {
            return null;
        }
        Bitmap bm = null;
        try {
            bm = Bitmap.createBitmap(PROBE, PROBE, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            Rect old = d.copyBounds();
            d.setBounds(0, 0, PROBE, PROBE);
            d.draw(c);
            d.setBounds(old);
            return bm;
        } catch (Throwable t) {
            if (bm != null) {
                bm.recycle();
            }
            return null;
        }
    }
}
