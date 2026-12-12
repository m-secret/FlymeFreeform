package io.github.msecret.flymefreeform

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.provider.Settings
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 统一的设计语言 —— **ColorOS 17 观感**（在本项目里手写实现）。
 *
 * 2026-12-12 从 Material 3 口径改成 ColorOS 17（用户：「页面能不能用 coloros17 的风格」）：
 * **全局一套大圆角**（[SHAPE_MEDIUM] 20dp）、卡片靠**底色差 + 阴影**分层（**不描边**，见 [cardShape]）、
 * 底栏改成**浮岛胶囊**（见 [TabStrip]）、按压泛光用**主色**（[rippleOver]）、选中药丸带弹性。
 * 下面 M3 的 color roles / type scale 仍然沿用（ColorOS 也是按角色分色）。
 *
 * ## 为什么是手写
 *
 * 本模块刻意不引入任何 AndroidX / `com.google.android.material` 依赖（面板是 Service 里的
 * 普通 View，加依赖会牵出一整套 ui/appcompat 传递依赖）。所以这里直接用原生 View 复刻
 * M3 的四个要点：**color roles、shape scale、type scale、state layer（ripple）**。
 *
 * ## 1. Color roles（绿色种子，light / dark 两套）
 *
 * M3 的关键不是「用了什么颜色」，而是**颜色按角色分配**——同一个值只做一件事：
 *
 * | role | 用在哪 |
 * | --- | --- |
 * | `primary` | 强调文字、选中态、开关/滑块、主按钮底 |
 * | `primaryContainer` | 主按钮以外的浅色强调底（胶囊、徽标） |
 * | `surface` | 页面底色 |
 * | `surfaceContainerLowest` | 卡片 / 列表容器（浮在页面上的一层） |
 * | `onSurface` | 正文标题 |
 * | `onSurfaceVariant` | 次级说明 |
 * | `outlineVariant` | 分隔线 |
 * | `error` / `errorContainer` | 危险操作 |
 *
 * ### 深色（2026-10-20）
 *
 * 同一套 role 有**两份取值**（[LIGHT] / [DARK]），`COLOR_*` 都是「读当前 palette」的 getter。
 * 谁来决定用哪份：设置 → 外观，三档（跟随系统 / 浅色 / 深色，见 [SettingsStore.themeMode]）。
 *
 * ★ **建界面前必须调一次 [attach]**：颜色是在建 View 时烘进 drawable / Paint 的，
 *   建完之后改 palette 不会回头刷。Activity 的 `onCreate` 第一件事、服务建浮层前都要调。
 * ★ 深色下有一条和浅色时代相反的硬规矩：**卡片要比页面亮一档**（浅色是白卡压灰底）。
 *   两者同色时卡片边界消失，整页退化成「一堆块糊在一起」——这条在两种模式下都成立。
 *
 * 上一版的毛病是「想到什么颜色写什么颜色」，绿、黑、灰、红各自为政；按角色分配之后，
 * 同一个语义在全 App 里永远同一个色。
 *
 * ## 2. Shape scale
 *
 * M3 的形状是一把尺子，不是随手取的数：[SHAPE_XS] 4 / [SHAPE_SMALL] 8 / [SHAPE_MEDIUM] 12 /
 * [SHAPE_LARGE] 16 / [SHAPE_XL] 28。组件只能用这几档。
 *
 * ## 3. Type scale
 *
 * 用 M3 的角色名（[headlineSmall] / [titleMedium] / [bodyMedium] / [labelLarge] …），
 * 而不是「大一点 / 小一点」。**注意 M3 的标题用 Medium(500) 字重，不是 Bold(700)** ——
 * 这是 M3 和上一版观感上最明显的差别：更轻、更克制。
 *
 * ## 4. State layer
 *
 * M3 的可点区域必须有状态层：按下时叠一层 `onSurface` 12% 的覆盖色（[stateLayer]）。
 * 用原生 [RippleDrawable] 实现——它同时负责「水波纹」和「圆角裁剪」两件事。
 *
 * ## 版面铁律（上一版留下的教训）
 *
 * - **相邻圆角不能相切**：每行一张独立圆角小卡、行距又只有几 dp 时，相邻两行的圆角会在缝里
 *   相对，围出一块两头收窄的缺口（用户说的「边上都是凹陷」）。同一组的行必须合并进一张卡
 *   （[CardGroup]），只有整组的外轮廓是圆的。
 * - **底色必须与卡片分离**：卡片纯白、页面明确浅灰，两者同色时卡片边界消失，
 *   就退化成「一堆块糊在一起」。
 *
 * ## 尺寸基准
 *
 * 一律以 **400dp 短边**为设计基准、按屏幕短边等比缩放，大屏小屏占屏比例一致。
 */
object Ui {

    // ---- 主题：明 / 暗两套配色 ----
    //
    // 颜色**不再是** `const val`：夜间模式要求同一套 role 在运行时给出不同的值，
    // 而 Kotlin 的 const 会在编译期内联死。现在每个 role 都是「读当前 palette」的 getter，
    // **调用点一个字都不用改**（`Ui.COLOR_PRIMARY` 仍然照写），面板类里那些
    // `const val = Ui.COLOR_*` 改成 `val get()` 即可。
    //
    // ★ 谁负责切换：[attach] 必须在**建任何界面之前**调一次（每个 Activity 的 onCreate、
    //   服务建浮层前）。palette 是进程级单例，不 attach 就沿用上一次（首次是浅色）。
    //   「模式自适应」= 默认 [SettingsStore.THEME_MODE_AUTO]，按系统 uiMode 走；
    //   用户在「设置 → 外观」里可以强制浅色 / 深色（见 [applyAppNightMode]）。

    /**
     * 一套配色。
     *
     * 两个 role 之外的东西（尺寸、形状、字重）不随主题变，所以只装颜色。
     */
    private class Palette(
        val primary: Int,
        val onPrimary: Int,
        val primaryContainer: Int,
        val onPrimaryContainer: Int,
        val surface: Int,
        val surfaceContainer: Int,
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val outline: Int,
        val outlineVariant: Int,
        val error: Int,
        val errorContainer: Int,
        val onErrorContainer: Int,
        val stateLayer: Int,
        val accentSoft: Int,
        val textWeak: Int,
        /** 玻璃浮岛的**半透明底色**：能透出下面滚过的内容，才叫液态玻璃。 */
        val glassFill: Int,
        /** 玻璃顶缘的一层反光渐变（上亮下透）。 */
        val glassHighlight: Int,
        /**
         * 浮岛边缘那道**1px 细线**。
         *
         * 浮岛没有这道线时，白卡上只能靠底色差和投影去「猜」边界，用户的原话是「看不清」。
         * 1px 是**线**，不是那圈 2dp 的 ambient 阴影（那才是「若隐若现的黑带」），别混为一谈。
         */
        val glassEdge: Int,
        /** 卡片填充：**半透明白**，透出底下的页面光晕才叫「通透」；纯白是不透明的贴纸。 */
        val cardFill: Int,
        /** 卡片顶缘高光（上亮下透，同浮岛那层反光）。 */
        val cardGloss: Int,
        /** 页面背景上那两团极淡的主色光晕。 */
        val aurora: Int,
    )

    /**
     * 浅色（沿用重构前那一版，用户两次否掉了 M3 压深的绿）。
     *
     * `primary` 就是 `#1D9E75`：它以前鲜亮通透，压深之后整页发闷。观感优先，不为 4.5:1
     * 的正文对比度折中——它主要用在标题字重、图标、按钮这种大字号/大面积的位置。
     * `surface` 是**中性冷灰** `#F5F6F8`（不是带绿的灰），白卡压上去才干净。
     */
    private val LIGHT =
        Palette(
            primary = 0xFF1D9E75.toInt(),
            onPrimary = 0xFFFFFFFF.toInt(),
            primaryContainer = 0xFFB7EFDC.toInt(),
            onPrimaryContainer = 0xFF00301C.toInt(),
            surface = 0xFFF5F6F8.toInt(),
            surfaceContainer = 0xFFFFFFFF.toInt(),
            onSurface = 0xFF1A1A1A.toInt(),
            onSurfaceVariant = 0xFF737373.toInt(),
            outline = 0xFFD8DDE2.toInt(),
            outlineVariant = 0x0F000000,
            error = 0xFFBA1A1A.toInt(),
            errorContainer = 0xFFFFDAD6.toInt(),
            onErrorContainer = 0xFF410002.toInt(),
            stateLayer = 0x1F1A1A1A,
            accentSoft = 0x1F1D9E75,
            textWeak = 0xFFB0B0B0.toInt(),
            // ★ **实心**（用户 2026-12-12：「不要保留底部的颜色，做成实心的」）。
            // 玻璃要靠抓帧模拟模糊，而抓帧必须遍历整个列表、只能节流，两次抓帧之间的空档
            // 会留下内容残影；Android 的 View 层又没有 backdrop blur 可用。索性做实心：
            // 没有残影、没有色阶，边界靠 1px 细线 + 朝下投影。
            glassFill = 0xFFFFFFFF.toInt(),
            glassHighlight = 0,
            glassEdge = 0x33000000,
            cardFill = 0xF7FFFFFF.toInt(),
            cardGloss = 0x59FFFFFF,
            aurora = 0x1F1D9E75,
        )

    /**
     * 深色（M3 dark，同一个绿色种子）。
     *
     * 三条硬要求，改色值时别破坏：
     * 1. **卡片必须比页面亮一档**（[COLOR_SURFACE_CONTAINER] vs [COLOR_SURFACE]）——
     *    两者同色时卡片边界消失，就退化成「一堆块糊在一起」（类注释里那条浅色时代的铁律，
     *    在深色下同样成立，只是方向反过来：卡片亮、页面暗）。
     * 2. **primary 要比浅色版更亮**：`#1D9E75` 压在 `#101413` 上对比度只有 3.1:1，
     *    标题和开关会发闷。`#4FD8AC` 是同一色相提亮的结果，深底上通透、和浅色版是同一个绿。
     * 3. **半透明的 state layer / 分隔线要换成白色系**：`0x1F1A1A1A`（黑 12%）压在深色上
     *    等于「更黑」，按下去完全没有反馈。
     */
    private val DARK =
        Palette(
            primary = 0xFF4FD8AC.toInt(),
            onPrimary = 0xFF00382A.toInt(),
            primaryContainer = 0xFF0B4C39.toInt(),
            onPrimaryContainer = 0xFF9FF2D3.toInt(),
            surface = 0xFF101413.toInt(),
            surfaceContainer = 0xFF1A1E1D.toInt(),
            onSurface = 0xFFE6E8E7.toInt(),
            onSurfaceVariant = 0xFF9BA1A0.toInt(),
            outline = 0xFF3A4140.toInt(),
            outlineVariant = 0x1FFFFFFF,
            error = 0xFFFFB4AB.toInt(),
            errorContainer = 0xFF93000A.toInt(),
            onErrorContainer = 0xFFFFDAD6.toInt(),
            stateLayer = 0x1FFFFFFF,
            accentSoft = 0x334FD8AC,
            textWeak = 0xFF6E7473.toInt(),
            glassFill = 0xFF1A1E1D.toInt(),
            glassHighlight = 0,
            glassEdge = 0x2EFFFFFF,
            cardFill = 0xE61A1E1D.toInt(),
            // ★ 深色**不画**卡片顶部渐变：8bit 在暗部每一级色差都看得见，18 级铺在
            // 0.55 卡高上就是一条条横纹（用户：「卡片的黑色色阶还是很明显」）。
            // 深色卡片靠「比页面亮一档」区分就够，反光只在浅色下有存在感。
            cardGloss = 0,
            aurora = 0x2E4FD8AC,
        )

    /** 当前生效的配色，由 [attach] 写入。 */
    @Volatile
    private var theme: Palette = LIGHT

    /** 当前是不是深色。给需要「按深浅分叉」的地方用（例如自绘控件选描边色）。 */
    val isDark: Boolean get() = theme === DARK

    /**
     * 按当前设置 / 系统重新解析配色，并把 Activity 的系统栏也对齐。
     *
     * ★ **必须在建任何 View 之前调用**：所有 `COLOR_*` 都是「读这一刻的 palette」，
     * View 一旦建好，颜色就烘进 drawable / Paint 里了，改 palette 不会回头刷已存在的 View。
     *
     * [context] 传 Activity 时顺手把状态栏 / 导航栏的图标深浅也设对（见 [styleSystemBars]）。
     */
    fun attach(context: Context) {
        attachAs(context, resolveDark(context))
    }

    /**
     * 按**指定**的深浅换 palette。
     *
     * 用于「用户刚点了某一档」那一刻：这时 `resources.configuration` 还是上一档的值
     * （应用级夜间模式要等 [applyAppNightMode] 之后才跟上），只能由调用方把目标色算好传进来。
     */
    fun attachAs(context: Context, dark: Boolean) {
        theme = if (dark) DARK else LIGHT
        (context as? Activity)?.let(::styleSystemBars)
    }

