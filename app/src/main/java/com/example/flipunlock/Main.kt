package com.example.flipunlock

import com.example.flipunlock.hook.BaseHook
import com.example.flipunlock.hook.cutout.CutoutAlwaysHook
import com.example.flipunlock.hook.fliphome.RecentsCacheFix
import com.example.flipunlock.hook.fliphome.WidgetRemove
import com.example.flipunlock.hook.fliphome.WidgetTouchPassthrough
import com.example.flipunlock.hook.ime.SogouInputHook
import com.example.flipunlock.hook.system_server.AppFullscreen
import com.example.flipunlock.hook.system_server.AppInterceptCacheFix
import com.example.flipunlock.hook.system_server.AppWhitelist
import com.example.flipunlock.hook.system_server.CutoutZeroHook
import com.example.flipunlock.hook.system_server.DeviceStatePin
import com.example.flipunlock.hook.system_server.ImmersiveStatusBar
import com.example.flipunlock.hook.system_server.InputMethodHook
import com.example.flipunlock.hook.system_server.InterceptUnlock
import com.example.flipunlock.hook.system_server.PackageInstallerSwap
import com.example.flipunlock.hook.system_server.ThirdPartyDisplayRotationHook
import com.example.flipunlock.hook.systemui.AodHook
import com.example.flipunlock.hook.systemui.ControlCenterHook
import com.example.flipunlock.hook.systemui.FlashlightHook
import com.example.flipunlock.hook.systemui.ClassicControlCenterHook
import com.example.flipunlock.hook.systemui.NotifMenuFixHook
import com.example.flipunlock.hook.util.currentProcessName
import com.example.flipunlock.hook.util.log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

internal var module: Main? = null

/**
 * 无属性层版本（2026-08-17 新建, FlipOuterUnlock_NoProp）。
 *
 * 定位: 属性 4(flip 原生)形态的通用模块 —— 不伪装手机、不需要 KSU 属性层,
 * 保持 fliphome 原生外屏桌面方案。集 90833c4/unlock2/lite/262 各项目之力,
 * 只保留属性 4 下真实有用的修复。
 *
 * 组织: 一文件一功能, 按目标应用目录聚合(工作准则 §5/§6):
 *   system_server/   system_server 进程(拓扑/全屏/白名单/输入法/AOD框架侧)
 *   systemui/        com.android.systemui 进程(AOD/手电筒/控制中心/通知菜单)
 *   fliphome/        com.miui.fliphome(外屏桌面小部件/最近任务/触摸透传)
 *   ime/             com.sohu.inputmethod.sogou.xiaomi(输入法)
 *   cutout/          全进程 cutout 构造(双机型全屏, 相机走非 null cutout 防御)
 *
 * 排除(2026-08-17 定稿): 身份伪装系(DeviceIdentity/ScreenType/TinyScreenFix/
 *   Flip1AodIdentity/CameraReverse)、CameraFixHook(属性4无用)、SFDeviceGestureHook
 *   (fliphome 方案不需要 miuihome 手势)、RotationFix/VolumeKeyRemap(属性4原生自带)、
 *   CutoutRemove/Flip2CutoutLetterbox(属性1方案, 由 CutoutAlwaysHook 替代)、
 *   SystemUiKeyguardFix(属性4原生正常)、LauncherRoute(改默认桌面)。
 */
class Main : XposedModule() {

