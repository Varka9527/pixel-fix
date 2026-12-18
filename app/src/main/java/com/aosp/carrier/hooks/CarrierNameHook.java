package com.aosp.carrier.hooks;

import android.telephony.ServiceState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

import com.aosp.carrier.CarrierNames;
import com.aosp.carrier.MainHook;
import com.aosp.carrier.Prefs;

/**
 * 运营商名称汉化：状态栏、锁屏、设置里的 "China Mobile" 变成 "中国移动"。
 *
 * 只做一件事——把名字翻成中文（简称可配）。不替换名字来源、不跨卡取名字，
 * 保证每次调用都是纯字符串处理，跑在 SystemUI 的热路径上也不会拖慢或抛异常。
 */
public final class CarrierNameHook {

    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();

    private CarrierNameHook() {
    }

    public static void install(LoadPackageParam lp) {
        hookGetter(lp, "getOperatorAlphaLong");
        hookGetter(lp, "getOperatorAlphaShort");

        hookTelephony(lp, "getNetworkOperatorName", false);
        hookTelephony(lp, "getSimOperatorName", true);
        hookTelephonyWithSubId(lp, "getNetworkOperatorName", false);
        hookTelephonyWithSubId(lp, "getSimOperatorName", true);

        hookSubscriptionInfo("getCarrierName", true);
        hookSubscriptionInfo("getDisplayName", false);
    }