    /**
     * 按设置解析「现在该不该用深色」。
     *
     * ★ **先看设置、再看系统**：`setApplicationNightMode` 触发的配置变更要过一拍才落到
     * `resources.configuration` 上，而界面是当场建的。只读系统的话，从「深色」切到「浅色」
     * 会有一瞬间仍按旧 uiMode 画（用户看到的就是「切了没反应，退出再进才好」）。
     *
     * ★ 「跟随系统」读 `resources.configuration`：应用级夜间模式是 AUTO 时，它就是系统值；
     * 而且 Activity 被系统重建 / 收到配置变更时，这一份**一定**已经是新的。
     */
    fun resolveDark(context: Context): Boolean =
        when (SettingsStore(context).themeMode) {
            SettingsStore.THEME_MODE_LIGHT -> false
            SettingsStore.THEME_MODE_DARK -> true
            else ->
                (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
        }

    /**
     * 系统**真正**的深浅（不受应用级夜间模式影响）。
     *
     * 只在「用户点了跟随系统」那一刻用：那时 `resources.configuration` 还是上一档强制值，
     * 只能问系统本身。三个来源的可靠性：
     * - `Resources.getSystem()`：Activity 被系统重建的那一拍**还没跟上**（实测仍报旧值）；
     * - 系统设置 `ui_night_mode`（1 = 浅 / 2 = 深）：就是状态栏那个开关，写下去立刻是新的；
     * - 定时深色时它是 0/3，退回系统资源的实际 uiMode。
     */
    fun systemDark(context: Context): Boolean {
        val raw = runCatching {
            Settings.Secure.getInt(context.contentResolver, "ui_night_mode")
        }.getOrNull()
        return when (raw) {
            2 -> true
            1 -> false
            else ->
                (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * 把「外观」三档同步给系统：应用级 uiMode 一改，资源目录（`values-night`）、
     * 系统控件（Switch / SeekBar / 对话框）就都跟着走，不用逐个手写。
     *
     * ⚠️ 只在 [FlymeApp.onCreate]（启动）和设置页改档时调：它会触发一次配置变更，
     * 前台 Activity 会被重建。**别放进 [attach]**，那会每建一页就请求一次变更。
     */
    fun applyAppNightMode(context: Context) {
        val manager = context.getSystemService(UiModeManager::class.java) ?: return
        manager.setApplicationNightMode(
            when (SettingsStore(context).themeMode) {
                SettingsStore.THEME_MODE_LIGHT -> UiModeManager.MODE_NIGHT_NO
                SettingsStore.THEME_MODE_DARK -> UiModeManager.MODE_NIGHT_YES
                else -> UiModeManager.MODE_NIGHT_AUTO
            },
        )
    }

    /**
     * 状态栏 / 导航栏：底色与页面同底，图标深浅跟着主题走。
     *
     * targetSdk 35+ 强制 edge-to-edge，`statusBarColor` 在多数 ROM 上已经不起作用（留着无害，
     * 老 ROM 上仍有效）；真正决定「白色图标还是深色图标」的是 insetsController 的 appearance。
     *
     * ⚠️ **必须先摸一下 `window.decorView`**：本函数是在 `Activity.onCreate` 最开头调的
     * （配色要在建 View 之前定好），那时 DecorView 还没建。Android 16 / ColorOS 17 上
     * `PhoneWindow.getWindowInsetsController()` 内部直接取 `mDecor.getWindowInsetsController()`，
     * mDecor 为 null 就是**空指针崩溃**（真机复现：启动即闪退，`am_crash` 里的
     * `NullPointerException ... DecorView.getWindowInsetsController()`）。
     * 摸一下 decorView 会当场 `installDecor()`，之后取 controller 就安全了。
     */
    private fun styleSystemBars(activity: Activity) {
        val window = activity.window ?: return
        @Suppress("DEPRECATION")
        window.statusBarColor = COLOR_SURFACE
        @Suppress("DEPRECATION")
        window.navigationBarColor = COLOR_SURFACE
        // ★ 这一行不是为了用它的返回值，是为了逼 DecorView 就位（见上面的 NPE 说明）。
        window.decorView
        val controller = window.insetsController ?: return
        val mask =
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        controller.setSystemBarsAppearance(if (isDark) 0 else mask, mask)
    }

    // ---- Material 3 color roles ----
    //
    // 每一个都是**当前 palette** 的投影（见上面的 [LIGHT] / [DARK]），文档写在 [Palette] 与
    // 两个取值处，这里只留「这个 role 用在哪」。

    /** primary：强调色本体（选中文字、开关、主按钮底）。 */
    val COLOR_PRIMARY: Int get() = theme.primary

    /** onPrimary：放在 primary 上的文字。 */
    val COLOR_ON_PRIMARY: Int get() = theme.onPrimary

    /** primaryContainer：浅色强调底（胶囊、徽标、选中底）。 */
    val COLOR_PRIMARY_CONTAINER: Int get() = theme.primaryContainer

    /** onPrimaryContainer：放在 primaryContainer 上的文字。 */
    val COLOR_ON_PRIMARY_CONTAINER: Int get() = theme.onPrimaryContainer

    /** surface：页面底色。 */
    val COLOR_SURFACE: Int get() = theme.surface

    /** surfaceContainerLowest：卡片 / 列表容器的底色。 */
    val COLOR_SURFACE_CONTAINER: Int get() = theme.surfaceContainer

    /** onSurface：正文与标题。 */
    val COLOR_ON_SURFACE: Int get() = theme.onSurface

    /** onSurfaceVariant：次级说明文字（浅色是 `#8A8A8A`，深色相应提亮）。 */
    val COLOR_ON_SURFACE_VARIANT: Int get() = theme.onSurfaceVariant

    /** outline：组件描边。 */
    val COLOR_OUTLINE: Int get() = theme.outline

    /**
     * outlineVariant：分隔线色。
     *
     * **现在基本用不到了**：卡片组内部不再画分隔线（见 [CardGroup.restyle]）——用户两轮反馈
     * 「横线太显眼 / 还是不好看」，而重构前那一版根本没有组内横线。留这个 role 给少数确实需要
     * 一条细分隔的地方（如日志框的表头）。
     */
    val COLOR_OUTLINE_VARIANT: Int get() = theme.outlineVariant

    val COLOR_ERROR: Int get() = theme.error
    val COLOR_ERROR_CONTAINER: Int get() = theme.errorContainer
    val COLOR_ON_ERROR_CONTAINER: Int get() = theme.onErrorContainer

    /** state layer 覆盖色：onSurface 的 12%（深色下是白色 12%）。 */
    internal val STATE_LAYER: Int get() = theme.stateLayer

    /** 玻璃浮岛的半透明底（白 72% / 深色 85%）。 */
    internal val COLOR_GLASS_FILL: Int get() = theme.glassFill

    /** 玻璃顶缘反光渐变。 */
    internal val COLOR_GLASS_HIGHLIGHT: Int get() = theme.glassHighlight

    /** 浮岛边缘那道 1px 细线（不是阴影，别拿去当描边铺在卡片上）。 */
    internal val COLOR_GLASS_EDGE: Int get() = theme.glassEdge

    /** 卡片填充（半透明白 / 深色近不透明亮一档），见 [Palette.cardFill]。 */
    internal val COLOR_CARD_FILL: Int get() = theme.cardFill

    /** 卡片顶缘高光。 */
    internal val COLOR_CARD_GLOSS: Int get() = theme.cardGloss

    /** 页面背景上的淡彩光晕。 */
    internal val COLOR_AURORA: Int get() = theme.aurora

    // 兼容旧调用点：语义等价于新角色，保留别名免得一次改散。
    val COLOR_PAGE_BG: Int get() = COLOR_SURFACE
    val COLOR_CARD: Int get() = COLOR_SURFACE_CONTAINER
    val COLOR_ACCENT: Int get() = COLOR_PRIMARY
    val COLOR_ACCENT_SOFT: Int get() = theme.accentSoft
    val COLOR_TEXT_PRIMARY: Int get() = COLOR_ON_SURFACE
    val COLOR_TEXT_SECONDARY: Int get() = COLOR_ON_SURFACE_VARIANT
    val COLOR_TEXT_WEAK: Int get() = theme.textWeak
    val COLOR_DANGER: Int get() = COLOR_ERROR
    val COLOR_DIVIDER: Int get() = COLOR_OUTLINE_VARIANT

    // ---- 形状尺度（ColorOS 17 口径：全系统一套曲率，比 M3 大一档） ----

    const val SHAPE_XS = 6
    const val SHAPE_SMALL = 10
    const val SHAPE_MEDIUM = 20
    const val SHAPE_LARGE = 24
    const val SHAPE_XL = 30

    /** 卡片与容器用 medium（20dp）：ColorOS 17 的卡片曲率，全 App 统一这一个值。 */
    const val RADIUS_CARD = SHAPE_MEDIUM

    /** 单张独立容器（搜索框、日志框）也走同一曲率——C17 的「全局统一圆角」。 */
    const val RADIUS_ROW = SHAPE_MEDIUM

    /** 触发左右滑动切页所需的最小横向位移（dp）。太小会和「点一下」抢。 */
    const val SWIPE_MIN_DP = 56

    /** 组内行的左右内边距；分隔线也跟着它内缩，与文字左边缘对齐。 */
    const val ROW_PADDING_H = 16

    /**
     * 行与行的纵向内边距。
     *
     * 组内不画分隔线之后，行高就是**唯一的**行间区分手段。13 → 16 → **18**：主界面切成三格
     * 之后每格内容都不满一屏，行与行再挤在一起整页就「空且密」——把行本身撑高一点，
     * 卡片才有分量（用户反馈「现在空间比较足，可以适当拉大间距」「每页感觉很空」）。
     */
    const val ROW_PADDING_V = 18

    /** 组与组之间、卡片与卡片之间的间距。**必须是实缝**（见类注释）。 */
    const val SPACE_CARD = 16

    /** 区块标题的上方留白。 */
    const val SPACE_SECTION_TOP = 30

    /** 按钮按下的缩量、时长与回弹幅度（ColorOS 17 的柔性反馈）。 */
    private const val PRESS_SCALE = 0.97f
    private const val PRESS_MS = 90L
    private const val PRESS_OVERSHOOT = 1.2f

    /**
     * 不可用项的透明度（M3 的 disabled 标准值）。
     *
     * **只淡文字与图标，不淡整行**：整行 alpha 会把白色行底也一起透掉，露出页面底色，
     * 看上去像「这里破了个洞」，比不灰还难看。
     */
    const val DISABLED_ALPHA = 0.38f

    /**
     * 尺寸基准：以 400dp 短边的屏幕为设计基准，其它屏幕按短边比例等比缩放。
     *
     * 实际算出来的是 [CornerGeometry.designShortEdgePx] —— 它用的是 **dp 短边**口径，
     * 并且**把大屏的放大封了顶**（见那里的说明）。早先这里直接拿短边**像素**当基数，
     * 手机上凑巧对（1272px ÷ 3.5 ≈ 363dp ≈ 400dp），平板就被放大 2.29 倍，
     * 条目巨大、底栏顶到天花板。
     */
    private const val BASE_SHORT_EDGE_DP = 400f

    /** 等效短边（px），见 [CornerGeometry.designShortEdgePx]。 */
    private fun shortEdge(context: Context): Float = CornerGeometry.designShortEdgePx(context)

    /** 按屏幕短边比例算尺寸（px）。参数是「400dp 屏上的 dp 值」。 */
    internal fun dp(context: Context, value: Int): Int =
        (value / BASE_SHORT_EDGE_DP * shortEdge(context)).toInt()

    /** 同 [dp]，但接受 M3 shape/type 里出现的小数（4.5dp 这类）。 */
    internal fun dpF(context: Context, value: Float): Int =
        (value / BASE_SHORT_EDGE_DP * shortEdge(context)).toInt()

    /** 文字大小：按屏幕短边等比缩放，参数是「400dp 屏上的 sp 值」。 */
    internal fun sp(context: Context, designSp: Float): Float =
        designSp / BASE_SHORT_EDGE_DP * shortEdge(context)

    /**
     * 标题 / 强调用的字重。
     *
     * **不用 `Typeface.BOLD`**：系统字体（ColorOS 是 OPPO Sans）没有真正的中文 bold face，
     * `DEFAULT_BOLD` 是**合成加粗**——笔画糊成一坨、字宽还会变，和官方那种干净的中等字重
     * 完全不是一回事。`sans-serif-medium` 在 OPPO 设备上解析到 OPPO Sans Medium，其它 ROM
     * 上也有对应的中等字重，跨设备都不会掉成假粗。
     */
    internal val mediumTypeface: Typeface by lazy {
        Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /** 正文用的常规字重：显式点名 sans-serif，别让个别 ROM 的默认族落到细体上。 */
    internal val regularTypeface: Typeface by lazy {
        Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private fun TextView.m3(context: Context, designSp: Float, weight: Int = Typeface.NORMAL) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(context, designSp))
        typeface = if (weight >= Typeface.BOLD) mediumTypeface else regularTypeface
    }

    /**
     * 给任意底画出下发一个 [RippleDrawable]：状态层 + 水波纹，并把波纹裁进底自己的形状里。
     *
     * 裁形状这一步很关键——不裁的话，首行 / 末行的波纹会溢出圆角，在直角区域糊出一块方波。
     */
    private fun rippleOver(
        build: () -> GradientDrawable,
    ): Drawable {
        val content = build()
        val mask = build()
        // 按下的泛光用**主色**而不是黑 12%：ColorOS 17 的「弥散光」是主色光，
        // 黑雾在浅色卡上只会显脏。
        return RippleDrawable(ColorStateList.valueOf(COLOR_ACCENT_SOFT), content, mask)
    }

    // ---- 页面骨架 ----

    /**
     * 页面背景：surface 底 + 两团**极淡的主色光晕**。
     *
     * 纯色底 + 不透明白卡 = 一堆硬边色块，这是「不通透」的根。ColorOS 17 的页面是有光的：
     * 左上角一片淡彩、右下角一片更淡的，卡片半透明时才透得出来层次。
     */
    fun pageBackdrop(context: Context): Drawable = AuroraDrawable(COLOR_SURFACE, COLOR_AURORA)

    /** 页面根容器：**透明**（底色由 [scrollPage] 的 Aurora 铺）+ M3 的 16dp 左右边距。 */
    fun pageRoot(context: Context): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // 自己刷不透明底色会把外层的 Aurora 整片盖掉，光晕就白做了。
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(context, 16), dp(context, 6), dp(context, 16), dp(context, 44))
        }

    /**
     * 把页面内容塞进可滚动容器。
     *
     * [ScrollView.setFillViewport] 打开：内容比屏幕矮时根容器也会被拉到整屏高，
     * 底色因此能铺满，不会在下方露出一条白。
     *
     * **内容一律铺满宽度、不设上限**：早先在这里（以及 [TabbedPage]）给大屏加过「收进
     * 640dp 居中窄列」的限宽，实机（平板 3392×2400）一看是**左右各空出 278dp**，
     * 观感就是「组件没贴边」——用户直接否掉了。大屏要的是**用满**这块屏，不是把它裁成手机。
     */
    fun scrollPage(context: Context, content: View): ScrollView =
        SwipeAwareScrollView(
            context,
            dp(context, SWIPE_MIN_DP),
            ignoreTouchIn = { null },
            swipeable = false,
            onSwipe = {},
        ).apply {
            background = pageBackdrop(context)
            isFillViewport = true
            addView(content)
        }

    /**
     * 同 [scrollPage]，但认得**左右滑动**：横滑超 [SWIPE_MIN_DP] 就回调 `onSwipe(-1 / 1)`。
     *
     * 判定与手感的规矩全在 [SwipeAwareScrollView] 里（和主界面切 tab 同一套）。
     * [ignoreTouchIn] 里的手势不参与判定——搜索框里横拖是在选字，不该被当成切页。
     */
    fun swipeScrollPage(
        context: Context,
        content: View,
        ignoreTouchIn: View? = null,
        onSwipe: (direction: Int) -> Unit,
    ): ScrollView =
        SwipeAwareScrollView(
            context,
            dp(context, SWIPE_MIN_DP),
            ignoreTouchIn = { ignoreTouchIn },
            onSwipe = onSwipe,
        ).apply {
            background = pageBackdrop(context)
            isFillViewport = true
            addView(content)
        }

    // ---- Typography（M3 type scale） ----

    /** 页面大标题：**24sp / Medium**（官方 ColorOS 的大标题不大、也不假粗）。 */
    fun title(context: Context, text: String): TextView =
        TextView(context).apply {
            this.text = text
            m3(context, 24f, Typeface.BOLD)
            setTextColor(COLOR_ON_SURFACE)
            setPadding(dp(context, 4), dp(context, 20), 0, dp(context, 4))
        }

    /**
     * 区块标题：主色短竖条 + 深色粗体标题。
     *
     * M3 的写法是「主色小号标题」，但用户对了两轮口径都是「颜色没有重构前那一版好看」——
     * 那个绿字标题浮在浅灰上既不像导航也不像正文。回到竖条 + 黑字：层级用图形和明度拉开，
     * 颜色留给真正需要强调的地方（开关、选中态、主按钮）。
     */
    fun sectionTitle(context: Context, text: String): View {
        val row =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 4), dp(context, SPACE_SECTION_TOP), 0, dp(context, 10))
            }
        // 3dp 宽的主色短竖条：层级靠**图形 + 明度**拉开（竖条 + 黑字），不靠把标题染成主色
        // ——染成绿字的标题在一片浅灰里既不像导航也不像正文，反而发飘。
        row.addView(
            View(context).apply {
                background =
                    GradientDrawable().apply {
                        cornerRadius = dp(context, 2).toFloat()
                        setColor(COLOR_PRIMARY)
                    }
                layoutParams = LinearLayout.LayoutParams(dp(context, 3), dp(context, 15))
            },
        )
        row.addView(
            TextView(context).apply {
                this.text = text
                m3(context, 14f, Typeface.BOLD)
                setTextColor(COLOR_ON_SURFACE)
                setPadding(dp(context, 8), 0, 0, 0)
            },
        )
        return row
    }

    /**
     * `bodySmall` + onSurfaceVariant：辅助说明。放在卡片**外面**。
     *
     * 文案里可以用 `**加粗**` 标重点——[boldSpans] 会把它变成真正的粗体，而不是显示星号。
     */
    fun hint(context: Context, text: String): TextView =
        TextView(context).apply {
            this.text = boldSpans(text)
            m3(context, 12.5f)
            setTextColor(COLOR_ON_SURFACE_VARIANT)
            setPadding(dp(context, 4), dp(context, 8), dp(context, 4), dp(context, 2))
            setLineSpacing(dpF(context, 3f).toFloat(), 1f)
        }

    /**
     * 把 `**...**` 解析成粗体区间。
     *
     * 说明文字里偶尔需要强调一两个词（「长按拖动」「左右滑动」），但 TextView 不认 Markdown。
     * 与其在每处手工拼 Spannable，不如在这里统一认一种最小的记号：遇到成对的 `**` 就把夹在
     * 中间的那段加粗，其余原样。落单的 `**` 只会被当普通字符留着，不至于影响阅读。
     */
    internal fun boldSpans(text: String): CharSequence {
        if (!text.contains("**")) return text
        val builder = android.text.SpannableStringBuilder()
        var bold = false
        for (part in text.split("**")) {
            if (bold && part.isNotEmpty()) {
                val start = builder.length
                builder.append(part)
                builder.setSpan(
                    android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    start,
                    builder.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            } else {
                builder.append(part)
            }
            bold = !bold
        }
        return builder
    }

    /**
     * 组与组之间的纵向实缝。默认 [SPACE_CARD]。
     *
     * [sizeDp] 是给「这一屏内容少、想让它透气一点」的地方用的：同一个缝在同一次改动里
     * 不该有两个语义（那会变成随手写魔数），所以留出这个入口，而不是各处直接 `View(context)`。
     */
    fun spacer(context: Context, sizeDp: Int = SPACE_CARD): View =
        View(context).apply {
            layoutParams =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(context, sizeDp),
                )
        }

    // ---- 容器 ----

    /**
     * 卡片：圆角 + 半透明填充 + 顶缘反光，**不画描边**。
     *
     * ★ 曾经有一圈 1dp、8% 黑的「光感边」。在浅色页上它就是一圈**若隐若现的黑带**——
     * 官方的分层靠的是「底色差 + 阴影」，从不画线。别再把它加回来。
     */
    fun cardShape(
        context: Context,
        radiusDp: Int = RADIUS_CARD,
    ): Drawable =
        RoundSurfaceDrawable(
            radius = dp(context, radiusDp).toFloat(),
            fill = COLOR_CARD_FILL,
            gloss = COLOR_CARD_GLOSS,
        )

    /**
     * 单张独立容器（不分组时用）。
     *
     * 需要放**多行**时请用 [CardGroup]——两行各自建一张卡贴在一起就会踩到类注释里的铁律。
     */
    fun card(context: Context): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, ROW_PADDING_H), dp(context, 12), dp(context, ROW_PADDING_H), dp(context, 12))
            background = cardShape(context)
            // ★ 不加 elevation：ambient 阴影是**四周均匀一圈淡黑**，在纯白卡 + 浅灰页上就是
            // 用户说的「一圈若隐若现的黑带」。层次靠卡片比页面亮一档 + 半透明透出光晕。
        }

    /** 组内某行的底色：首行圆上方两角、末行圆下方两角、其它行直角。 */
    internal fun rowShape(context: Context, topRounded: Boolean, bottomRounded: Boolean): GradientDrawable {
        val r = dp(context, RADIUS_CARD).toFloat()
        val zero = 0f
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(COLOR_SURFACE_CONTAINER)
            cornerRadii =
                floatArrayOf(
                    if (topRounded) r else zero, if (topRounded) r else zero,
                    if (topRounded) r else zero, if (topRounded) r else zero,
                    if (bottomRounded) r else zero, if (bottomRounded) r else zero,
                    if (bottomRounded) r else zero, if (bottomRounded) r else zero,
                )
        }
    }

    /** 给组内某行刷水波纹（底色由整组提供，行只负责按压反馈）。 */
    internal fun applyRowBackground(
        context: Context,
        view: View,
        topRounded: Boolean,
        bottomRounded: Boolean,
        clickable: Boolean,
    ) {
        // mask 必须是**不透明**的形状，否则波纹根本画不出来；content 传 null 表示行本身透明。
        view.background =
            if (clickable) {
                RippleDrawable(
                    ColorStateList.valueOf(COLOR_ACCENT_SOFT),
                    null,
                    rowShape(context, topRounded, bottomRounded),
                )
            } else {
                null
            }
    }

    // ---- 行控件 ----

    /** 卡片组里一行的基础容器：横向、垂直居中、统一内边距。底色由 [CardGroup] 刷。 */
    fun row(context: Context): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                dp(context, ROW_PADDING_H),
                dp(context, ROW_PADDING_V),
                dp(context, ROW_PADDING_H),
                dp(context, ROW_PADDING_V),
            )
        }

    /**
     * 把若干枚「行内小动作」（[smallAction]）放进**不撑满宽度**的容器里。
     *
     * 纵向 `LinearLayout` 直接 `addView(view)`，默认布局参数是 **MATCH_PARENT 宽**
     * （`LinearLayout.generateDefaultLayoutParams()`：竖排 = 整宽 + wrap 高），
     * 于是那枚「小药丸」会被拉成一整条大按钮——用户反馈「太显眼、占用了一大块」就是这个。
     * 横向容器里的默认参数才是 wrap 宽，药丸才是药丸。
     *
     * 多枚之间留 8dp 实缝：两颗药丸贴在一起会被看成一颗（`marginStart` 只加在第二颗起，
     * 第一颗不加，否则整行会向右偏 8dp）。
     */
    fun actionRow(context: Context, vararg actions: View): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            actions.forEachIndexed { index, action ->
                addView(
                    action,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { if (index > 0) marginStart = dp(context, 8) },
                )
            }
        }

    /** `bodyLarge`：行里的主文字。 */
    fun rowTitle(context: Context, text: String): TextView =
        TextView(context).apply {
            this.text = text
            // 官方 ColorOS 的列表主文就是 16sp / 常规字重：14sp 会显得整页「缩」了一档。
            m3(context, 16f)
            setTextColor(COLOR_ON_SURFACE)
        }

    /**
     * `bodySmall` + onSurfaceVariant：行里的次级说明。
     *
     * ★ 和 [hint] / [AppDialog] 一样认 `**加粗**`（走 [boldSpans]）。
     * 这里原来直接 `this.text = text`，于是 `detail` 里写了 `**` 的地方**星号会原样显示**出来
     * （用户 2026-10-10 报的「没加粗，是样式没识别」——出在「小窗尺寸」页那两条滑块说明上）。
     * 副标题、[switchRow] / [choiceRow] / [seekRow] 的说明都走这个函数，改这一处就全好了。
     */
    fun rowDetail(context: Context, text: String): TextView =
        TextView(context).apply {
            this.text = boldSpans(text)
            m3(context, 13f)
            setTextColor(COLOR_ON_SURFACE_VARIANT)
            setPadding(0, dpF(context, 3f), 0, 0)
        }

    /**
     * 行尾那个 `›` 箭头，表示「这一行点得进去」。
     *
     * 只留这一处定义：[entryRow] / 「关于」卡里的自建行都在用它。以前是三份各自内联的
     * 副本（字号、颜色、左内边距一旦有一处改了，同一张卡里就会有两个大小不一的箭头）。
     */
    fun chevron(context: Context): TextView =
        TextView(context).apply {
            text = "›"
            m3(context, 18f)
            setTextColor(COLOR_ON_SURFACE_VARIANT)
            setPadding(dp(context, 8), 0, 0, 0)
        }

    /**
     * 开关行：左侧主文字（可带一行说明），右侧 [Switch]。
     *
     * 整行可点：手指落在文字上也应该切换开关，不然点起来要够那个小小的滑块。
     */
    /**
     * 开关行。
     *
     * [enabled] = false 时整行不可点、开关也置灰——用于「前置条件没满足就不该能开」的场景，
     * 例如无障碍服务没连上时，「启用窗外点击关闭」开了也不会生效，就不该让人打开。
     */
    fun switchRow(
        context: Context,
        text: String,
        checked: Boolean,
        detail: String? = null,
        enabled: Boolean = true,
        onChange: (Boolean) -> Unit,
    ): View {
        val container = row(context)
        val texts =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(rowTitle(context, text))
                if (!detail.isNullOrBlank()) addView(rowDetail(context, detail))
            }
        container.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val toggle =
            Switch(context).apply {
                isChecked = checked
                isEnabled = enabled
                setOnCheckedChangeListener { _, v -> onChange(v) }
            }
        container.addView(toggle)
        if (enabled) {
            container.isClickable = true
            container.setOnClickListener { toggle.isChecked = !toggle.isChecked }
        } else {
            // 不可点时把点击去掉，[CardGroup] 会据此不再给这一行刷涟漪（见 restyle 里的 clickable）。
            texts.alpha = DISABLED_ALPHA
            toggle.alpha = DISABLED_ALPHA
        }
        return container
    }

    /**
     * 单选行：左侧文字（可带说明），右侧一个对勾。
     *
     * M3 里单选列表的选中标记就是 trailing 的对勾 + primary 色的文字，不用 RadioButton
     * （圆点放在列表右侧会显得像开关，对勾才是「选了这个」的语义）。
     * 对勾占**固定宽度**——不用文字宽度撑，否则切换选项时标题会左右抖动。
     *
     * [enabled] = false 时整行不可选（用于「子项跟着总开关走」的场景，例如窗外关闭的总开关
     * 没打开时，单击 / 双击两项就不该能选）。
     */
    fun choiceRow(
        context: Context,
        title: String,
        detail: String? = null,
        selected: Boolean,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ): View {
        val container = row(context)
        val texts =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(
                    rowTitle(context, title).apply {
                        setTextColor(if (selected) COLOR_PRIMARY else COLOR_ON_SURFACE)
                        typeface = if (selected) mediumTypeface else Typeface.DEFAULT
                    },
                )
                if (!detail.isNullOrBlank()) addView(rowDetail(context, detail))
            }
        container.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val markSize = dp(context, 22)
        val mark =
            TextView(context).apply {
                text = if (selected) "✓" else ""
                m3(context, 16f, Typeface.BOLD)
                setTextColor(COLOR_PRIMARY)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(markSize, markSize)
            }
        container.addView(mark)
        if (enabled) {
            container.isClickable = true
            container.setOnClickListener { onClick() }
        } else {
            // 不可点时把点击去掉，[CardGroup] 会据此不再给这一行刷涟漪（见 restyle 里的 clickable）。
            texts.alpha = DISABLED_ALPHA
            mark.alpha = DISABLED_ALPHA
        }
        return container
    }

    /**
     * 入口行：标题（+ 可选副标题）+ 右侧箭头。
     *
     * 标题与副标题两个 TextView 一起挂在返回 View 的 `tag` 上（[RowTexts]）——需要动态改文案的
     * 入口取出来直接用。**会变的数字放副标题，别塞进标题**：标题长短随计数跳（「管理应用
     * （轮盘 3 / 6）」），整卡的文字左边缘就参差不齐了。
     *
     * [selected]：入口行**自己的值也有「选中」语义**时打开（例如「图标包」那行 —— 选了一个图标包
     * 就等于这一行生效了）。打开后**整行的样式与 [choiceRow] 的选中态完全一致**：标题变主题绿 +
     * `sans-serif-medium`、行尾箭头也变绿。两行放在同一张卡里，用户一眼就能看出"生效的是哪一个"
     * （用户 2026-10-10：「如果选中了把那个箭头变绿，这样用户更清晰，上面俩都是选中了有个绿色对勾」，
     * 紧接着追加：「**os 图标包的文字也和别的一样变绿啊**」）。
     *
     * ★ 为什么**连标题一起**染、而不是只染箭头：只染箭头时标题还是黑的，和上面两行 `choiceRow`
     * 的选中态**对不上**，看着像"这一行只是能点进去"而不是"这一行是当前生效的"。
     * 副标题（[rowDetail]）**不染** —— [choiceRow] 的选中态也没染它，两处保持一致。
     */
    fun entryRow(
        context: Context,
        text: String,
        detail: String? = null,
        selected: Boolean = false,
        onClick: () -> Unit,
    ): LinearLayout {
        val container = row(context)
        val titleView =
            rowTitle(context, text).apply {
                setTextColor(if (selected) COLOR_PRIMARY else COLOR_ON_SURFACE)
                typeface = if (selected) mediumTypeface else Typeface.DEFAULT
            }
        val detailView = if (!detail.isNullOrBlank()) rowDetail(context, detail) else null
        val texts =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(titleView)
                if (detailView != null) addView(detailView)
            }
        container.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        container.addView(
            chevron(context).apply {
                setTextColor(if (selected) COLOR_PRIMARY else COLOR_ON_SURFACE_VARIANT)
            },
        )
        container.tag = RowTexts(titleView, detailView)
        container.isClickable = true
        container.setOnClickListener { onClick() }
        return container
    }

    /**
     * [entryRow] 挂在自己 `tag` 上的两个文本。
     *
     * 为什么要一起交出去：有些入口的文案是**动态的**——「管理应用 / 轮盘 3 / 6」、
     * 「图标包 / 从 xx 读取」。调用方得在刷新时改它，而这些 View 没有 id 可 `findViewById`，
     * 只能顺着 tag 拿。
     *
     * [detail] 在创建时没给 `detail` 的那一行上是 `null`（那一行压根没有副标题）。
     */
    class RowTexts(val title: TextView, val detail: TextView?)

    /**
     * 把 [entryRow] 的产物切成**不可点**：去掉点击 + 整行压暗（[DISABLED_ALPHA]）。
     *
     * 用在「这一项在当前环境下没有意义」的行上——例如非 ColorOS 机型上的「小窗关闭方式」。
     * 只压暗文字不够：那一行右侧还有个 `›` 箭头在暗示「点得进去」，所以整行一起压。
     *
     * 点击**必须去掉**（不只是 `isClickable = false`）：[CardGroup] 是靠 `clickable` 决定
     * 要不要给这一行刷涟漪的（见 [choiceRow] 里同一条注释），留着 `OnClickListener` 会
     * 出现「灰的还能点」。
     */
    fun setRowEnabled(row: View, enabled: Boolean) {
        row.isClickable = enabled
        row.alpha = if (enabled) 1f else DISABLED_ALPHA
        if (!enabled) row.setOnClickListener(null)
    }

    // ---- Buttons（M3 的几种按钮变体） ----

    private fun buttonBase(context: Context, text: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            this.text = text
            m3(context, 14f, Typeface.BOLD)
            gravity = Gravity.CENTER
            // M3 按钮高 40dp、水平内边距 24dp、全圆角（胶囊）。
            setPadding(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 12))
            layoutParams =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            isClickable = true
            setOnClickListener { onClick() }
            // C17 的柔性反馈：按下缩一点、松手带一点点回弹（返回 false，点击照旧由 OnClickListener 接）。
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN ->
                        view.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE).setDuration(PRESS_MS).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(PRESS_MS * 2)
                            .setInterpolator(OvershootInterpolator(PRESS_OVERSHOOT))
                            .start()
                }
                false
            }
        }

    /**
     * 把按钮切成**禁用 / 可用**。
     *
     * `View.isEnabled = false` 会让 `OnClickListener` 不再触发，但背景与文字色不会自动变，
     * 所以这里再用 alpha 统一压暗一遍（[DISABLED_ALPHA]，和列表行的禁用观感一致）。
     */
    fun setButtonEnabled(button: TextView, enabled: Boolean) {
        button.isEnabled = enabled
        button.isClickable = enabled
        button.alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    /**
     * Filled button：primary 底 + onPrimary 字。
     *
     * M3 里一屏**只能有一个** filled button，它是这一页的主行动。
     */
    fun filledButton(context: Context, text: String, onClick: () -> Unit): TextView =
        buttonBase(context, text, onClick).apply {
            setTextColor(COLOR_ON_PRIMARY)
            background = rippleOver { pillShape(context, COLOR_PRIMARY) }
        }

    /**
     * Tonal button：primaryContainer 底 + onPrimaryContainer 字。
     *
     * 次级行动用它，例如「前往开启无障碍服务」——重要但不是主路径。
     * 需要**更轻**的行内动作（例如主界面那个「用 Shizuku 写回无障碍」）用 [smallAction]，
     * 它是 wrap_content 的小药丸，不会横占一整行。
     */
    fun tonalButton(context: Context, text: String, onClick: () -> Unit): TextView =
        buttonBase(context, text, onClick).apply {
            setTextColor(COLOR_ON_PRIMARY_CONTAINER)
            background = rippleOver { pillShape(context, COLOR_PRIMARY_CONTAINER) }
        }

    /** Outlined button：透明底 + outline 描边 + primary 字。 */
    fun outlinedButton(context: Context, text: String, onClick: () -> Unit): TextView =
        buttonBase(context, text, onClick).apply {
            setTextColor(COLOR_PRIMARY)
            background =
                rippleOver {
                    pillShape(context, 0x00000000).apply {
                        setStroke(dp(context, 1), COLOR_OUTLINE)
                    }
                }
        }

    /**
     * Text button：无底无边，只有 primary 文字（M3 里最低优先级的动作）。
     *
     * 保留 [button] 这个名字给旧调用点用，语义上它就是 outlined button。
     */
    fun button(context: Context, text: String, onClick: () -> Unit): TextView =
        outlinedButton(context, text, onClick)

    /** 危险操作（清空 / 移出）：errorContainer 底 + onErrorContainer 字，不抢视觉重心。 */
    fun dangerButton(context: Context, text: String, onClick: () -> Unit): TextView =
        buttonBase(context, text, onClick).apply {
            setTextColor(COLOR_ON_ERROR_CONTAINER)
            background = rippleOver { pillShape(context, COLOR_ERROR_CONTAINER) }
        }

    private fun pillShape(context: Context, color: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(context, 20).toFloat()
            setColor(color)
        }

    /** 小胶囊标签（如「轮盘 2」）。 */
    fun pill(context: Context, text: String, highlighted: Boolean = true): TextView =
        TextView(context).apply {
            this.text = text
            m3(context, 11f, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(if (highlighted) COLOR_ON_PRIMARY_CONTAINER else COLOR_ON_SURFACE_VARIANT)
            setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            background =
                GradientDrawable().apply {
                    cornerRadius = dp(context, 20).toFloat()
                    setColor(if (highlighted) COLOR_PRIMARY_CONTAINER else 0x0F000000)
                }
        }

    /** 行内的小动作按钮（如「移出」「加入」）。 */
    fun smallAction(context: Context, text: String, emphasized: Boolean, onClick: () -> Unit): TextView =
        TextView(context).apply {
            this.text = text
            m3(context, 12f, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(if (emphasized) COLOR_ON_PRIMARY else COLOR_PRIMARY)
            setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
            background =
                rippleOver {
                    pillShape(context, if (emphasized) COLOR_PRIMARY else COLOR_PRIMARY_CONTAINER)
                }
            isClickable = true
            setOnClickListener { onClick() }
        }


    // ---- Slider ----

    /**
     * 滑块行：label + 数值胶囊 + [SeekBar]。
     *
     * 数值做成**可点的胶囊**：点一下直接输入具体数字，比在滑块上瞄半天准得多。
     *
     * [unit] 是数值胶囊里跟在数字后面的单位（如 `"°"`）。**只影响显示**，滑块与回调拿到的仍是纯数字：
     * 光一个「20」在「呼出晃动」这种行上分不清是度、是 dp 还是百分比。默认空串 = 只显示数字
     * （既有那几条 dp 滑块照旧）。
     *
     * [onLive] 是**拖动过程中**的回调（每帧都会来），只给那些「需要边拖边看」的场景用——
     * 例如「左右边缘预留」下面那张示意图，拖的时候图要跟着动，用户才看得懂这个值在改什么。
     * 真正的落库仍然走 [onCommit]（抬手才触发一次），别把写设置干的事塞进 [onLive]。
     */
    fun seekRow(
        context: Context,
        label: String,
        value: Int,
        min: Int,
        max: Int,
        detail: String? = null,
        unit: String = "",
        onLive: ((Int) -> Unit)? = null,
        onCommit: (Int) -> Unit,
        onOpenInput: (label: String, current: Int, min: Int, max: Int, apply: (Int) -> Unit) -> Unit,
    ): View {
        val wrapper =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, ROW_PADDING_H), dp(context, 12), dp(context, ROW_PADDING_H), dp(context, 12))
            }
        val valueView =
            TextView(context).apply {
                m3(context, 12f, Typeface.BOLD)
                setTextColor(COLOR_ON_PRIMARY_CONTAINER)
                gravity = Gravity.CENTER
                setPadding(dp(context, 12), dp(context, 5), dp(context, 12), dp(context, 5))
                background =
                    rippleOver { pillShape(context, COLOR_PRIMARY_CONTAINER) }
                isClickable = true
                text = "$value$unit"
            }
        val captionRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
        captionRow.addView(rowTitle(context, label), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        captionRow.addView(valueView)
        wrapper.addView(captionRow)
        if (!detail.isNullOrBlank()) wrapper.addView(rowDetail(context, detail))

        val bar =
            SeekBar(context).apply {
                this.max = max - min
                progress = (value - min).coerceIn(0, max - min)
                setPadding(0, dp(context, 8), 0, 0)
                setOnSeekBarChangeListener(
                    object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                            val current = min + progress
                            valueView.text = "$current$unit"
                            // 拖动过程中的即时反馈（示意图跟手）。写设置不在这里做。
                            onLive?.invoke(current)
                        }

                        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                        override fun onStopTrackingTouch(seekBar: SeekBar?) {
                            onCommit(min + (seekBar?.progress ?: 0))
                        }
                    },
                )
            }
        valueView.setOnClickListener {
            onOpenInput(label, min + bar.progress, min, max) { newValue ->
                bar.progress = newValue - min
                valueView.text = "$newValue$unit"
                onCommit(newValue)
            }
        }
        wrapper.addView(bar)
        return wrapper
    }
}

