package com.aosp.carrier.hooks;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 让换上去的应用图标跟系统启动器一个形状。
 *
 * 不管自适应图标还是老式方图，都先铺满画布再按系统蒙版（framework 的 config_icon_mask）裁剪，
 * 这样每一枚图标的外形都跟系统启动器一致，不会被应用自己的方图/圆图带跑。
 */
final class IconShaper {

    private static final int OUT_PX = 96;    // 输出位图边长

    private static Path mask;
    private static boolean maskLoaded;
    private static final WeakHashMap<String, Bitmap> CACHE = new WeakHashMap<>();

    private IconShaper() {
    }

    static Drawable apply(Context ctx, Drawable src, String cacheKey) {
        if (src == null || ctx == null) {
            return src;
        }
        try {
            Bitmap cached = CACHE.get(cacheKey);
            if (cached != null && !cached.isRecycled()) {
                return new BitmapDrawable(ctx.getResources(), cached);
            }
            Path m = systemMask(ctx);
            if (m == null) {
                return src;
            }
            Bitmap bm = Bitmap.createBitmap(OUT_PX, OUT_PX, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            float k = OUT_PX / 100f;
            c.scale(k, k);
            c.clipPath(m);
            Drawable d = src.getConstantState() != null
                    ? src.getConstantState().newDrawable().mutate() : src;
            d.setBounds(0, 0, 100, 100);   // 铺满画布，形状完全交给系统蒙版
            d.draw(c);
            CACHE.put(cacheKey, bm);
            return new BitmapDrawable(ctx.getResources(), bm);
        } catch (Throwable t) {
            XposedBridge.log("CARRIER-OPT shape fail: " + t);
            return src;
        }
    }

    /** 系统图标蒙版：framework-res 的 config_icon_mask，拿不到就退回圆形 */
    private static Path systemMask(Context ctx) {
        if (maskLoaded) {
            return mask;
        }
        maskLoaded = true;
        try {
            int id = ctx.getResources().getIdentifier("config_icon_mask", "string", "android");
            if (id != 0) {
                String data = ctx.getResources().getString(id);
                Object p = XposedHelpers.callStaticMethod(
                        XposedHelpers.findClass("android.util.PathParser", null),
                        "createPathFromPathData", data);
                if (p instanceof Path) {
                    mask = (Path) p;
                }
            }
        } catch (Throwable ignored) {
        }
        if (mask == null) {
            Path circle = new Path();
            circle.addOval(new RectF(0, 0, 100, 100), Path.Direction.CW);
            mask = circle;
        }
        return mask;
    }
}
