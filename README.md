# 类原生修复（pixel-fix）

给类原生系统（Pixel Experience 等）用的**无界面** LSPosed 模块，由原来的「类原生图标修复」和「类原生运营商信息优化」合二为一：

- **通知图标修复**：状态栏 / 悬浮通知的小图标不再变成空心白方块，可统一换成应用图标并跟随系统图标形状，还可只隐藏状态栏那一排通知图标
- **运营商信息优化**：运营商名汉化、LTE 显示 4G、锁屏双卡用细竖线、去掉信号感叹号

没有桌面图标，也没有模块自己的设置页——所有开关都嵌在 **设置 → 显示** 页最底部，改完点一次「重启系统界面」统一生效。

当前版本：**1.0**（versionCode 31）· 实测环境 Pixel Experience Plus 13（Android 13，Redmi K30 Pro Zoom / lmi）· 支持 Android 12+（API 31+）

---

## 已实现

### 通知图标

| 面板项 | 说明 | 实现 |
|---|---|---|
| 图标兜底修复 | 小图标加载失败或只剩白块时，改用应用图标显示 | `IconFallbackHook` hook `StatusBarIconView#updateDrawable(boolean)`，24×24 位图采样判断是否为空白/纯色块 |
| 一律使用应用图标 | 不看小图标本身，通知统一显示应用自己的图标 | 同上，默认开；已替换的视图用 `WeakHashMap` 打标 |
| 图标形状跟随系统 | 换上的应用图标按 `config_icon_mask` 裁剪成与启动器一致的外形 | `IconShaper` 用 `PathParser` + `clipPath` 生成 96px 位图 |
| 隐藏状态栏通知图标 | 只藏状态栏那一排通知图标，下拉面板和横幅照常显示 | `StatusBarHideHook` hook `View#onAttachedToWindow` + `StatusBarIconView#setVisibility` |
| 免 tint | 只给已换成应用图标的视图去掉系统单色 tint | `IconTintHook`，按 `WeakHashMap` 标记判断 |

### 运营商信息

| 面板项 | 说明 | 实现 |
|---|---|---|
| 显示 4G | LTE 显示成 4G，载波聚合显示 4G+ | `NetworkLabelHook` hook `TelephonyManager#getNetworkTypeName`，状态栏 / 锁屏 / 快捷设置同步 |
| 运营商中文化 | 换成中国移动、联通、电信、广电；虚拟运营商单独成表（小米移动 / 蜗牛移动 / 阿里通信 / 京东通信 / 天音移动 / 分享通信） | `CarrierNameHook` hook `SubscriptionInfo#getCarrierName`、`ServiceState#getOperatorAlphaLong` 等 |
| 锁屏双卡简化 | 锁屏上两个运营商名之间用细竖线 | `CarrierTextHook`，`ReplacementSpan` 画 1dp 竖线（高度 60% 字高），深浅色主题跟随 |
| 修改分隔符 | 分隔符改用字符 `\|` | 同上，切换成纯文本竖线 |
| 数据网络图标优化 | 信号图标不再显示感叹号；公共 WiFi 登录页也不再自动提示 | `NetworkIconHook` 抹掉 `SignalDrawable` 的 cut 状态位 + 系统侧 `captive_portal_mode` 置 0、检测端点换国内 |
| 图标管理 | 前往「系统界面调节工具」隐藏状态栏图标 | 点击后 `startActivity(com.android.systemui/.DemoMode)`，进系统原生 Tuner，点第一项「状态栏」即开关列表 |
| 重启系统界面 | 应用上面的开关（发 `com.aosp.carrier.RESTART` 广播，只重启 SystemUI，不重启整机） | `Inject` |

---

## 安装

1. 安装 `pixel-fix-1.0.apk`（纯 APK，不打包 Magisk 刷入包）
2. LSPosed 里启用模块，作用域勾 **两个**：
   - `com.android.systemui`
   - `com.android.settings`
3. 重启一次系统界面（或在设置 → 显示 页底部点「重启系统界面」）
4. 进 **设置 → 显示**，滑到最底部就是模块面板

> 包名沿用 `com.aosp.carrier`，可直接覆盖安装旧版 carrier-opt。之前装过 `com.aosp.noticonfix` 的建议先卸载，只留这一个模块。

## 验证是否生效