/**
 * 深浅色切换的交叉淡化。
 *
 * 颜色是建 View 时烘进 drawable / Paint 的（见 [Ui.attach]）⇒ 切档必须把整套 View 换掉。
 * 换的那一拍是「旧画面消失、新画面直接顶上」，用户看到的就是一闪。
 *
 * 这里把旧画面先抓成一张位图，换完新 View 后盖在最上层淡出：旧配色慢慢让位给新配色。
 *
 * ★ 位图存在静态字段里跨 Activity 实例传（重建换实例、不换进程）。
 * ★ **必须同一个窗口**：Activity 被销毁重建时窗口先没、新窗口后到，中间那几帧谁也盖不住，
 *   所以 MainActivity 声明 `configChanges="uiMode"`，在 `onConfigurationChanged` 里原地换
 *   视图树，窗口不动。
 */
object ThemeFade {

    /** 正在淡出的那层。连续切档时先撤掉它，免得下一张抓图把它也拍进去。 */
    private var veil: ImageView? = null
    private var veilBitmap: Bitmap? = null

    private const val FADE_MS = 280L

    /**
     * 把当前窗口抓成一张位图（抓不到返回 null）。
     *
     * ★ 这里用 `decorView.draw(canvas)` 而不是 [PixelCopy]：调用点紧接着就会
     * `setContentView` 把旧 View 树整棵丢掉，`draw()` 顺带清掉绘制标志也无所谓 ——
     * 反过来，PixelCopy 是异步的，等它回来旧树已经被换了，抓到的就是新画面。
     */
    fun capture(activity: Activity): Bitmap? {
        dropVeil()
        val decor = activity.window?.decorView ?: return null
        if (decor.width <= 0 || decor.height <= 0) return null
        return runCatching {
            Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888).also {
                decor.draw(Canvas(it))
            }
        }.getOrNull()
    }

    /** 把 [bitmap] 盖在新内容上淡出。`setContentView` 之后调。 */
    fun play(activity: Activity, bitmap: Bitmap) {
        val decor = activity.window?.decorView as? ViewGroup
        if (decor == null) {
            bitmap.recycle()
            return
        }
        val layer =
            ImageView(activity).apply {
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.FIT_XY
                // 不消费触摸：淡出这 280ms 里点下去的东西照旧落到下面的控件上。
                isClickable = false
                isFocusable = false
            }
        veil = layer
        veilBitmap = bitmap
        decor.addView(
            layer,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        // 等一帧再淡：这一帧新内容才完成首次 layout/draw，直接淡会先露一帧底。
        decor.post {
            layer.animate()
                .alpha(0f)
                .setDuration(FADE_MS)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { dropVeil() }
                .start()
        }
    }

    /** 撤掉正在淡出的那层并回收位图。 */
    private fun dropVeil() {
        val layer = veil ?: return
        veil = null
        (layer.parent as? ViewGroup)?.removeView(layer)
        layer.setImageDrawable(null)
        veilBitmap?.recycle()
        veilBitmap = null
    }
}