    // ── App-process hooks (onPackageReady) ──────────────────────────
    // 每个条目=一个完整功能; dispatch 按 targetPackages 匹配
    // ("*" = 通配, 只首次触发取 framework classloader)。
    private val packageHooks = listOf<BaseHook>(
        CutoutAlwaysHook,           // cutout: 全进程空 cutout 构造 → 全局全屏(双机型; 相机走 #2 非 null cutout 防御, 不闪退)
        FlashlightHook,             // systemui: 手电筒(跳弹窗 + setFlipListening 直接 toggle)
        ControlCenterHook,          // systemui: flip 控制中心 COMPACT 编辑按钮 + device center 尺寸(移植 MixFlipMod, unlock2 重写)
        ClassicControlCenterHook,   // [2026-11-30] 经典二合一控制中心(ui.classic_cc, **默认关**; 属性4 原生 COMPACT 调优更完整)
        NotifMenuFixHook,           // systemui: 外屏通知菜单按普通手机样式(移植 MixFlipMod hookNotification, 补全逻辑链)
        AodHook,                    // systemui: 外屏 AOD(双机型: flip1 亮屏钉 DOZE_AOD + 多样式; flip2 OS4 切断 FlipLinkage 样式替换, 修的"选择样式不生效")
        SogouInputHook,             // ime: 输入法键盘高度/布局修复
        WidgetRemove,               // fliphome: 外屏桌面小部件移除
        RecentsCacheFix,            // fliphome: 最近任务缓存
        WidgetTouchPassthrough,     // fliphome: 外屏桌面小部件触摸透传
    )

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        module = this
        log("Main: onModuleLoaded — process=${currentProcessName()}")
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        log("Main: onSystemServerStarting")
        // DisplayStateHook.hook(param)   // [2026-08-19 注释] 属性4原生 display 布局已正确(折叠外屏/展开内屏);
        //                                    hook DeviceStateToLayoutMap.get 强制 state0 → applyLayoutLocked NPE
        //                                    (LogicalDisplay null, android.display 崩, LSP 安全模式) — 双机型属性4均不需要
        CutoutZeroHook.hook(param)     // system_server 端 cutout 源头清零(calculateDisplayCutoutForRotation→NO_CUTOUT, refMD §17)
        DeviceStatePin.hook(param)     // [★默认关闭] persist.flipunlock.devicestate.pin: 物理折叠态钉死到外屏单屏态(默认 4, 不带 TRIGGER_SLEEP; §44.9)
        AppFullscreen.hook(param)      // size-compat 禁用(全屏)
        AppWhitelist.hook(param)       // 外屏 app 白名单(全部 app setForceDisplayCompatMode allowstart)
        AppInterceptCacheFix.hook(param) // 拦截判定缓存修复: hasActivityInterceptionKey→false(被拦过缓存 true 导致放行无效, 2026-09-18 国际版)
        // [2026-11-16] 属性 4(NoProp) 合盖时 sFolded=true -> 拦截真的会发生。
        // 4.0.3 起 InterceptActivityController 由 MiuiStubRegistry.loadJar 从独立 jar 动态加载
        // (不在主 classpath), AppInterceptCacheFix ② 的 loadClass 必失败 -> 这里捕获 child
        // ClassLoader 后直接 hook isInterceptListUnCheckFold→false。开关 persist.flipunlock.app.intercept。
        InterceptUnlock.hook(param)
        PackageInstallerSwap.hook(param)  // [2026-11-25] 默认安装器换 AOSP(状态层+路由层)
        InputMethodHook.hook(param)    // IME 外屏自由(shouldShowCurrentInput→true / 转屏 toast 抑制)
        AodHook.hookFramework(param)   // AOD framework 侧(双机型入口; #1/#2 已 DISABLED)
        ImmersiveStatusBar.hook(param) // [2026-11-23] 外屏默认沉浸: 状态栏 114px 让给应用(forced-hide 通道)
        // [2026-11-28] 第三方 App 在外屏取景上下颠倒: 显示信息出站口把「竖屏 180」归一化成 0
        //   (从 unlock2 移植; 根因与身份无关, 属性 4 下同样成立; 属性 4 若本来发 0 则是 no-op)。
        //   见 refMD Camera.md §13.12 / §13.12.5。
        ThirdPartyDisplayRotationHook.hook(param)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        log("Main: onPackageReady pkg=${param.packageName} first=${param.isFirstPackage} proc=${currentProcessName()}")
        AppFullscreen.hookApp(param)   // app 端全屏(size-compat 禁用, 双机型)
        packageHooks.forEach { hook ->
            val isWildcard = hook.targetPackages.contains("*")
            val isTargeted = hook.targetPackages.contains(param.packageName)
            if (!isWildcard && !isTargeted) return@forEach
            // "*" hooks 用第一个包的 classloader(framework 类), 后续包跳过避免重复 hook
            if (isWildcard && !param.isFirstPackage) return@forEach
            log("Main: loading ${hook.javaClass.simpleName} for ${param.packageName}")
            hook.hook(param)
        }
    }
}