```bash
adb shell am broadcast -a com.aosp.carrier.PING -p com.android.systemui
adb logcat | grep -E "CARRIER-OPT"
```

日志里 `hook systemui` / `hook settings` 后面会跟着各 hook 的状态：
`4g,name,sep,icon,nfix-tint,nfix-fallback,nfix-sbhide,hide` 是正常，带 `!` 表示那个 hook 抛异常（只记日志，不拖垮进程）。

## 已知限制

- 只在 Pixel Experience Plus 13（Android 13）上完整验证过，换别的类原生 ROM 要看注入点是否同名：面板挂在 `com.android.settings.DisplaySettings`。
- 「图标管理」落的是原生「系统界面调节工具」首页，不是直接落状态栏开关页。
- 运营商汉化会替换 `ServiceState` 读到的英文名，个别按英文名判断的三方 App 可能受影响（可单独关掉）。
- 通知图标替换依赖 `StatusBarIconView` 的内部方法名，其他 ROM 版本若改名需对应调整。

## 免责声明

本模块通过 LSPosed 修改 `com.android.systemui` 与 `com.android.settings` 的运行时行为，属于非官方改动。
使用前请确认自己能接受「系统界面可能 ANR / 需要手动恢复」的代价：

- 出问题先看 `adb logcat` 里的 `CARRIER-OPT`，多数是某个 hook 抛异常，关掉对应开关即可。
- **不要用 `am crash com.android.systemui` 之类的方式强杀**，会触发 LSPosed 安全模式（模块自动停用，需要进管理器手动恢复）。
- SystemUI 卡死时用 `adb shell am force-stop com.android.systemui`，等 8–10 秒会自己拉起来。
- 作者不对刷机、变砖、数据丢失负责；请自行备份，风险自担。

## 代码结构

```
app/src/main/java/com/aosp/carrier/
├── MainHook.java              # 入口，按包名分发 SystemUI / Settings
├── Prefs.java                 # 配置读取（Settings.System 优先，XSharedPreferences 兜底）
├── Sys.java                   # Settings.System 跨进程配置通道（前缀 pe_l10n_）
├── Cfg.java                   # 通知图标相关开关（nfix_ 前缀）
├── Inject.java                # RESTART / PING / PONG / REFRESH 广播
├── CarrierNames.java          # 运营商名 + 虚拟运营商映射表
└── hooks/
    ├── NetworkLabelHook.java  # LTE → 4G / 4G+
    ├── CarrierNameHook.java   # 运营商名汉化、卡槽取值、分段翻译
    ├── CarrierTextHook.java   # 锁屏双卡竖线 / 字符分隔符
    ├── NetworkIconHook.java   # 去感叹号、captive portal
    ├── IconHideHook.java      # 隐藏状态栏图标（读 pe_l10n_hide_icons）
    ├── IconFallbackHook.java  # 通知小图标兜底为应用图标
    ├── IconShaper.java        # 按 config_icon_mask 裁剪应用图标
    ├── IconTintHook.java      # 已替换图标免系统单色 tint
    ├── StatusBarHideHook.java # 隐藏状态栏通知图标
    └── SettingsPanelHook.java # 设置 → 显示 页底部的开关面板
```

## 本地构建

```bash
export JAVA_HOME=/path/to/jdk17          # AGP 7.4.2 需要 JDK 17
export ANDROID_HOME=/path/to/android-sdk # 需要 platform 33 + build-tools
gradle :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk（release 走 debug 签名）
```

## 版本记录

| 版本 | 内容 |
|---|---|
| 1.0 | 「类原生图标修复」并入「类原生运营商信息优化」：通知图标兜底 / 形状跟随 / 免 tint / 隐藏状态栏通知图标；移除搜网加速；撤销右侧系统图标限量与不折叠 |
| 3.0（carrier-opt） | 版本号归整，面板文案定稿 |
| 2.22（carrier-opt） | 图标管理改文案：前往「系统界面调节工具」隐藏状态栏图标 |
| 2.1 – 2.20（carrier-opt） | 注入点改到 `DisplaySettings`；运营商汉化按卡槽取 `gsm.operator.alpha`；锁屏双卡竖线；虚拟运营商表 |
| 2.0（carrier-opt） | 无界面化：删桌面图标与模块设置页，开关嵌进设置页 |
| 1.0（carrier-opt） | 首个版本，带模块设置页与快捷设置磁贴 |