/**
 * 一**组**列表项：组内共用一个圆角外轮廓，行与行之间**不画分隔线**。
 *
 * 对应 M3 的「grouped list」：整组是一张 medium 形状（12dp）的容器卡，行是里面的 list item。
 *
 * ## 它解决的问题
 *
 * 「每行一张独立圆角小卡」的排版里，相邻两行的圆角会隔着几 dp 的缝相对，接缝处围出一个
 * 两头收窄的凹口。行数一多，整页边缘就是一道道缺口——这就是用户说的「边上都是凹陷」。
 *
 * 这里换个结构：**只有整组有圆角**。首行圆上方两角、末行圆下方两角、中间行全直角。
 * 无论组里几行，看上去都是一整张圆角卡。
 *
 * ## 用法
 *
 * ```kotlin
 * root.addView(Ui.sectionTitle(context, "基础权限"))
 * root.addView(CardGroup(context).row(rowA).row(rowB).row(rowC))
 * ```
 *
 * [row] / [rows] 每次调用都会重排一次子 View。行数是个位数，重建比维护增量更新简单可靠，
 * 也不会出现「删掉中间一行后上下圆角还留在原地」的脏状态。
 */
class CardGroup(context: Context) : LinearLayout(context) {

    private val rows = mutableListOf<View>()

    init {
        orientation = VERTICAL
        // 整组**一张卡**：底色 + 顶缘反光由组自己画。每行各刷一层半透明填充会在组内叠出
        // 深浅不一的接缝（叠两层也变浑），所以行只负责水波纹。**不描边**，理由见 [Ui.cardShape]。
        background = Ui.cardShape(context)
        // ★ 不加 elevation：ambient 阴影在四周投一圈淡黑，就是「卡片外那圈若隐若现的黑带」。
    }

    /** 追加一行。 */
    fun row(view: View): CardGroup {
        rows += view
        restyle()
        return this
    }

    /** 批量追加。 */
    fun rows(views: Collection<View>): CardGroup {
        rows += views
        restyle()
        return this
    }

    /**
     * 整体替换本组的所有行。
     *
     * 和 [rows] 的区别只有一个：**不追加**。单选组「点一下就重画」是常态，如果重画走 [rows]，
     * 每点一次就往列表里再摞一份新行，屏幕上的选项会越点越多——用户报的「选择后这俩选项
     * 会一直复制」就是这么来的。**凡是重画，一律用这个方法。**
     */
    fun setRows(views: Collection<View>): CardGroup {
        rows.clear()
        rows += views
        restyle()
        return this
    }

    /**
     * 重建子 View：逐行排开，并给每行刷上对应的圆角与状态层。
     *
     * **行与行之间没有分隔线。** 中间试过 8% 黑、5% 黑两档，用户两次反馈「横线还是不好看」；
     * 而重构前那一版根本没有组内横线——每行是一张独立小卡，靠的是留白。
     * 分组之后就靠 [Ui.ROW_PADDING_V] 撑出的行高来区分，这也是 M3 list 的默认做法
     * （M3 的列表项本来就不画分隔线）。
     */
    private fun restyle() {
        removeAllViews()
        rows.forEachIndexed { index, row ->
            Ui.applyRowBackground(
                context = context,
                view = row,
                topRounded = index == 0,
                bottomRounded = index == rows.lastIndex,
                clickable = row.isClickable,
            )
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }
}
/**
 * 底栏的一格：一个图标 + 一行文字。
 *
 * 之所以要有类型而不是两个平行列表（`titles` / `icons`），是因为它们**一一对应**——分成两个
 * 列表就会多出「谁跟谁配」这个只能靠下标维持的约定，早晚会错位一格。
 *
 * [iconRes] 给的是矢量图（`res/drawable/ic_tab_*.xml`），画成纯黑单色；选中 / 未选的颜色
 * 由 [TabStrip] 用 `setColorFilter` 上，和文字色同步。
 */
class TabItem(val title: String, val iconRes: Int)

/**
 * 底部导航栏 —— M3 **navigation bar** 的手写版。
 *
 * ## 为什么自己写
 *
 * 本模块刻意不引 AndroidX / ViewPager（见 [Ui] 的类注释），分页只能自己来。好在需求很窄：
 * tab 数固定且个位数、内容区由调用方自己换，所以这里只做「一排可点的格子 + 选中态」，
 * 不含滚动与预加载逻辑——**左右滑动切页在 [TabbedPage] 里用手势做**。
 *
 * ## 观感照 M3 navigation bar
 *
 * | 部位 | 规则 |
 * | --- | --- |
 * | 位置 | **浮在内容之上**（[TabbedPage] 的 FrameLayout 叠层）：卡片从玻璃下面滚过去 |
 * | 材质 | **液态玻璃**：白 72% 半透明底 + 顶缘反光渐变 + 1dp 光感描边 + 投影 |
 * | 布局 | 每格一个**最小宽**（[CELL_MIN_W_DP]），岛宽 = 格数 × 格宽；**不等分屏宽** |
 * | 格内 | **图标在上、文字在下**（[ICON_DP] / [LABEL_SP]），整格垂直居中 |
 * | 高度 | 竖屏整条约 **48dp**（手机）；横屏再乘 [COMPACT_SCALE] 收一档 |
 * | 选中 | **只换色不画底**：图标 + 文字 `primary`（欢太那套液态玻璃的写法） |
 * | 未选 | `onSurfaceVariant` 图文 |
 * | 按压 | 水波纹是药丸范围（比整格小一圈，不铺满，免得像「点出了个灰方块」） |
 *
 * 药丸用 [Ui.COLOR_PRIMARY] 实心是「选中」在 C17 里的重量：浅绿容器色压在白岛上太淡，
 * 读起来像一块贴上去的脏色；实心主色 + `onPrimary` 图标才立得住。
 *
 * ## 药丸为什么只包图标，不包整格
 *
 * 这是 M3 navigation bar 的原始画法（indicator 包住 icon，label 在它下面），也是「按下去
 * 亮出的那块」和「选中时亮着的那块」能对齐的前提。早先的实现反过来——背景铺满整格、文字
 * 在里面居中——于是按一下会亮出**屏宽 1/N 的灰方块**，和选中态那颗小药丸形状对不上，看着
 * 就像点出了个 bug（用户反馈「点击功能 tab 有一个灰色背景」）。
 *
 * 现在内容层与遮罩层就是同一个圆角矩形（见 [tabBackground]），且宿主 [FrameLayout] 的尺寸
 * 就是药丸尺寸，两者天然重合。触摸区不受影响——`isClickable` 仍在整格 [LinearLayout] 上。
 *
 * ## 用法
 *
 * ```kotlin
 * val strip = TabStrip(context, listOf(TabItem("首页", R.drawable.ic_tab_home), …)) { i -> show(i) }
 * strip.select(index)   // 内容切完之后把高亮挪过去
 * ```
 *
 * **本控件不持有内容**：它只发通知、只画自己。内容区由调用方负责（见 [TabbedPage]），
 * 这样「几格内容一次建好、切换只切可见性」的写法才成立（见 MainActivity）。
 */
class TabStrip(
    context: Context,
    tabs: List<TabItem>,
    private val onSelect: (Int) -> Unit,
) : LinearLayout(context) {

    /** 每个 tab 的标签。下标即 tab 序号。 */
    private val labels = mutableListOf<TextView>()

    /** 每个 tab 的图标。颜色跟着 [labels] 一起换。 */
    private val icons = mutableListOf<ImageView>()

    /**
     * 每格裹住图标的那块底（M3 的 indicator）。
     *
     * **背景（选中底 + 水波纹）挂在这一层**：它的大小就是药丸的大小，画出来的形状自然和选中态
     * 一模一样（见类注释）。
     */
    private val pills = mutableListOf<FrameLayout>()

    /**
     * 横向装着各格的那一行。
     *
     * 提成字段是给 [setGap] 用的：上下留白加在**它的外边距**上，而不是 TabStrip 自己的
     * 上内边距——padding 会落在第一个子 View（分隔线）**上面**，那样图标+文字就贴着分隔线、
     * 底下空一大条（用户报的「图标+文字整体没上下居中」）。
     */
    private val row =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
        }