    private static void hookGetter(LoadPackageParam lp, String method) {
        try {
            XposedHelpers.findAndHookMethod(ServiceState.class, method, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object r = param.getResult();
                        if (!(r instanceof String)) {
                            return;
                        }
                        String localized = translate((String) r);
                        if (localized != null) {
                            XposedBridge.log(MainHook.TAG + " via ServiceState#" + method);
                            param.setResult(localized);
                        }
                    } catch (Throwable t) {
                        logSkip("ServiceState#" + method, t);
                    }
                }
            });
            XposedBridge.log(MainHook.TAG + " hooked ServiceState#" + method);
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + " hook ServiceState#" + method + " failed: " + t);
        }
    }

    private static void hookTelephony(LoadPackageParam lp, String method, boolean preferNetwork) {
        try {
            XposedHelpers.findAndHookMethod("android.telephony.TelephonyManager",
                    lp.classLoader, method, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object r = param.getResult();
                                if (!(r instanceof String)) {
                                    return;
                                }
                                if (preferNetwork) {
                                    String net = pickNetworkName((String) r,
                                            callString(param.thisObject, "getNetworkOperatorName"));
                                    if (net != null) {
                                        param.setResult(net);
                                        return;
                                    }
                                }
                                String localized = translate((String) r);
                                if (localized != null) {
                                    XposedBridge.log(MainHook.TAG + " via TM#" + method);
                                    param.setResult(localized);
                                }
                            } catch (Throwable t) {
                                logSkip("TM#" + method, t);
                            }
                        }
                    });
            XposedBridge.log(MainHook.TAG + " hooked TelephonyManager#" + method);
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + " hook TM#" + method + " failed: " + t);
        }
    }

    private static void hookTelephonyWithSubId(LoadPackageParam lp, String method,
                                               boolean preferNetwork) {
        try {
            XposedHelpers.findAndHookMethod("android.telephony.TelephonyManager",
                    lp.classLoader, method, int.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object r = param.getResult();
                                if (!(r instanceof String)) {
                                    return;
                                }
                                if (preferNetwork && param.args.length > 0
                                        && param.args[0] instanceof Integer) {
                                    String net = pickNetworkName((String) r,
                                            callString(param.thisObject, "getNetworkOperatorName",
                                                    param.args[0]));
                                    if (net != null) {
                                        param.setResult(net);
                                        return;
                                    }
                                }
                                String localized = translate((String) r);
                                if (localized != null) {
                                    XposedBridge.log(MainHook.TAG + " via TM#" + method + "(int) sub="
                                            + (param.args.length > 0 ? param.args[0] : "?"));
                                    param.setResult(localized);
                                }
                            } catch (Throwable t) {
                                logSkip("TM#" + method + "(int)", t);
                            }
                        }
                    });
            XposedBridge.log(MainHook.TAG + " hooked TM#" + method + "(int)");
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + " hook TM#" + method + "(int) failed: " + t);
        }
    }


    /** SIM 卡 SPN 和当前注册网络名不一致时，优先用网络名（虚拟运营商的 SPN 常常就是宿主运营商名） */
    private static String pickNetworkName(String spn, String net) {
        try {
            if (net == null) {
                return null;
            }
            String n = net.trim();
            if (n.isEmpty()) {
                return null;
            }
            if (spn != null && n.equalsIgnoreCase(spn.trim())) {
                return null;
            }
            String out = CarrierNames.localize(n);
            if (out != null) {
                XposedBridge.log(MainHook.TAG + " spn " + spn + " / net " + n + " => " + out);
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String callString(Object target, String method, Object... args) {
        try {
            Object v = XposedHelpers.callMethod(target, method, args);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void hookSubscriptionInfo(String method, boolean preferNetwork) {
        try {
            XposedHelpers.findAndHookMethod("android.telephony.SubscriptionInfo",
                    (ClassLoader) null, method, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object r = param.getResult();
                                if (r == null) {
                                    return;
                                }
                                String raw = r.toString();
                                if (preferNetwork) {
                                    // 有些 RIL 会把「网络名 — SPN」写进 carrierName，
                                    // 例如 "CHN-UNICOM — Club"，单卡属性不该是两个名字，
                                    // 只留前半段的网络名。
                                    int dash = raw.indexOf(" — ");
                                    if (dash > 0 && raw.indexOf(" — ", dash + 3) < 0) {
                                        String head = raw.substring(0, dash).trim();
                                        if (!head.isEmpty()) {
                                            raw = head;
                                        }
                                    }
                                }
                                boolean single = raw.indexOf('—') < 0 && raw.indexOf('–') < 0
                                        && raw.indexOf('|') < 0 && raw.indexOf('/') < 0;
                                if (preferNetwork && single) {
                                    String net = slotNetworkName(param.thisObject);
                                    if (net != null && !net.equalsIgnoreCase(raw.trim())) {
                                        String tr = CarrierNames.localize(net);
                                        if (tr != null) {
                                            XposedBridge.log(MainHook.TAG + " card " + r
                                                    + " / net " + net + " => " + tr);
                                            param.setResult(tr);
                                            return;
                                        }
                                    }
                                }
                                String localized = translate(raw);
                                if (localized != null) {
                                    XposedBridge.log(MainHook.TAG + " via SubscriptionInfo#" + method);
                                    param.setResult(localized);
                                }
                            } catch (Throwable t) {
                                logSkip("SubscriptionInfo#" + method, t);
                            }
                        }
                    });
            XposedBridge.log(MainHook.TAG + " hooked SubscriptionInfo#" + method);
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + " hook SubscriptionInfo#" + method + " failed: " + t);
        }
    }

    private static void logSkip(String where, Throwable t) {
        try {
            XposedBridge.log(MainHook.TAG + " skip " + where + ": " + t);
        } catch (Throwable ignored) {
        }
    }


    /**
     * 虚拟运营商卡：SIM 里的 SPN 往往写的是宿主运营商（China Unicom），
     * 真正的品牌名在注册网络的 alpha 里（Mi Mobile）。系统属性 gsm.operator.alpha
     * 按卡槽平铺，直接取当前卡槽那一项。
     */
    private static String slotNetworkName(Object info) {
        try {
            Object slot = XposedHelpers.callMethod(info, "getSimSlotIndex");
            if (!(slot instanceof Integer)) {
                return null;
            }
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object alpha = XposedHelpers.callStaticMethod(sp, "get", "gsm.operator.alpha");
            if (!(alpha instanceof String)) {
                return null;
            }
            String[] parts = ((String) alpha).split(",");
            int i = (Integer) slot;
            if (i < 0 || i >= parts.length) {
                return null;
            }
            String n = parts[i].trim();
            return n.isEmpty() ? null : n;
        } catch (Throwable t) {
            return null;
        }
    }

    private static final String[] SPLIT = {" — ", " – ", " | "};

    /** 带缓存，避免状态更新时反复做字符串处理 */
    static String translate(String raw) {
        try {
            if (raw == null || raw.isEmpty()) {
                return null;
            }
            if (!Prefs.getBool(Prefs.KEY_CARRIER_L10N, true)) {
                return null;
            }
            // 双卡拼接串（"CHN-UNICOM — Club"）不能整串替换，否则后半段会被吃掉；
            // 逐段翻译、保留原分隔符，交给锁屏的竖线逻辑后续处理。
            for (String sp : SPLIT) {
                if (raw.contains(sp)) {
                    String[] parts = raw.split(java.util.regex.Pattern.quote(sp), -1);
                    StringBuilder sb = new StringBuilder();
                    boolean changed = false;
                    for (int i = 0; i < parts.length; i++) {
                        if (i > 0) {
                            sb.append(sp);
                        }
                        String t = CarrierNames.localize(parts[i]);
                        if (t != null) {
                            sb.append(t);
                            changed = true;
                        } else {
                            sb.append(parts[i]);
                        }
                    }
                    if (changed) {
                        String out = sb.toString();
                        XposedBridge.log(MainHook.TAG + " name: " + raw + " -> " + out);
                        return out;
                    }
                    return null;
                }
            }
            String key = raw;
            String cached = CACHE.get(key);
            if (cached != null) {
                return cached.isEmpty() ? null : cached;
            }
            String out = CarrierNames.localize(raw);
            CACHE.put(key, out == null ? "" : out);
            XposedBridge.log(MainHook.TAG + " name: " + raw + " -> " + out);
            return out;
        } catch (Throwable t) {
            logSkip("translate", t);
            return null;
        }
    }
}