    /**
     * 横屏时整套尺寸的收缩系数，见 [COMPACT_SCALE]。
     *
     * 在构造期读一次就够：配置变化会重建 Activity（`MainActivity` 没有声明 `configChanges`），
     * 这个 View 跟着重建。
     */
    private val compactScale: Float =
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            COMPACT_SCALE
        } else {
            1f
        }

    /**
     * 岛的圆角（px）。
     *
     * ★ 玻璃、阴影、轮廓必须**用同一个数**。老写法里玻璃的 outline 用 `30 × density`
     * （原生 density），描边却用 [Ui.dp]（按屏幕短边缩放）：手机上两者恰好相等，平板短边
     * 一长，玻璃被裁成小圆角、描边画成大圆角，四角一错开就是「左右两边两层」。
     */
    private val islandRadiusPx: Float = Ui.dpF(context, ISLAND_RADIUS_DP * compactScale).toFloat()

    /** 玻璃底子：画在岛的 background 上，尺寸跟着岛走（不会反过来把岛撑大）。 */
    private val glass = GlassDrawable(context, islandRadiusPx)

    /**
     * 浮岛：整条底栏浮在页面上的一块圆角胶囊（ColorOS 17 的浮岛式导航）。
     *
     * 底子由 [glass] 画（模糊的内容 + 半透明白 + 顶缘反光），轮廓交给 [outlineProvider]：
     * 阴影、裁切、玻璃三处半径共用一个值，不会再出现两套圆角。
     *
     * ⚠️ 必须声明在 [compactScale] **之后**：[island] 的阴影走 [dp]，早读会拿到 0。
     */
    private val island =
        LinearLayout(context).apply {
            orientation = VERTICAL
            background = glass
            outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(
                            0,
                            0,
                            view.width,
                            view.height,
                            minOf(islandRadiusPx, view.height / 2f),
                        )
                    }
                }
            clipToOutline = true
            // ★ 只投**下方**的投影：`outlineAmbientShadowColor` 关掉。
            // ambient 那层是四周均匀的一圈淡黑（卡片上那圈「若隐若现的黑带」就是它），
            // 而浮岛在白卡上又必须靠影子才有边界——留 spot、砍 ambient，两者兼顾。
            elevation = dp(ISLAND_SHADOW_DP).toFloat()
            outlineAmbientShadowColor = android.graphics.Color.TRANSPARENT
            outlineSpotShadowColor = 0x2E000000
        }

    /** 当前高亮项；`-1` = 还没选过。 */
    private var selected = -1

    init {
        orientation = VERTICAL
        // 自适应宽度：窄岛居中（2 格像官方日历那样一颗小胶囊），格数多到装不下才退化成通栏等分。
        gravity = Gravity.CENTER_HORIZONTAL
        val usable =
            resources.displayMetrics.widthPixels -
                dp(ISLAND_MARGIN_H_DP) * 2 - dp(ISLAND_PAD_H_DP) * 2
        val cellMin = dp(CELL_MIN_W_DP)
        val fits = tabs.size * cellMin <= usable

        island.setPadding(dp(ISLAND_PAD_H_DP), dp(ISLAND_PAD_V_DP), dp(ISLAND_PAD_H_DP), dp(ISLAND_PAD_V_DP))
        glass.host = island
        addView(
            island,
            LayoutParams(if (fits) LayoutParams.WRAP_CONTENT else LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(ISLAND_MARGIN_H_DP)
                marginEnd = dp(ISLAND_MARGIN_H_DP)
            },
        )

        tabs.forEachIndexed { index, item ->
            val icon =
                ImageView(context).apply {
                    setImageResource(item.iconRes)
                    // 矢量图等比铺满这一小块正方形；不留白则齿轮这种「几乎占满 24dp」的图形会糊边。
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
            val label =
                TextView(context).apply {
                    text = item.title
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(LABEL_SP))
                    maxLines = 1
                    // 关掉字体自带的上下 padding：单行标签用不上它，开着白送几像素高度，
                    // 而这几像素直接进底栏总高（用户连着三轮要的就是「矮下来」）。
                    includeFontPadding = false
                }
            // 药丸只裹图标：它就是 M3 navigation bar 的 indicator，尺寸固定在
            // [PILL_WIDTH_DP] × [PILL_HEIGHT_DP]，所以背景直接铺满这一层即可、不用再算居中的图层。
            val pill =
                FrameLayout(context).apply {
                    addView(
                        icon,
                        FrameLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP), Gravity.CENTER),
                    )
                }
            val cell =
                LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    if (fits) minimumWidth = cellMin
                    setPadding(dp(CELL_PAD_H), dp(CELL_PAD_V), dp(CELL_PAD_H), dp(CELL_PAD_V))
                    addView(pill, LayoutParams(dp(PILL_WIDTH_DP), dp(PILL_HEIGHT_DP)))
                    addView(
                        label,
                        LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                            topMargin = dp(LABEL_GAP_DP)
                        },
                    )
                    // 触摸区是**整格**；水波纹的可视范围是药丸（见类注释）。
                    isClickable = true
                    setOnClickListener {
                        select(index)
                        onSelect(index)
                    }
                }
            // 装得下就按「最小宽 × 格数」定宽（内容更宽时自然被文字撑开），否则等分铺满。
            row.addView(
                cell,
                if (fits) {
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                } else {
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            labels += label
            icons += icon
            pills += pill
        }
        island.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        applyBottomGap()
        select(0)
    }

    /** 把玻璃的数据源（页面里的滚动区）接上；[page] 是带背景光晕的页面根，抓帧时一起画。 */
    fun bindGlassSource(
        view: View,
        page: View? = null,
    ) {
        glass.bind(view, page)
    }

    /** 滚动 / 切页 / 尺寸变化后重抓一次玻璃后面的内容（内部节流，[force] 跳过节流）。 */
    fun refreshGlass(force: Boolean = false) = glass.refresh(force)

    /** 横滑切页期间冻结抓帧：不画那张正在被挪走的旧帧（见 `GlassDrawable.frozen`）。 */
    fun freezeGlass(frozen: Boolean) {
        glass.frozen = frozen
    }

    /**
     * 底栏跟屏幕底边之间留出距离。
     *
     * 两部分相加：
     *
     * - **固定呼吸量**（[BOTTOM_GAP_DP]，经 [Ui.dp] 按屏幕短边等比缩放）——大屏小屏观感一致，
     *   这也是「别贴着屏底」的主要来源；
     * - **系统底栏的实际高度**——必须问系统。手势条 / 两键 / 三键三种导航方式的数值完全不同，
     *   各家 ROM 还会加自己的余量，写死任何一个数都会在别的机型上被压住
     *   （本工程 `targetSdk 37`，Android 15+ 强制 edge-to-edge，窗口本来就画到系统栏底下）。
     *
     * 如果外层已经把这段 inset 消费掉了（拿到 0），那就只剩固定呼吸量，不会重复留白。
     */
    private fun applyBottomGap() {
        // **必须问窗口、而不是问自己收到的 inset**：`decorFitsSystemWindows` 打开时
        // DecorView 会把 systemBars 的 inset 变成 padding 消费掉（本机实测：状态栏那一段
        // 被换成了 content 的上内边距，于是这一层收到的是 `CONSUMED`，监听器压根不会被调用）。
        // [rootWindowInsets] 取的是窗口**分发前**的那一份，才拿得到真值。
        val fromWindow = windowBottomInset()
        setGap(fromWindow)

        setOnApplyWindowInsetsListener { view, insets ->
            val fromInsets =
                maxOf(
                    insets.getInsets(WindowInsets.Type.systemBars()).bottom,
                    insets.getInsets(WindowInsets.Type.tappableElement()).bottom,
                )
            setGap(maxOf(fromWindow, fromInsets))
            insets
        }
        requestApplyInsets()
    }

    /**
     * 窗口底部的**系统栏**高度（px）。
     *
     * 只信 `systemBars` / `tappableElement`：这两个才是「真的被系统占掉、画不到」的那一段。
     *
     * ## ★★ 别把 `mandatorySystemGestures` 算进来（2026-10-09 真机实测）
     *
     * 早先这里取了三者最大值，理由是「手势模式下 `systemBars` 可能给 0，只信一个会漏」。
     * 但在 Flyme 上量到的实际值是这样的（`dumpsys window displays`）：
     *
     * ```
     * type=navigationBars        frame=[0,0][0,0]          → 0px
     * type=tappableElement       frame=[0,0][0,0]          → 0px
     * type=mandatorySystemGestures frame=[0,2566][1200,2670] → 104px   ← 只有这个是 104
     * ```
     *
     * `mandatorySystemGestures` 是**手势区**，不是系统栏：它那块地方我们照样能画、也照样能点，
     * 只是从屏幕最底边上滑会被系统抢走。把它当成「系统栏高度」来留白，就会**凭空多留 104px**——
     * 用户报的「底栏太高、不居中、比 ColorOS 高一大截」就是它（ColorOS 上三者全 0，所以没露出来）。
     */
    private fun windowBottomInset(): Int {
        val insets = rootWindowInsets ?: return 0
        return maxOf(
            insets.getInsets(WindowInsets.Type.systemBars()).bottom,
            insets.getInsets(WindowInsets.Type.tappableElement()).bottom,
        )
    }

    /**
     * 按系统底栏高度决定留白，并把图标+文字这一整块在**整段底栏里视觉居中**。
     *
     * 要居中的是「上方那条分隔线 → **屏幕底**」这一段，所以留白必须加在**分隔线与行之间**、
     * 以及**行与屏底之间**：做成 TabStrip 自身的上内边距是不行的——padding 落在第一个子 View
     * （分隔线）上面，分隔线被推下来、行却紧贴着它，底下空出长长一条（用户反馈「图标+文字
     * 整体没上下居中」）。这里改给 [row] 加**上下外边距**。
     *
     * ## ★★ 为什么要算到「屏幕底」而不是「系统横条上沿」（2026-10-09 HyperOS 真机取证）
     *
     * 本应用的底栏背景色与页面背景色**完全相同**（都是 M3 的 surface，实测 `#F5F6F8`），
     * 连手势小横条那一段也是同一个色。于是屏幕上唯一能看出「这里是底栏」的，只有顶上那条
     * 1dp 分隔线 —— 用户眼里的「底栏」= **分隔线到屏幕底这一整段**。
     *
     * 那么图标+文字就必须在**这一整段**里居中。早先的写法是「上下各 slack/2，再把
     * systemBottom 整个垫在下面」，等于只让内容在「分隔线 → 横条上沿」里居中，于是
     * 整段看下来内容**偏上**。
     *
     * 小米 15 / HyperOS 4.0 实测（1200×2670 @480dpi，`dumpsys window displays`）：
     *
     * | 来源 | 底部高度 |
     * | --- | --- |
     * | `navigationBars` | **60px**（就是那条手势小横条） |
     * | `mandatorySystemGestures` | 60px |
     * | `tappableElement` | 0 |
     *
     * ⇒ `systemBottom = 60px`。按老写法，内容中心比整段中心**偏上 55px**（像素量出来的：
     * 内容中心 y=2468，整段中心 y=2523），观感就是「底栏很高、内容挤在上半截、下面空一大条」。
     *
     * ## ★★ 系统栏那段**可能已经被外层让掉了**，别再让第二次（2026-10-09 真机定位）
     *
     * 小米 15 / HyperOS 4.0 实测（`TAB_SIZE` 日志）：
     *
     * ```
     * strip=220  top=2390  bottomOnScreen=2610  screenH=2670  decorPadB=0
     * ```
     *
     * `DecorView` 的 padding 是 **0**，可本 View 的底边已经在 **y=2610**（屏幕是 2670）——
     * 也就是说系统栏那 60px **已经被 content 层让掉了**。老写法在这里又
     * `setPadding(0, 0, 0, 60)` 让了**第二次** ⇒ 内容被凭空顶高 60px，这正是用户连着
     * 两轮说的「**底栏太高**」；而 slack 被劈成两半、每边只剩 4dp，又成了「**离上面分割线
     * 太紧**」。一个 bug 两个症状。
     *
     * 所以让位改成**按实际空隙算**（见 [ownBottomPadding]）：外层让过了就一点都不用让。
     *
     * ## 留白怎么分
     *
     * 上下各 `slack/2`（本 View 底边已经在外层让位后的正确位置上，不用再区分系统栏）。
     * ColorOS 上 `systemBottom = 0`，走 [SLACK_FALLBACK_DP]。
     */
    private fun setGap(systemBottom: Int) {
        val top = dp(ISLAND_TOP_DP)
        val bottom = dp(ISLAND_BOTTOM_DP)
        val ownPad = ownBottomPadding(systemBottom)
        // 刻意绕开 DebugLog 的开关直接写 logcat：**窗口 inset 是排版前提**，以后凡是
        // 「底栏位置不对 / 被手势条压住」，第一件事都是看这一行。它只在 attach 与 inset
        // 变化时打，不会刷屏（旋转、切导航方式、弹键盘才各来一次）。
        android.util.Log.i(TAG, "TAB_INSET system=$systemBottom islandGap=$top/$bottom ownPad=$ownPad")
        (island.layoutParams as? LayoutParams)?.let {
            // 值没变就别 requestLayout：本方法会在 onLayout 里被再调一次，无条件重排会打架。
            if (it.topMargin != top || it.bottomMargin != bottom) {
                it.topMargin = top
                it.bottomMargin = bottom
                island.requestLayout()
            }
        }
        // setPadding 传相同值时自身就不会触发重排，可以放心重复调。
        setPadding(0, 0, 0, ownPad)
    }

    /**
     * 本 View 自己还需要在底部让出多少像素。
     *
     * 判据是「**本 View 底边到屏幕底还剩多远**」：只要这个距离已经不小于 `systemBottom`，
     * 就说明外层已经把系统栏那段让出来了（本 View 根本压不到系统栏），自己一点都不用让。
     *
     * 这个距离只由**外层布局**决定，不受本 View 的 padding 影响，所以来回调用不会震荡
     * （这一点很关键：如果拿「本 View 的高度」去推，就会和 padding 互相影响、来回重排）。
     */
    private fun ownBottomPadding(systemBottom: Int): Int {
        if (systemBottom <= 0) return 0
        if (!isLaidOut) return systemBottom // 还没量过，先按老办法保守让一次；布局完成后 onLayout 会纠正
        val location = IntArray(2)
        getLocationOnScreen(location)
        val gapBelow = resources.displayMetrics.heightPixels - (location[1] + height)
        return (systemBottom - gapBelow.coerceAtLeast(0)).coerceAtLeast(0)
    }

    /**
     * 首次挂上窗口后再量一次。
     *
     * `attach` 当下 [rootWindowInsets] 可能还没分发到位（返回 null），`post` 一发就稳了——
     * 那时 `init` 里那次用兜底值画的 padding 会被这里替换成按真实 inset 算的结果。
     */
    /**
     * 布局完成后再算一次留白。
     *
     * 「本 View 底边离屏幕底多远」要等布局完才量得到（见 [ownBottomPadding]），而它决定
     * 要不要自己让系统栏 —— 所以这里必须补一次。[setGap] 对相同的值不会重排，不会循环。
     */
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        setGap(windowBottomInset())
        // 尺寸 / 位置变了，玻璃背后那块内容也跟着变（首次布局、旋转、切导航方式）。
        glass.refresh()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { applyBottomGap() }
        // 玻璃抓帧的每帧巡航：只在挂到窗口上来回开，避免页面不可见时还在空转。
        glass.start()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        glass.stop()
    }

    /** 把高亮挪到第 [index] 个 tab。重复调用同一个下标是空操作。 */
    fun select(index: Int) {
        if (index == selected || index !in labels.indices) return
        selected = index
        labels.forEachIndexed { i, label ->
            val active = i == index
            val ink = if (active) Ui.COLOR_PRIMARY else Ui.COLOR_ON_SURFACE_VARIANT
            label.setTextColor(ink)
            // 玻璃岛上不再画药丸（欢太那套液态玻璃就是「不画底、只换色」）：一颗实心绿药丸
            // 会把半透明的玻璃盖死，看着像贴上去的贴纸。
            icons[i].setColorFilter(ink)
            // 每次重建而不是改现成的 drawable：drawable 可能被系统共享 / 缓存，直接 mutate
            // 改色在个别 ROM 上会串到别的 View 上。
            pills[i].background = tabBackground()
            bounce(pills[i], active)
        }
    }

    /** 药丸的柔性反馈：选中时从略小弹到原大（C17 那种 duang 一下），取消时直接归位。 */
    private fun bounce(pill: View, active: Boolean) {
        pill.animate().cancel()
        if (!active) {
            pill.scaleX = 1f
            pill.scaleY = 1f
            return
        }
        pill.scaleX = BOUNCE_FROM
        pill.scaleY = BOUNCE_FROM
        pill.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(BOUNCE_MS)
            .setInterpolator(OvershootInterpolator(BOUNCE_OVERSHOOT))
            .start()
    }

    /** 改一格的文字（例如「未添加 93」里的数字）。高亮与图标不受影响。 */
    fun setTitle(index: Int, title: String) {
        // 文案没变就别碰：setText 会 requestLayout，切栏时整条岛重排一次，看着像抖了一下。
        labels.getOrNull(index)?.let { if (it.text?.toString() != title) it.text = title }
    }

    /** 一格的背景：内容层永远透明（选中也不画底），遮罩层是同一形状的水波纹药丸。 */
    private fun tabBackground(): Drawable =
        RippleDrawable(
            ColorStateList.valueOf(Ui.COLOR_ACCENT_SOFT),
            pillShape(Color.TRANSPARENT),
            pillShape(Color.BLACK),
        )

    /**
     * 药丸形状。
     *
     * 内容层与遮罩层共用它，两处**必须完全同一形状**——差一点就会出现「灰块比绿药丸大一圈」
     * 的观感。圆角取高度的一半，两端正好是半圆。
     */
    private fun pillShape(color: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(PILL_HEIGHT_DP / 2).toFloat()
            setColor(color)
        }

    /**
     * 底栏自己的一把尺子：先按屏幕缩放（[Ui.dpF]），横屏再**整体收一档**。
     *
     * 横屏的手机屏高只有 363dp，底栏按竖屏那一套排下来要占掉近四分之一屏——用户反馈的
     * 「底栏太大」在横屏里最刺眼。所以横屏整套尺寸（图标、药丸、内边距、留白、字号）乘
     * [COMPACT_SCALE]，**版面结构不变**、只是等比收小。
     */
    private fun dp(value: Int): Int = Ui.dpF(context, value * compactScale).toInt()

    /** 同 [dp]，给字号用（sp 与 dp 在 [Ui] 里同一口径）。 */
    private fun sp(value: Float): Float = Ui.sp(context, value * compactScale)

    private companion object {
        /**
         * 横屏时整套底栏尺寸再乘的系数。
         *
         * 0.82 是「明显小一圈但还点得着」的位置：再小图标和文字就开始糊，
         * 再大横屏底栏又会顶回两成屏高。
         */
        const val COMPACT_SCALE = 0.82f

        /**
         * 浮岛：左右留边、上下离内容与屏幕底的距离（dp）。
         *
         * 浮着就不能再靠「让位后视觉居中」那套（旧的 SLACK_* 已删）——岛的边界自己就是
         * 视觉边界，只要四边留白看着均等即可。底部那 12dp 就是它不贴屏底的全部来源，
         * 系统栏那一段照旧由 [ownBottomPadding] 补（ColorOS inset 全 0 时就是 12dp）。
         */
        const val ISLAND_MARGIN_H_DP = 24
        const val ISLAND_TOP_DP = 10
        const val ISLAND_BOTTOM_DP = 30

        /** 浮岛曲率（dp）= 岛高的一半，两端正好半圆。 */
        const val ISLAND_RADIUS_DP = 30

        /** 浮岛内左右留白（dp）：药丸别贴着胶囊两端。 */
        const val ISLAND_PAD_H_DP = 6

        /** 浮岛内上下留白（dp）：别让图标/文字贴着岛的上下边。 */
        const val ISLAND_PAD_V_DP = 4

        /** 浮岛投影（dp）。没有它就只是「一块圆角白布」，浮不起来。 */
        const val ISLAND_SHADOW_DP = 8

        /** 每格最小宽（dp）：岛宽 = 格数 × 它 + 留白。2 格窄胶囊、5 格才会铺满。 */
        const val CELL_MIN_W_DP = 92

        /** 选中药丸的弹一下：起始缩放、时长、回弹幅度。 */
        const val BOUNCE_FROM = 0.84f
        const val BOUNCE_MS = 320L
        const val BOUNCE_OVERSHOOT = 1.4f

        /** 图标边长；药丸比它大一圈，正好是 M3 indicator 的观感。 */
        const val ICON_DP = 22

        /** 选中药丸（也就是 M3 的 indicator）的尺寸。 */
        const val PILL_WIDTH_DP = 52
        const val PILL_HEIGHT_DP = 28

        /** 图标与文字之间那一线空隙。 */
        const val LABEL_GAP_DP = 2

        /** 标签字号（设计 sp）。 */
        const val LABEL_SP = 11f

        /** 格子的内边距：横向撑开触摸区，纵向只留一点点——底栏的高度主要不该喂给这里。 */
        const val CELL_PAD_H = 6

        /** 纵向内边距。和其它几项一起把岛撑到约 60dp（官方日历那一档）。 */
        const val CELL_PAD_V = 4

        /** logcat 标签，与 [DebugLog] 用同一个，便于一条 `-s` 全捞出来。 */
        const val TAG = "FlymeFreeformNoRoot"
    }
}

/**
 * 全局共用的一张抖动噪点：128×128、以 128 灰为中心的 ±12 随机灰度。
 *
 * 配合 `BlendMode.OVERLAY` 使用时平均色不变，只在相邻像素间抖两级——这是硬件加速下
 * 唯一能把渐变台阶打散的可靠办法（`Paint.DITHER_FLAG` 在 GPU 路径被忽略）。
 */
private val NOISE_TILE: Bitmap by lazy {
    val n = 128
    val px = IntArray(n * n)
    val rnd = java.util.Random(0x5EED)
    for (i in px.indices) {
        val v = 116 + rnd.nextInt(25)
        px[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
}

/**
 * 页面底色 + 两团极淡的主色光晕。
 *
 * 纯色底 = 一股死色块，这是「不通透」的总根源。ColorOS 17 的页面是有光的：左上角一片淡彩、
 * 右下角一片更淡的回收光，半透明卡片压上去才透得出「底下有东西」。
 *
 * 光固定在**视口**（不随内容滚动），像一扇窗而不是一张纸。
 */
private class AuroraDrawable(
    private val base: Int,
    private val tint: Int,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private var shaders: Array<Shader>? = null
    private var builtW = -1
    private var builtH = -1
    private val area = RectF()

    /**
     * 抖动噪点：把 8bit 渐变的台阶打散。
     *
     * 深色下同一个 8bit 步进对应的**相对亮度变化是浅色的十倍**（sRGB 在暗部斜率陡），
     * 大半径光晕因此显出一圈圈同心环。硬件加速下 `DITHER_FLAG` 不生效（Skia GPU 路径
     * 忽略它），只能真铺一层噪声：128±12 的灰 + OVERLAY ⇒ 平均色不变，只在相邻像素
     * 间抖动两级，正好盖住一级台阶。
     */
    private val noisePaint =
        Paint().apply {
            shader = BitmapShader(NOISE_TILE, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            blendMode = BlendMode.OVERLAY
        }

    override fun draw(canvas: Canvas) {
        canvas.drawColor(base)
        val b = bounds
        if (b.isEmpty) return
        area.set(b)
        if (Color.alpha(tint) != 0) {
            val built = shaders(b.width(), b.height())
            if (built != null) {
                for (shader in built) {
                    paint.shader = shader
                    canvas.drawRect(area, paint)
                }
                canvas.drawRect(area, noisePaint)
            }
        }
    }

    /** 光晕的半径跟视口短边挂钩（见 [Ui.AURORA_*]），尺寸不变就复用旧 shader。 */
    private fun shaders(w: Int, h: Int): Array<Shader>? {
        if (w <= 0 || h <= 0) return null
        val cached = shaders
        if (cached != null && builtW == w && builtH == h) return cached
        builtW = w
        builtH = h
        val longest = maxOf(w, h).toFloat()
        val built =
            arrayOf<Shader>(
                // 主光：左上角，越过屏幕边一点，铺满上半屏。
                RadialGradient(
                    w * 0.10f,
                    -h * 0.10f,
                    longest * 0.70f,
                    tint,
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                ),
                // 回收光：右下角，更小更淡，压住下半屏的单调。
                RadialGradient(
                    w * 1.02f,
                    h * 1.04f,
                    longest * 0.46f,
                    scaledAlpha(tint, 0.62f),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                ),
            )
        shaders = built
        return built
    }

    private fun scaledAlpha(color: Int, factor: Float): Int {
        val a = (Color.alpha(color) * factor).toInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/**
 * 圆角卡片材质：**半透明填充 + 顶缘反光**。
 *
 * 为什么自绘：`GradientDrawable` 一张只能一个填充色，做不出「上半截亮一点」这层反光——
 * 而那层反光正是「玻璃」和「白纸」的分界。填充本身是半透明的（[Palette.cardFill]），
 * 底下的 [AuroraDrawable] 光晕才会透出来。
 *
 * ★ 填充用 `drawRoundRect` 直接画，**不 `clipPath`**：硬件加速下 clipPath 走 stencil，不带
 * 抗锯齿，与抗锯齿的填充/反光边缘差半像素，圆角处会留一圈锯齿暗边。反光只要「上圆角、
 * 下直角」，贴着画就不会溢出。
 */
private class RoundSurfaceDrawable(
    private val radius: Float,
    private val fill: Int,
    private val gloss: Int,
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outer = RectF()
    private val glossRect = RectF()
    private val glossPath = Path()
    private var glossKey = -1
    private val glossRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        outer.set(b)
        canvas.drawRoundRect(outer, radius, radius, fillPaint)
        if (Color.alpha(gloss) > 0) {
            if (glossKey != b.height()) {
                glossKey = b.height()
                glossPaint.shader =
                    LinearGradient(
                        0f,
                        b.top.toFloat(),
                        0f,
                        b.top + b.height() * GLOSS_RATIO,
                        gloss,
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
            }
            glossRadii[4] = 0f
            glossRect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.top + b.height() * GLOSS_RATIO)
            glossPath.reset()
            glossPath.addRoundRect(glossRect, glossRadii, Path.Direction.CW)
            canvas.drawPath(glossPath, glossPaint)
        }
    }

    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        /** 反光只铺顶上这一段比例：铺满整张卡就成了整片发白。 */
        const val GLOSS_RATIO = 0.55f
    }
}

/**
 * 玻璃底子：把内容区**背后那一块**抓下来、糊掉，再叠半透明白与顶缘反光。
 *
 * 为什么是 Drawable 而不是子 View：子 View 想要 `MATCH_PARENT` 就会参与父容器的测量，
 * 在 `WRAP_CONTENT` 的岛里会反过来把岛撑成整屏高（踩过，底栏直接跑到页面顶上）。
 * Drawable 的尺寸永远等于宿主边界，零测量风险。
 *
 * 「模糊」用**降采样放大**：把背后那块按 [GLASS_SCALE] 缩小抓一遍，再用双线性插值放大回来，
 * 相当于一次很大的 box blur——字全糊成色块，正是玻璃该有的样子，且不需要任何 API/依赖。
 *
 * ⚠️ 抓帧是**软件绘制**，很贵：只许在滚动 / 切页 / 布局之后按节流调用（见 [refresh]）。
 */
private class GlassDrawable(context: Context, private val radiusPx: Float) : Drawable() {
    /** 玻璃要画在哪：拿它的窗口坐标去对齐抓帧的偏移（Drawable 自己没有坐标）。 */
    var host: View? = null

    private var source: View? = null

    /**
     * 真正拿去画的视图（页面根），通常比 [source] 多一层背景光晕。
     *
     * 滚动区自己的背景是透明的，只画它就得先垫一块纯色 —— 页面那层淡彩光晕全丢，
     * 玻璃在白卡上糊出来就是一块死白的板。改成画页面根：背景 + 内容一起进去。
     */
    private var backdrop: View? = null
    private var bitmap: Bitmap? = null
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val fillPaint = Paint().apply { color = Ui.COLOR_GLASS_FILL }

    /**
     * 底色完全不透明 ⇒ **实心浮岛**：抓帧、反光、冻结遮罩全都没有意义。
     *
     * 用户 2026-12-12：「不要保留底部的颜色，做成实心的」——抓帧模拟的模糊永远有节流空档，
     * 静止时也可能留着上一帧的内容残影，不如干脆做实心。
     */
    private val opaque = Color.alpha(Ui.COLOR_GLASS_FILL) == 255

    /** 边缘那道 1px 细线（见 [Palette.glassEdge]）：玻璃和白卡同色时全靠它给出边界。 */
    private val edgePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = Ui.COLOR_GLASS_EDGE
        }
    private val edgeRect = RectF()

    /**
     * 冻结期间用的底色：**更实**（88% vs 平时 72%）。
     *
     * 抓帧是拖动开始那一刻的内容，而轨道正在把整页挪走，两层内容错位叠在一起就是「文字两层」。
     * 冻结期间不画抓帧，只用一块更实的磨砂把底下盖掉。
     */
    private val frozenFill =
        Paint().apply { color = (0xE0 shl 24) or (Ui.COLOR_GLASS_FILL and 0x00FFFFFF) }

    /** 横滑切页期间冻结抓帧（见 [frozenFill]）；切换时要主动重绘一次，否则岛还挂着旧帧。 */
    var frozen = false
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    private var glossPaint: Paint? = null
    private var glossHeight = -1
    private var lastCaptureAt = 0L
    private val clipPath = Path()

    /** 节流时被延后的那一次补抓（见 [refresh]）。 */
    private val deferred = Runnable { refresh(force = true) }

    /** 上一帧看到的内容滚动量与内容高度：任一变了就重抓，静止时每帧只是读两个 int。 */
    private var lastScrollY = Int.MIN_VALUE
    private var lastContentHeight = -1
    private var ticking = false

    /**
     * 每帧盯一次滚动量。
     *
     * ★ 原来靠 `setOnScrollChangeListener` 触发，但那个回调**不保证来**（滚动由父类内部
     * `scrollTo` 完成、fling 走 `computeScroll` 时尤其不可靠），于是玻璃一直定格在第一次
     * 抓到的画面上——用户的原话是「文字固定死成第一次见到的」。改成一帧一查 `scrollY`，
     * 便宜（一次字段读）、可靠（不依赖任何回调）。
     */
    private val ticker: Choreographer.FrameCallback =
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val sv = source
                if (sv == null) {
                    ticking = false
                    return
                }
                val y = if (sv is ScrollView) sv.scrollY else 0
                // ★ 只盯滚动量是不够的：游戏应用页切栏只换可见性、搜索只换行，滚动量一直是 0，
                // 玻璃就会停在第一次抓的那一帧（用户：「悬浮栏的背景还是旧的」）。内容高度变了
                // 说明列表换了，同样要重抓。
                val h = (sv as? ViewGroup)?.getChildAt(0)?.height ?: 0
                if (y != lastScrollY || h != lastContentHeight) {
                    // 冻结期间不记账，解冻后还能再触发一次。
                    if (!frozen) {
                        lastScrollY = y
                        lastContentHeight = h
                        refresh()
                    }
                }
                if (ticking) Choreographer.getInstance().postFrameCallback(this)
            }
        }

    /** 跟着宿主 attach / detach 开关：页面不在窗口上时不能无限 postFrameCallback。 */
    fun start() {
        if (ticking || opaque) return
        ticking = true
        lastScrollY = Int.MIN_VALUE
        lastContentHeight = -1
        Choreographer.getInstance().postFrameCallback(ticker)
    }

    fun stop() {
        ticking = false
        Choreographer.getInstance().removeFrameCallback(ticker)
        host?.removeCallbacks(deferred)
    }

    fun bind(
        view: View?,
        page: View? = null,
    ) {
        source = view
        backdrop = page
        lastScrollY = Int.MIN_VALUE
        lastContentHeight = -1
        refresh(force = true)
    }

    /** 重抓一次；距上次不足 [GLASS_INTERVAL_MS] 的调用**延后**补一次（滚动时每帧都会来）。 */
    fun refresh(force: Boolean = false) {
        if (opaque) return
        if (frozen && !force) return
        val sv = source ?: return
        val anchor = host ?: return
        // 用宿主的实际尺寸，不用 bounds：bounds 要等 draw 才刷新，onLayout 那拍还是旧值。
        val aw = anchor.width
        val ah = anchor.height
        if (aw <= 0 || ah <= 0 || sv.width == 0) return
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastCaptureAt < GLASS_INTERVAL_MS) {
            // ★ 节流只许「延后」，不许「丢弃」：滚动停下那一拍若正好落在窗口内，被丢掉就再也
            // 没有下一次 —— 玻璃永远定格在滚动中途，底栏里留着一截早就滚走的文字
            // （用户：「滑动时这一段还在底栏背景里」）。
            anchor.removeCallbacks(deferred)
            anchor.postDelayed(deferred, GLASS_INTERVAL_MS)
            return
        }
        lastCaptureAt = now
        anchor.removeCallbacks(deferred)

        val w = (aw * GLASS_SCALE).toInt().coerceAtLeast(1)
        val h = (ah * GLASS_SCALE).toInt().coerceAtLeast(1)
        var target = bitmap
        if (target == null || target.width != w || target.height != h) {
            target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bitmap = target
        }

        val canvas = Canvas(target)
        // 先铺不透明的页面底色：留透明的话，放大后边缘会把下面**清晰**的内容漏出来。
        canvas.drawColor(Ui.COLOR_SURFACE)
        val me = IntArray(2).also { anchor.getLocationInWindow(it) }
        // ★ 页面那层淡彩光晕：只画它的 background **Drawable**。
        // 绝不能 `backdrop.draw(canvas)` 画整棵 View 树 —— 那会顺带把轨道页的绘制标志吃掉，
        // 之后 translationX 变化不再重绘（用户报的「两个页面滑不动、背景也没了」）。
        backdrop?.let { page ->
            val bg = page.background
            if (bg != null) {
                val pos = IntArray(2).also { page.getLocationInWindow(it) }
                val save = canvas.save()
                canvas.translate((pos[0] - me[0]) * GLASS_SCALE, (pos[1] - me[1]) * GLASS_SCALE)
                canvas.scale(GLASS_SCALE, GLASS_SCALE)
                bg.setBounds(0, 0, page.width, page.height)
                bg.draw(canvas)
                canvas.restoreToCount(save)
            }
        }
        val from = IntArray(2).also { sv.getLocationInWindow(it) }
        val save2 = canvas.save()
        canvas.translate((from[0] - me[0]) * GLASS_SCALE, (from[1] - me[1]) * GLASS_SCALE)
        canvas.scale(GLASS_SCALE, GLASS_SCALE)
        sv.draw(canvas)
        canvas.restoreToCount(save2)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val area = bounds
        val bmp = bitmap
        val rect = RectF(area)
        // 自己裁圆角，不指望宿主的 clipToOutline：填充是**矩形**，一旦裁切用的半径和描边
        // 半径不一致，四角就会漏出直角，看着像「外面一圈圆角、里面一个方框」两层。
        clipPath.reset()
        clipPath.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clipPath)
        if (opaque) {
            // 实心：一块纯色 + 细线，没有任何抓帧/反光要叠。
            canvas.drawRect(rect, fillPaint)
            val inset = edgePaint.strokeWidth / 2f
            edgeRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
            canvas.drawRoundRect(edgeRect, radiusPx - inset, radiusPx - inset, edgePaint)
            canvas.restoreToCount(save)
            return
        }
        // 冻结期间不画抓帧：那张画面是拖动开始那一刻的，底下内容正在被挪走，会错位成两层字。
        if (bmp != null && !frozen) {
            canvas.drawBitmap(bmp, null, rect, bitmapPaint)
        }
        canvas.drawRect(rect, if (frozen) frozenFill else fillPaint)
        val gloss =
            glossPaint?.takeIf { glossHeight == area.height() } ?: Paint().apply {
                shader =
                    LinearGradient(
                        0f,
                        area.top.toFloat(),
                        0f,
                        area.bottom.toFloat(),
                        Ui.COLOR_GLASS_HIGHLIGHT,
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
            }.also {
                glossPaint = it
                glossHeight = area.height()
            }
        canvas.drawRect(rect, gloss)
        // 细线画在**内侧半像素**：压在边界上才不会一半被裁掉（clipPath 已经裁过圆角）。
        val inset = edgePaint.strokeWidth / 2f
        edgeRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        canvas.drawRoundRect(edgeRect, radiusPx - inset, radiusPx - inset, edgePaint)
        canvas.restoreToCount(save)
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radiusPx)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        /** 抓帧分辨率系数：约 1/6。够糊，也够便宜。 */
        const val GLASS_SCALE = 0.30f

        /** 两次抓帧的最小间隔（ms）：约 30fps，滚动时不会因为软件绘制掉帧。 */
        const val GLASS_INTERVAL_MS = 48L
    }
}

/**
 * 「标题 + 可滚动内容 + 底部导航栏」的页面骨架。
 *
 * ## 版面
 *
 * ```
 * 标题                        ← 固定，不滚
 * ┌─────────────────────┐
 * │ 内容（滚这里）        │
 * └─────────────────────┘
 * [ 首页 │ 功能 │ 设置 ]       ← 固定贴底
 * ```
 *
 * 标题与底栏都在 [ScrollView] **之外**：底栏跟着内容滚走的话，滑到半屏就不知道自己在哪一格、
 * 也切不回去——那正是分 tab 想避免的事。
 *
 * ## 内容区怎么用
 *
 * 每格一个滚动区（[content] 按格取），往里 `addView` 就行。三格**一次性都建好**、常驻在轨道上：
 * 各块的 View 引用一直有效，「刷新状态」不用管当前停在哪一格；代价是内容常驻内存（这几屏的
 * 量可以忽略），换来的是滑到一半能看见邻页、以及各格各自保留滚动位置。
 *
 * ## 左右滑动切页
 *
 * 内容区上挂了一个**只认横向**的手势（见 [SwipeAwareScrollView]）。认出横滑后整条轨道跟着
 * 手指走（每格宽度 = 视口宽），松手时**过半个屏或甩得够快**才换页，否则弹回；两端带橡皮筋。
 *
 * 判定同时看位移和速度：只认位移会让人觉得「慢慢拖也切不了」，只认速度又会一点就飞。
 */
class TabbedPage(
    context: Context,
    title: String,
    tabs: List<TabItem>,
    /**
     * 多格**共用同一页内容**：格子只当筛选切换（「游戏应用」的未添加 / 已添加就是这种）。
     * 这时不建轨道、横滑也不切页，只把点击交给 [onSelect]。
     */
    private val sharedPage: Boolean = false,
    private val onSelect: (Int) -> Unit,
) : LinearLayout(context) {

    /**
     * 每格一个滚动区，横向排成一条**轨道**；拖动时整条跟着手指走，松手按位移吸附。
     *
     * 早先是「一个滚动区 + 换内容」，横滑走满 56dp 就直接切页 → 「滑动不跟手，直接就滑过去，
     * 应该有那种滑了半屏」（用户 2026-12-12）。现在改成标准分页语义：拖到哪页看哪页，
     * 过 1/2 屏（或快速一甩）才换页，否则弹回原位。
     *
     * 顺带修掉一个老毛病：三格原先共用一个滚动区，切页后滚动位置会沿用上一页。
     */
    private val slides = ArrayList<SwipeAwareScrollView>()

    /** 每格滚动区里那个装内容的竖容器（对外用 [content] 取）。 */
    private val pages = ArrayList<LinearLayout>()

    /** 轨道容器：三格都摆进来，靠 translationX 排开，视口外的部分被裁掉。 */
    private val pager = FrameLayout(context)

    private val tabStrip: TabStrip
    private val tabCount = tabs.size
    private var currentIndex = 0

    /** 轨道当前偏移（px）：`currentIndex × 宽` 是停在第 [currentIndex] 格时的值。 */
    private var trackOffset = 0f

    /** 松手后的吸附动画；拖动开始时必须打断它，否则两根手指抢同一个偏移。 */
    private var snap: ValueAnimator? = null

    /** 当前被设成 VISIBLE 的那段格（`lo..hi`）：只在它变化时才改 visibility。 */
    private var visibleWindow: Pair<Int, Int>? = null

    /** 上一拍布局时的轨道宽度：只有它真变了才重排偏移（见 [onLayout]）。 */
    private var trackWidth = 0

    /** 这一笔横向手势正在进行（锁定后到提交前）。期间可见性只扩容、玻璃冻结。 */
    private var tracking = false

    /** 这一笔拖动已经抓过基准偏移（见 [dragTrack]）。 */
    private var dragging = false

    /** 这一笔拖动的基准偏移（px）：第一次 [dragTrack] 时的 [trackOffset]。 */
    private var dragBase = 0f

    /** 落在这里面的手势不参与切页（例如搜索框里横拖是在选字）。 */
    var swipeIgnore: View? = null

    init {
        orientation = VERTICAL
        background = Ui.pageBackdrop(context)

        val head =
            LinearLayout(context).apply {
                this.orientation = VERTICAL
                // 与 [Ui.pageRoot] 同一套上 / 左 / 右边距；底部留白挪给了内容区。
                setPadding(Ui.dp(context, 16), Ui.dp(context, 6), Ui.dp(context, 16), 0)
            }
        if (title.isNotEmpty()) head.addView(Ui.title(context, title))
        addView(head)

        // 三格各建一个滚动区，摆进轨道。整条轨道由 [applyTrack] 按 [trackOffset] 平移。
        // [sharedPage] 时只建一个：内容由调用方自己按筛选换（两栏共用搜索栏，复制一份会分叉）。
        pager.clipChildren = true
        repeat(if (sharedPage) 1 else tabCount) { index ->
            val page =
                LinearLayout(context).apply {
                    this.orientation = VERTICAL
                    // 底部给浮岛让位：底栏**盖在内容上**，不留这段的话最后一格卡片永远被压住。
                    setPadding(
                        Ui.dp(context, 16),
                        0,
                        Ui.dp(context, 16),
                        Ui.dp(context, BOTTOM_CLEARANCE_DP),
                    )
                }
            val slide =
                SwipeAwareScrollView(
                    context = context,
                    // 共页模式没有轨道可拖，退回老语义：横滑走满一截就切栏（点按钮的等价动作）。
                    thresholdPx = if (sharedPage) Ui.dp(context, 56) else 0,
                    ignoreTouchIn = { if (sharedPage || index == currentIndex) swipeIgnore else null },
                    canSwipe = { direction -> currentIndex + direction in 0 until tabCount },
                    track =
                        if (sharedPage) {
                            null
                        } else {
                            object : SwipeTrack {
                                override fun onDrag(dx: Float) = dragTrack(dx)

                                override fun onRelease(dx: Float, velocityX: Float) =
                                    releaseTrack(velocityX)
                            }
                        },
                    onSwipe = { direction -> if (sharedPage) commit(currentIndex + direction) },
                ).apply {
                    // 底色由外层（本页的 Aurora）铺，这里留透明：再刷一层会盖掉光晕。
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    // 内容比屏幕矮时也把根容器拉到整屏高，底色才能铺满（同 [Ui.scrollPage]）。
                    isFillViewport = true
                    addView(page)
                }
            pages += page
            slides += slide
            pager.addView(
                slide,
                FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
            )
        }

        tabStrip = TabStrip(context, tabs) { index -> settleTo(index) }

        // 底栏**浮在内容之上**（FrameLayout 叠层）。玻璃的含义就是「下面有东西滚过去」；
        // 以前它在内容下方另占一行，玻璃后面永远只是同一块页面底色，怎么调都像块白板。
        val stage = FrameLayout(context)
        stage.addView(pager, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        stage.addView(
            tabStrip,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM),
        )
        addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // 玻璃要抓「当前那格」背后的一块，滚动 / 切页后重抓。
        slides.forEach { slide ->
            slide.setOnScrollChangeListener { _, _, _, _, _ -> tabStrip.refreshGlass() }
        }
        rebindGlass()
    }

    /** 第 [index] 格的滚动区内容容器。 */
    fun content(index: Int): LinearLayout = pages[index]

    /** 改一格底栏的文字（例如带数字的「未添加 93」）。 */
    fun setTabTitle(index: Int, title: String) = tabStrip.setTitle(index, title)

    /** 当前格的内容换过（切栏 / 搜索 / 异步填充）后，重抓底栏玻璃后面的画面。 */
    fun refreshGlass() = tabStrip.refreshGlass()

    /** 当前格的内容回到顶部。 */
    fun scrollToTop() {
        slides.getOrNull(currentIndex)?.scrollTo(0, 0)
    }

    /** 外部直接指定停在哪一格（首屏定初始 tab 用，不带滑动动画）。 */
    fun select(index: Int) {
        val target = index.coerceIn(0, tabCount - 1)
        if (sharedPage) {
            commit(target)
            return
        }
        trackOffset = target * pager.width.toFloat()
        applyTrack()
        commit(target)
    }

    /**
     * 拖动中：整条轨道跟着手指走，两端带橡皮筋。
     *
     * [dx] 是**屏幕坐标**下手指相对按下点的水平位移，往左为负 —— 往左拖，轨道往左滚、露出下一页。
     * 必须是屏幕坐标，理由见 [SwipeAwareScrollView.dispatchTouchEvent]：轨道是平移 ScrollView
     * 本身实现的，若用局部坐标，位移会自己喂自己。
     */
    private fun dragTrack(dx: Float) {
        if (sharedPage) return
        val w = pager.width
        if (w <= 0) return
        if (!dragging) {
            dragging = true
            // 基准取**当前实际偏移**，不是 `currentIndex × 宽`：吸附动画跑到一半时再按下，
            // 后者会把轨道瞬间拽回起点，看着就是闪一下。
            dragBase = trackOffset
        }
        if (!tracking) {
            tracking = true
            tabStrip.freezeGlass(true)
        }
        snap?.cancel()
        val raw = dragBase - dx
        val max = (tabCount - 1) * w.toFloat()
        trackOffset =
            when {
                raw < 0f -> -minOf(-raw * EDGE_RUBBER, w * EDGE_MAX_RATIO)
                raw > max -> max + minOf((raw - max) * EDGE_RUBBER, w * EDGE_MAX_RATIO)
                else -> raw
            }
        applyTrack()
    }

    /**
     * 松手：过半个屏、或者甩得够快，就吸附到相邻那格；否则弹回。
     *
     * 只认位移会让人觉得「慢慢拖也切不了」；只认速度又会一点就飞。两个都给，任一满足即可。
     *
     * ★★★ 「朝下一页走了多远」= **`当前偏移 − currentIndex × 宽`**（往左拖为正），必须与速度同号：
     * 往左拖 ⇒ 偏移变大 ⇒ 正值 ⇒ 切下一页；左甩 ⇒ `vx < 0` ⇒ 也是下一页。写成它的反号，
     * 拖过半屏松手会被吸向**左边**那页（在第一页时就是原地弹回，用户报的「拖很远也翻不过去」）。
     */
    private fun releaseTrack(velocityX: Float) {
        if (sharedPage) return
        val w = pager.width
        if (w <= 0) return
        dragging = false
        val fling = resources.displayMetrics.density * FLING_DP
        val moved = trackOffset - currentIndex * w
        val target =
            when {
                moved > w / 2f || velocityX < -fling -> currentIndex + 1
                moved < -w / 2f || velocityX > fling -> currentIndex - 1
                else -> currentIndex
            }.coerceIn(0, tabCount - 1)
        settleTo(target)
    }

    /** 吸附到第 [target] 格：从当前位置动画过去，结束后再落实高亮与回调。 */
    private fun settleTo(target: Int) {
        val capped = target.coerceIn(0, tabCount - 1)
        if (sharedPage) {
            commit(capped)
            return
        }
        val to = capped * pager.width.toFloat()
        val from = trackOffset
        if (from == to) {
            commit(capped)
            return
        }
        snap?.cancel()
        val animator =
            ValueAnimator.ofFloat(from, to).apply {
                duration = SNAP_MS
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    trackOffset = it.animatedValue as Float
                    applyTrack()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        /** 被拖动打断时不能当成「到站」：那会把中途的位置当成终点提交。 */
                        private var interrupted = false

                        override fun onAnimationCancel(animation: Animator) {
                            interrupted = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            if (interrupted) return
                            trackOffset = to
                            applyTrack()
                            commit(capped)
                        }
                    },
                )
            }
        snap = animator
        animator.start()
    }

    /** 真正切换：解冻玻璃、挪高亮、通知调用方、重抓。重复同一格是空操作。 */
    private fun commit(target: Int) {
        val wasTracking = tracking
        tracking = false
        // 拖动期只扩容过（见 [syncVisibility]），停稳后再把多留的那页收回去；
        // 推迟一拍，别让这轮 requestLayout 压在吸附的最后一帧上。
        post { syncVisibility() }
        if (target == currentIndex) {
            if (wasTracking) {
                tabStrip.freezeGlass(false)
                tabStrip.refreshGlass()
            } else {
                tabStrip.refreshGlass()
            }
            return
        }
        currentIndex = target
        tabStrip.select(target)
        onSelect(target)
        // 换数据源那一次是 forced 抓帧，不受冻结影响；抓完再解冻，画面已经在新的那页上。
        rebindGlass()
        tabStrip.freezeGlass(false)
    }

    /**
     * 把轨道整体平移到 [trackOffset]。
     *
     * ★★ 偏移**先取整**再分给各页。`translationX` 落到亚像素（0.37px 这种）时，整页显示列表
     * 会被双线性重采样：字的一侧多出一圈淡边、一帧清晰一帧发虚。取整后每页都落在整数像素上；
     * 三页共用**同一个**整数偏移，页与页之间也不会错出半像素的缝（1px ≈ 0.35dp，看不出来）。
     */
    private fun applyTrack() {
        val w = pager.width
        if (w <= 0) return
        val offset = trackOffset.roundToInt()
        slides.forEachIndexed { i, slide -> slide.translationX = (i * w - offset).toFloat() }
        syncVisibility()
    }

    /**
     * 视口里只可能同时出现相邻的两页；其余 INVISIBLE，不画也不重算。
     *
     * ★ 手势进行中**只扩容、不收缩**：`visibility` 变化会 `requestLayout`，那一拍整个轨道要
     * 重新测量（一页几十张卡片、每条带渐变），正好卡在拖动帧上。抬手后 [commit] 会再走一次。
     */
    private fun syncVisibility() {
        val w = pager.width
        if (w <= 0) return
        val first = (trackOffset / w).toInt().coerceIn(0, slides.lastIndex)
        val second = (first + 1).coerceAtMost(slides.lastIndex)
        val prev = visibleWindow
        val lo = if (tracking && prev != null) minOf(first, prev.first) else first
        val hi = if (tracking && prev != null) maxOf(second, prev.second) else second
        if (prev == lo to hi) return
        visibleWindow = lo to hi
        slides.forEachIndexed { i, slide ->
            val want = if (i in lo..hi) View.VISIBLE else View.INVISIBLE
            if (slide.visibility != want) slide.visibility = want
        }
    }

    /**
     * 玻璃换成盯着当前这一格的滚动区。
     *
     * 三格各有自己的 [ScrollView]，抓错源就会「底栏里透出别的页面的内容」。
     */
    private fun rebindGlass() {
        // 共页模式（游戏应用）只建了一格，而 currentIndex 可能已经是 1：退回第一格，别断源。
        val slide = slides.getOrNull(currentIndex) ?: slides.firstOrNull()
        slide?.let { tabStrip.bindGlassSource(it, this) }
        // 共页模式切栏只换可见性、不滚动，而这一拍新内容还没排好版；
        // 等布局走完再强制抓一次，否则玻璃里透出的还是上一栏。
        post { tabStrip.refreshGlass(force = true) }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // ★ 只有**宽度真变了**才按格宽重排偏移（旋转 / 折叠 / 首次布局）。无条件重置的话，
        // 拖动中任何一次子 View 的 requestLayout（滚到头、状态刷新、可见性变化）都会把手指
        // 拖出的偏移抹掉，下一帧 MOVE 又设回来 —— 一跳一跟。
        if (pager.width != trackWidth) {
            trackWidth = pager.width
            if (!dragging && snap?.isRunning != true) trackOffset = currentIndex * pager.width.toFloat()
        }
        applyTrack()
    }

    private companion object {
        /**
         * 内容底部让给浮岛的空白（dp）。
         *
         * 岛高约 48 + 上方 10 + 下方 12 ≈ 70dp，多留 26dp 作滚动到底时的收尾呼吸。
         * 宁多勿少：留少了会出现「最后一行被玻璃压着、怎么也滚不出来」。
         */
        const val BOTTOM_CLEARANCE_DP = 96

        /** 轨道吸附动画时长（ms）。再短显硬、再长显拖沓。 */
        const val SNAP_MS = 260L

        /** 越界拖动时允许露出的比例（屏宽的百分之多少）：够看出「到头了」，又不会拖走半屏空白。 */
        const val EDGE_RUBBER = 0.35f
        const val EDGE_MAX_RATIO = 0.18f

        /** 认作「甩」的速度阈值（dp/s）。慢拖靠位移，快甩靠它。 */
        const val FLING_DP = 900f
    }
}

/**
 * 横向手势的接管者：`onDrag` 每帧给一次位移，`onRelease` 抬手时给位移与速度。
 *
 * 有了它，[SwipeAwareScrollView] 自己不再判定「走够多少就切页」——切成哪页由接管者按
 * 位移 / 速度决定（[TabbedPage] 的轨道就是这么做的）。
 */
private interface SwipeTrack {
    fun onDrag(dx: Float)

    fun onRelease(dx: Float, velocityX: Float)
}

/**
 * 认得「左右滑动」的 [ScrollView]。
 *
 * ## 为什么不能只挂 `setOnTouchListener`
 *
 * 内容里的卡片行都是**可点**的（[Ui.entryRow] / [Ui.switchRow] 会给行挂点击和涟漪）。
 * `ViewGroup` 的分发顺序是「先给子 View，子 View 不吃才轮到自己的 `OnTouchListener`」——
 * 于是从一张卡片上起手横滑时，DOWN 被那一行吃掉，挂在 ScrollView 上的监听**根本收不到**；
 * 更糟的是那行会把手势当成「点了一下」，滑完顺手就打开了那个页面。
 * （实测踩到过：在「功能」格从「管理应用」那行起手左滑，直接跳进了应用管理页。）
 *
 * 所以改在 [dispatchTouchEvent] 里拿**全部**事件（它比子 View 更早），并旦认定是横滑就：
 *
 * 1. 给下面那行补一个 **ACTION_CANCEL**，让它撤销按下态、不要触发点击；
 * 2. 把这条手势剩下的部分**自己吃掉**（返回 `true`），不再往下传。
 *
 * 竖直方向的滚动完全不受影响：判定要求横向位移至少是纵向的 [SWIPE_RATIO] 倍，
 * 达不到就原样交给 [ScrollView] 处理。
 *
 * ★ 横滑意图**一冒头就锁死整笔手势**（`|dx| > touchSlop` 且大于 `|dy|`），并立刻给下层补 CANCEL：
 * ScrollView 只看 `dy > touchSlop` 就开始拖，而切页要等 dx 走满 [thresholdPx]，中间那段内容
 * 会被拖着上下走；回弹也会被这一点 dy 误触发，把切页整个吃掉（用户：「左右切换页面时当前页面
 * 会上下滑」/「经常无法切换」）。
 *
 * [ignoreTouchIn] 里的手势整条不判（搜索框：横拖是在选字），下手点落在它上面就放行。
 *
 * ## 上下拉到头时的回弹是**自己画的**
 *
 * 系统那套拉伸（`overScrollMode = always`）在真机上一次都没出现（ColorOS / HyperOS 都一样），
 * 而内容不满一屏的页面（首页 / 功能）连「能不能拉」都看不出来——用户的原话是「不像设置那样
 * 可以有上下拉动的动效」。所以这里在拉到头时把内容整体推开一小段（位移按 [RUBBER] 阻尼、
 * 上限 [MAX_PULL_DP]），松手弹回。可滚动区间内完全不碰，滚动仍是系统原生行为。
 *
 * ## 两种横向模式
 *
 * - **有 [track]**：本控件只负责「认定这是横滑」并逐帧把位移交出去，切不切页、切到哪页由
 *   接管者按位移和速度决定（[TabbedPage] 的轨道：拖半屏才换页）。
 * - **没有 [track]**：老语义——位移满 [thresholdPx] 回调一次 [onSwipe]，[EDGE_RUBBER] 让它
 *   跟着手指走一小段（[canSwipe] 说切不动时到极限就停住），松手弹回。
 */
private class SwipeAwareScrollView(
    context: Context,
    private val thresholdPx: Int = 0,
    private val ignoreTouchIn: () -> View? = { null },
    /** 这个页面认不认横滑切页。不认的页面（[Ui.scrollPage]）不许锁手势，竖滚照旧。 */
    private val swipeable: Boolean = true,
    /** 这个方向上还有没有下一页。没有时就只做跟手回弹，不切页。 */
    private val canSwipe: (direction: Int) -> Boolean = { true },
    /**
     * 横向手势的接管者。给了它就**完全放手**：每帧把位移交出去、抬手把位移与速度交出去，
     * 由它决定轨道怎么走（[TabbedPage] 用它做「拖半屏才切页」）。
     *
     * 不给就退回老语义：位移满 [thresholdPx] 回调一次 [onSwipe]。
     */
    private val track: SwipeTrack? = null,
    private val onSwipe: (direction: Int) -> Unit = {},
) : ScrollView(context) {

    private var downX = 0f
    private var downY = 0f

    /** 按下点的**屏幕**横坐标：横滑位移只认它（理由见 [dispatchTouchEvent] 的 MOVE）。 */
    private var downRawX = 0f

    /** 这条手势已经被「抢」过来了：剩下的 MOVE / UP 都由本控件吃掉。 */
    private var hijacked = false

    /** 这一笔手势已认定成横滑：整笔都不再竖滚、不再回弹，直到抬手。 */
    private var horizontal = false

    /** 下手点落在 [ignoreTouchIn] 上：整条手势都不判。 */
    private var ignored = false

    /** 上一次 MOVE 的 y：回弹按「每帧位移」累加，不按「起点位移」（否则从半屏外拖到顶会一口气弹开）。 */
    private var lastY = 0f

    /** 当前把内容推开了多少 px（正数 = 往下推开）。 */
    private var pullOffset = 0f

    /** 这一笔手势是不是已经拉出内容了。只有它才会拦住滚动。 */
    private var pulling = false

    /** 拉的方向：`1` 往下、`-1` 往上。整笔手势只认这个方向，掉头只收回、不反向推。 */
    private var pullSign = 1

    /** 上一次 MOVE 的 x：横滑跟手位移同样按「每帧位移」累加，理由同 [lastY]。 */
    private var lastX = 0f

    /** 横向甩动的测速器：只有 [track] 接管时才用（老语义只认位移、不认速度）。 */
    private var velocity: VelocityTracker? = null

    /** 当前把内容横向推开了多少 px（正数 = 往右）。 */
    private var edgeOffset = 0f

    /** 横滑推开的上限（px）。 */
    private val maxEdgePx = MAX_EDGE_DP * resources.displayMetrics.density

    /** 推开的上限（px）。 */
    private val maxPullPx = MAX_PULL_DP * resources.displayMetrics.density

    /** 手指要走多远才算「在拉」而不是「在点」。 */
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    /**
     * 竖拉回弹。**放在 [dispatchTouchEvent] 里**：子 View（卡片行）会先把 DOWN 吃掉，
     * `onTouchEvent` 拿不到 DOWN，`lastY` 就会沿用上一笔手势的坐标——第一帧位移大得离谱，
     * 内容一下弹到上限或者干脆不动（「有时候识别不出来」就是这么来的）。
     */
    private fun handlePull(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastY = event.y
                pulling = false
                // 上一笔的回弹可能还在跑：接着当前位移拉，别一下跳回 0。
                pullOffset = getChildAt(0)?.translationY ?: 0f
                getChildAt(0)?.animate()?.cancel()
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - lastY
                lastY = event.y
                if (!pulling) {
                    // 用「相对按下点的累计位移」判定：手慢时每帧 dy 都可能小于 touchSlop，
                    // 按单帧判会一直认不出（「有时候识别不出来」就是这么来的）。
                    val total = event.y - downY
                    if (abs(total) <= touchSlop) return false
                    // 只有竖着拉才回弹：横滑时手指总会带一点上下，这点 dy 会把内容推开再弹回。
                    if (abs(total) < abs(event.x - downX) * SWIPE_RATIO) return false
                    val atEdge =
                        (total > 0 && !canScrollVertically(-1)) ||
                            (total < 0 && !canScrollVertically(1))
                    if (!atEdge) return false
                    pulling = true
                    pullSign = if (total > 0) 1 else -1
                    // 下面的卡片 / ScrollView 都当成「这下手势作废」，否则松手会被当成点了一下。
                    cancelBelow(event)
                }
                // 掉头只把已经推开的量收回来，不往反方向推（要反拉得重新起手）。
                val next = pullOffset + dy * rubber()
                setPull(
                    if (pullSign > 0) next.coerceIn(0f, maxPullPx) else next.coerceIn(-maxPullPx, 0f),
                )
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    pulling = false
                    releasePull()
                    // 吞掉 UP：子 View 早就收到 CANCEL 了，再放行只会多出一次「点击」。
                    return true
                }
            }
        }
        return false
    }

    /** 越接近上限越推不动（不然能一直拉出一条空屏）。 */
    private fun rubber(): Float =
        RUBBER * (1f - abs(pullOffset) / maxPullPx).coerceIn(0f, 1f)

    private fun setPull(offset: Float) {
        pullOffset = offset
        getChildAt(0)?.apply {
            if (offset == 0f) animate().cancel()
            translationY = offset
        }
    }

    private fun releasePull() {
        if (pullOffset == 0f) return
        pullOffset = 0f
        getChildAt(0)
            ?.animate()
            ?.translationY(0f)
            ?.setDuration(SPRING_MS)
            ?.setInterpolator(DecelerateInterpolator())
            ?.start()
    }

    /** 横滑跟手：内容按每帧位移往手指方向推一点，越接近上限越推不动。 */
    private fun trackEdge(event: MotionEvent) {
        val step = event.x - lastX
        lastX = event.x
        val next = edgeOffset + step * EDGE_RUBBER * (1f - abs(edgeOffset) / maxEdgePx).coerceIn(0f, 1f)
        setEdge(next.coerceIn(-maxEdgePx, maxEdgePx))
    }

    private fun setEdge(offset: Float) {
        edgeOffset = offset
        getChildAt(0)?.apply {
            if (offset == 0f) animate().cancel()
            translationX = offset
        }
    }

    private fun releaseEdge() {
        if (edgeOffset == 0f) return
        edgeOffset = 0f
        getChildAt(0)
            ?.animate()
            ?.translationX(0f)
            ?.setDuration(SPRING_MS)
            ?.setInterpolator(DecelerateInterpolator())
            ?.start()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downRawX = event.rawX
                lastX = event.x
                // 上一笔的回弹可能还在跑：接着当前位移跟手，别一下跳回 0。
                edgeOffset = getChildAt(0)?.translationX ?: 0f
                hijacked = false
                horizontal = false
                ignored = touchInIgnored(event.rawX, event.rawY)
                if (track != null) {
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain()
                    feedVelocity(event)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                // ★★★ 横滑位移只能认**屏幕坐标**，不能认 `event.x`。
                //
                // 分页轨道是靠平移这个 ScrollView 自己实现的：视图一挪，系统投递给它的
                // `event.x` 也跟着变（局部坐标系绑在视图上）。于是手指没动、位移也「变了」——
                // 位移 → 平移 → 位移 成环，每帧偏移自己喂自己，轨道越拖越疯、画面左右乱闪、
                // 邻页文字糊成两层。`rawX` 不受视图平移影响，环就断了。
                val rawDx = event.rawX - downRawX
                feedVelocity(event)
                // 横向意图一冒头就锁死整笔手势：ScrollView 只看 dy > touchSlop 就开始拖，
                // 而切页要等 dx 走满 thresholdPx，中间那段内容就被拖着上下走了。
                // 已经在竖拉的（pulling）不抢：拉出内容后手指横向一动不该顺带切页。
                if (!hijacked && !ignored && !pulling && !horizontal && swipeable &&
                    abs(rawDx) > touchSlop && abs(rawDx) > abs(dy)
                ) {
                    horizontal = true
                    // 上一笔的竖拉回弹可能被 CANCEL 在半路（DOWN 里 cancel 了动画），内容就停在
                    // 几十 px 的偏移上；这一笔只横滑、不再走 pull 分支，那个偏移会一直留着 ——
                    // 页面内容整体错位，看着像「文字浮起来一层」。横滑一锁定就把它收回去。
                    getChildAt(0)?.let { content ->
                        if (content.translationY != 0f) {
                            pullOffset = 0f
                            content
                                .animate()
                                .translationY(0f)
                                .setDuration(SPRING_MS)
                                .setInterpolator(DecelerateInterpolator())
                                .start()
                        }
                    }
                    cancelBelow(event)
                }
                if (horizontal) {
                    if (track != null) {
                        // 接管：每一帧都把位移交出去，轨道跟着手指走。
                        track.onDrag(rawDx)
                    } else if (!hijacked) {
                        trackEdge(event)
                        val direction = if (dx < 0) 1 else -1
                        // 锁住之后只看横向走够没有：走够了才切页，没走够就整笔作废（不再竖滚）。
                        if (canSwipe(direction) && abs(dx) >= thresholdPx && abs(dx) >= abs(dy) * SWIPE_RATIO) {
                            hijacked = true
                            onSwipe(direction)
                        }
                    }
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // 锁过横向的手势下面早就收到 CANCEL 了，UP 也一并吃掉。
                if (horizontal) {
                    horizontal = false
                    hijacked = false
                    if (track != null) {
                        feedVelocity(event)
                        track.onRelease(event.rawX - downRawX, velocityX())
                    } else if (edgeOffset != 0f) {
                        releaseEdge()
                    }
                    velocity?.recycle()
                    velocity = null
                    return true
                }
                hijacked = false
                velocity?.recycle()
                velocity = null
            }
        }
        // 竖拉：拦下来就别再让 ScrollView 跟着滚（到了头本来就滚不动）。
        if (!hijacked && !ignored && handlePull(event)) return true
        return super.dispatchTouchEvent(event)
    }

    /** 横向甩动的速度（px/s，往左为负）。没有测速时返回 0，退回「只看位移」。 */
    private fun velocityX(): Float =
        velocity?.let {
            it.computeCurrentVelocity(1000)
            it.xVelocity
        } ?: 0f

    /** 把这一拍喂给测速器，坐标换成屏幕坐标（否则轨道一平移，速度也跟着失真）。 */
    private fun feedVelocity(event: MotionEvent) {
        val tracker = velocity ?: return
        val copy = MotionEvent.obtain(event)
        copy.setLocation(event.rawX, event.rawY)
        tracker.addMovement(copy)
        copy.recycle()
    }

    /** 让下面的卡片和 ScrollView 当这一笔手势作废：撤销按下态、停掉已经开始的拖动。 */
    private fun cancelBelow(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    /** 下手点是不是落在 [ignoreTouchIn] 上（用屏幕坐标比，`rawX/rawY` 也是屏幕坐标）。 */
    private fun touchInIgnored(rawX: Float, rawY: Float): Boolean {
        val view = ignoreTouchIn() ?: return false
        if (!view.isShown || view.width == 0) return false
        val origin = IntArray(2)
        view.getLocationOnScreen(origin)
        return rawX >= origin[0] &&
            rawX < origin[0] + view.width &&
            rawY >= origin[1] &&
            rawY < origin[1] + view.height
    }

    private companion object {
        /** 横向位移至少要达到纵向的这么多倍才认作「左右滑动」，否则就是在上下滚。 */
        const val SWIPE_RATIO = 1.5f

        /** 手指走 1px，内容推开多少（阻尼）。 */
        const val RUBBER = 0.4f

        /** 推开量的上限（dp）：再拉多也只是这么一小段，不会把内容拖出屏幕。 */
        const val MAX_PULL_DP = 68f

        /** 横滑跟手的阻尼（比竖拉轻一点：跟着手指走才「灵动」）。 */
        const val EDGE_RUBBER = 0.5f

        /** 横滑跟手的上限（dp）：和切页阈值同一个量级，到头就停住等切页。 */
        const val MAX_EDGE_DP = 56f

        /** 松手回弹的时长（ms）。 */
        const val SPRING_MS = 240L
    }
}

/**
 * 页码指示：一页一颗圆点，当前页主题绿、其余浅灰。
 *
 * ## ★ 为什么自己画，而不是「一个圆点一个子 View」
 *
 * 之前是 `LinearLayout` + N 个 `View`，每颗挂一个 `GradientDrawable(OVAL)`、
 * 靠 `LinearLayout.LayoutParams(dot, dot)` 定尺寸。**只要父容器在某一轮布局里把子 View
 * 量成 `AT_MOST`/`EXACTLY` 的扁高度，圆就被拉成一条横条**——用户 2026-10-27 报的
 * 「页面指示圆点变成了横条」正是这个。真实原因写在布局参数里，肉眼看不出来，换个父容器
 * 就复现。
 *
 * 现在整组**一颗 View 全画完**：尺寸由 [onMeasure] 自己定，圆永远画在
 * `min(宽, 高)` 的范围内，任何父容器都拉不扁。顺便少了一堆子 View。
 *
 * 用法：
 * ```
 * dots.pageCount = 3
 * dots.currentPage = 1
 * ```
 * [pageCount] <= 1 时由调用方 `GONE`（只有一页不需要指示）。
 */
class PageDotsView(
    context: Context,
) : View(context) {

    private val density = resources.displayMetrics.density

    /** 一颗点的直径（dp）。6dp 在 560dpi 上只有 21px，实机上小得像个标点，取 7dp。 */
    private val dotPx = DOT_DP * density

    /** 点与点之间的缝（dp）。和直径取同一个量级，两颗点才读得成「两颗」而不是一根虚线的碎片。 */
    private val gapPx = GAP_DP * density

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    var pageCount: Int = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
            invalidate()
        }

    var currentPage: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val contentW = if (pageCount <= 0) 0f else pageCount * dotPx + (pageCount - 1) * gapPx
        val width = resolveSize((contentW + paddingLeft + paddingRight).toInt(), widthMeasureSpec)
        val height = resolveSize((dotPx + paddingTop + paddingBottom).toInt(), heightMeasureSpec)
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        if (pageCount <= 0) return
        val totalW = pageCount * dotPx + (pageCount - 1) * gapPx
        val availW = width - paddingLeft - paddingRight
        // 整组**居中**：父容器给多宽都居中，不跟着左对齐。
        val startX = paddingLeft + (availW - totalW) / 2f
        val radius = dotPx / 2f
        val centerY = paddingTop + radius
        for (index in 0 until pageCount) {
            paint.color = if (index == currentPage) Ui.COLOR_PRIMARY else Ui.COLOR_TEXT_WEAK
            canvas.drawCircle(startX + radius + index * (dotPx + gapPx), centerY, radius, paint)
        }
    }

    companion object {
        /** 圆点直径（dp）。 */
        const val DOT_DP = 7f

        /** 圆点间距（dp）。 */
        const val GAP_DP = 7f
    }
}
