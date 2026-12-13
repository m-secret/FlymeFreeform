package io.github.msecret.flymefreeform

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * 设置与真机验证界面。
 *
 * 刻意做成「手机上直接可见」：状态、每个启动策略的结果、原始命令、实时日志都在这里，
 * 不依赖 adb 就能判断哪一步走通了。
 *
 * ## 版面：三个 tab
 *
 * 早先是一整页往下排（标题 → 基础权限 → 启动按钮 → 设置 → 其他 → 调试）。加了「关于」之后
 * 已经长到约 1.4 屏，最底下的东西得滚一下才看得见。现在按用途切成三格：
 *
 * | tab | 放什么 |
 * | --- | --- |
 * | **首页** | 一张「前提检查表」：运行环境 + 权限三行 → 缺项提示 → `[启动主动呼出]` |
 * | **功能** | 分三节：呼出与触感（主动呼出与轮盘 / 更多面板 / 触感 / 游戏设置）、应用与图标（管理应用 / 图标）、小窗（小窗尺寸 / 小窗关闭方式） |
 * | **设置** | 「常规」（后台隐藏）/「备份与恢复」/「调试」（运行日志）/「关于」（一行入口 → [AboutActivity]）四节 |
 *
 * ## 区块标题：只有「功能」「设置」两格有
 *
 * 判据是**「有 ≥2 个组需要区分」**，不是「每个 tab 都该配标题」。功能格三节、设置格四节都得有
 * 路标；**首页只有一组可枚举的行**（四行 + 一颗主行动按钮），标题不承担区分任务，只是占一行。
 *
 * 首页这块 2026-10-08 曾按要求补过「状态 / 权限」两个标题，2026-10-09 又撤掉了 ——
 * 为什么撤（一行内容配大标题；且「权限」那三行本身就是状态，两个标题成了上位词／下位词），
 * 写在 [buildCallTab] 的注释里。
 *
 * 标题固定在顶部、**底栏贴在屏幕下方**（都放在滚动区之外，见 [TabbedPage]）——底栏跟着内容
 * 滚走的话，滑到半屏就不知道自己在哪一格、也切不回去。除了点底栏，**在内容区左右滑动也能切页**。
 * 三格各自都不到一屏，正常情况下不用滚。
 *
 * ## 三格的内容是**一次建好**的
 *
 * 切换只改各块的 `visibility`，**不重建**。这样每格里的 View 引用（权限行、启动按钮、检查
 * 更新那行的状态文字）一直有效，[refreshStatus] 不必关心当前停在哪一格，切回来滚动位置也还在。
 * 代价是三块内容常驻内存——几屏列表的量，可以忽略。
 *
 * 每一组仍是**一张卡**（[CardGroup]），组内行之间没有缝、组与组之间留实缝。
 */
class MainActivity : Activity() {

    private lateinit var store: SettingsStore
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var callTab: LinearLayout
    private lateinit var featureTab: LinearLayout
    private lateinit var settingsTab: LinearLayout

    private lateinit var appManageButton: LinearLayout

    /**
     * 「功能」tab 卡片里的「图标」那一行。
     *
     * 2026-10-08 从「主动呼出与轮盘」页搬来：图标来源是全局观感，不属于「呼出」那套参数。
     * 标题随当前来源变（[updateIconSourceLabel]），**没有副标题**（见 [buildFeatureTab] 里那段）。
     *
     * 点它进 [IconSettingsActivity] —— 来源选择与「默认 vs 当前来源」的对比预览都在那一页
     * （用户 2026-10-08：「这个做到二级菜单是不是更好」）。这一行只留**摘要**，不做选择。
     */
    private lateinit var iconSourceButton: LinearLayout

    private lateinit var serviceButton: TextView
    private lateinit var overlayRow: PermissionRow
    private lateinit var shizukuRow: PermissionRow
    private lateinit var accessibilityRow: PermissionRow

    /**
     * 「哪个功能要哪个权限」+「当前缺什么、少了它哪些用不了」的说明区。
     *
     * 用容器而不是一个固定 TextView：[refreshStatus] 每次按当前权限状态重建，
     * 文案才能跟着变（[Ui.hint] 的加粗是在创建时处理的，事后改 `.text` 会丢掉加粗）。
     */
    private lateinit var permissionHintBox: LinearLayout

    /** 上一次拼这块提示时的「缺项组合」：没变就不重建（见 [renderPermissionHints]）。 */
    private var hintKey: String? = null

    /**
     * 「设置」tab → 「关于」下面的两条菜单（2026-10-08：关于整块搬进了二级页 [AboutActivity]）。
     *
     * 用户当天的原话是「我的意思是关于下有俩菜单，不是点进去才有俩 tab」——**层级摆在设置页
     * 这一层**：`Flyme 小窗`（版本 / 主页）和`更新与下载`（自动更新 / 日志 / 下载）各进一页。
     *
     * 第二条的副标题要随「有没有新版本」变（见 [refreshAboutRows]），所以得留住引用。
     */
    private lateinit var aboutAppRow: LinearLayout
    private lateinit var aboutUpdateRow: LinearLayout

    /**
     * 「外观」那三行所在的容器。
     *
     * 切档时**只把这三行重画一遍**，不动整页 —— 配色没变的切换（跟随系统 ↔ 同色的浅/深）
     * 因此一点都不会闪，见 [applyThemeMode]。
     */
    private lateinit var appearanceBox: LinearLayout
    private lateinit var overlayNoticeBox: LinearLayout
    private var overlayNoticeRowState: Pair<Boolean, Boolean>? = null
    private val shizukuReceivedListener = rikka.shizuku.Shizuku.OnBinderReceivedListener { refreshOverlayNoticeLater() }
    private val shizukuDeadListener = rikka.shizuku.Shizuku.OnBinderDeadListener { refreshOverlayNoticeLater() }
    private val shizukuPermissionListener = rikka.shizuku.Shizuku.OnRequestPermissionResultListener { _, _ ->
        refreshOverlayNoticeLater()
    }

    private fun refreshOverlayNoticeLater() {
        mainHandler.post { if (!isFinishing && !isDestroyed) renderOverlayNoticeRow() }
    }

    /**
     * 上一次**真正画到界面上**的配色是不是深色。
     *
     * 用来判断「那次配置变更到底有没有落到界面上」：`setApplicationNightMode` 之后个别 ROM
     * 不发配置变更，界面还停在旧配色，这个值与目标不符就该补一次重建（见 [applyThemeMode]）。
     */
    private var paintedDark = false

    /**
     * [UpdateCenter] 状态一变就把「更新与下载」入口行的副标题重写一遍。
     *
     * 这条链路正是「自动检测更新」存在的意义：不订阅的话，自动查到新版本也没人告诉用户，
     * 那个开关就成了摆设。
     */
    private val updateBadgeListener: () -> Unit = {
        if (!isFinishing && !isDestroyed) {
            refreshAboutRows()
            announceUpdateIfNeeded()
        }
    }

    /**
     * 备份 / 恢复走子线程：写文件 + MediaStore 的几次 IPC，别压在主线程上
     * （和 [LogActivity] 同一套做法）。
     */
    private val worker = Executors.newSingleThreadExecutor()

    /** 备份进行中：防连点（连点会往「下载」里塞好几个同名文件）。 */
    private var backingUp = false

    /** 当前停在哪一格；`-1` = 还没铺过。切页动画靠它判断方向（新页从哪边滑进来）。 */
    private var currentTab = -1

    /**
     * 这一页**铺起来时**该停在哪一格。
     *
     * 只在 `onCreate` 从 `savedInstanceState` 里读一次（见 [onSaveInstanceState]）。
     * 为什么需要它：改「外观」、系统切深浅色、旋屏都会让 Activity 重建，而颜色/宽度全是在
     * `onCreate` 里重新建出来的 —— 重建后如果无条件 `selectTab(TAB_CALL)`，用户刚在「设置」
     * 点完深色就被一脚踢回首页（用户 2026-10-20 原话：「切换颜色强制回首页」）。
     */
    private var initialTab = TAB_CALL

    /**
     * 无障碍「连上 / 断开」的回调，注册在服务端（见 [FreeformAccessibilityService.addConnectionListener]）。
     *
     * 用事件而不是轮询：原来点完「用 Shizuku 写回无障碍」是等 10 秒（每 400ms 看一次），
     * 而系统 bind 本服务可能更慢——开机后第一次尤其慢。用户看到的就成了「写回之后识别不到，
     * 退出软件再进来才行」。现在服务一连上就回调这里，多久都不会漏。
     */
    private val a11yConnectionListener: () -> Unit = { if (!isFinishing && !isDestroyed) refreshStatus() }

    /**
     * 「面板在别处改了设置」（轮盘固定 / 底栏 / 工具顺序）→ 重刷状态。
     *
     * 面板是**不占焦点、也不让本页暂停**的悬浮窗，所以本页收不到 `onResume`：
     * 用户在面板里把某个应用加进轮盘之后回来，「管理轮盘应用」那行的「已固定 N / 6」会停在旧值。
     * 机制见 [SettingsEvents]。
     */
    private val panelChangeListener: () -> Unit = {
        if (!isFinishing && !isDestroyed) refreshStatus()
    }

    /**
     * 「主动呼出服务**起来了 / 停了**」→ 重刷那颗按钮。
     *
     * 服务是**异步**起来的（`startForegroundService` + 冷启动进程 + 服务 `onCreate`），
     * 界面原来只在点按钮后**固定 400ms** 刷一次（见 [toggleService]），追不上时按钮就停在
     * 「启动主动呼出」，而触摸条其实已经能用了（2026-10-10 用户报：重启应用后按钮才变回
     * 「停止主动呼出」，但服务一直是跑着的）。机制见 [ServiceEvents]。
     */
    private val serviceStateListener: () -> Unit = {
        if (!isFinishing && !isDestroyed) refreshStatus()
    }

    /**
     * 「后台隐藏」：用户主动离开应用时，把整个 task 结束并移出「最近任务」。
     * 为什么必须逐个 Activity 挂、为什么不用别的 API，都写在 [AppContext.hideFromRecentsOnLeave]。
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        AppContext.hideFromRecentsOnLeave(this)
    }

    /**
     * 打开一个页面。**本页里所有跳转都走它**。
     *
     * [AppContext.startActivity] 会把这次跳转标成「不是用户主动离开」。少了这一步，本页在
     * 「后台隐藏」打开时会被下面这条链路清掉：点入口 → `startActivity` → ColorOS 回调本页的
     * `onUserLeaveHint()` → `finishAndRemoveTask()` → **刚打开那一页连 task 一起消失**
     * （用户报的「点运行日志／功能页入口就闪退」）。详见 [AppContext.hideFromRecentsOnLeave]。
     */
    private fun openPage(intent: Intent) = AppContext.startActivity(this, intent)

    /** 打开外部链接（浏览器）。同样要先标记，理由见 [openPage]。 */
    private fun openExternal(url: String) {
        AppContext.noteInternalNavigation()
        UpdateChecker.openUrl(this, url)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ★ 主题必须在**建界面之前**解析：所有 `Ui.COLOR_*` 都是「读这一刻的 palette」，
        //   View 建好之后颜色就烘进去了，再改不会回头刷（见 [Ui.attach]）。
        Ui.attach(this)
        AppContext.attach(this)
        paintedDark = Ui.isDark
        store = SettingsStore(this)
        // 重建（改外观 / 旋屏 / 系统切深浅色）后回到原来那一格，别把人踢回首页。
        initialTab = savedInstanceState?.getInt(STATE_TAB, TAB_CALL) ?: TAB_CALL
        setContentView(buildContent())
        // **先挂监听、再刷状态**：反过来的话，「刷状态」与服务「连上」挤在同一瞬间时，
        // 那次回调会因为监听还没挂上而丢掉，界面就停在旧状态（用户报的「重进后显示未开启」）。
        FreeformAccessibilityService.addConnectionListener(a11yConnectionListener)
        // 同理：服务「起来 / 停了」的通知也要在刷状态**之前**挂上（见 [ServiceEvents]），
        // 否则服务恰好在「挂监听」与「刷状态」之间起来时，那一拍会被丢掉。
        ServiceEvents.addListener(serviceStateListener)
        refreshStatus()
        // Shizuku 服务可用时自动重连/恢复授权，减少系统重启、软件更新后手动再点。
        rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(shizukuReceivedListener)
        rikka.shizuku.Shizuku.addBinderDeadListener(shizukuDeadListener)
        rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        ShizukuShell.startAutoReconnect()
        // 顺手静默查一次更新（开关关着、或距上次不到设定频率就直接返回，见 [UpdateCenter]）。
        // ★ **先挂监听再查**：查到新版本时关于入口那一行要立刻亮起来。
        UpdateCenter.addListener(updateBadgeListener)
        SettingsEvents.addListener(panelChangeListener)
        UpdateCenter.autoCheck(this)
    }

    override fun onStart() {
        super.onStart()
        refreshStatus()
    }

    /** 见 [initialTab]：把当前那一格记进实例状态，重建后据此恢复。 */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (currentTab >= 0) outState.putInt(STATE_TAB, currentTab)
    }

    override fun onResume() {
        super.onResume()
        // 停在本页期间系统切了深浅色：配置变更可能只在回到前台时才送达，也可能被后台服务
        // 抢先消化掉（见 [onConfigurationChanged] 的说明）。这里补一刀：本页画出来的配色
        // 与当前 palette 不一致就重画，别让人非得退出重进。
        Ui.attach(this)
        if (!isFinishing && !isDestroyed && paintedDark != Ui.isDark) repaintForTheme()
        refreshStatus()
        // 用户可能刚从系统设置里开关了无障碍服务，这里同步一次遮罩状态。
        FreeformAccessibilityService.refreshIfRunning()
        // 自动检查的结果可能在页面还没拿到焦点时就回来了（那种情况不弹，见 [announceUpdateIfNeeded]），
        // 回到前台时补上。
        announceUpdateIfNeeded()
    }

    /**
     * 拿到窗口焦点后**补弹**「发现新版本」提示框。
     *
     * ★★ 这是 2026-10-28 补的，缺它时提示框会**永久丢失**：
     * [announceUpdateIfNeeded] 要求 `hasWindowFocus()`，而生命周期里 **`onResume` 时窗口还没拿到焦点**
     * （焦点在 `onResume` 之后由 `ViewRootImpl` 授予，随后才回调 `onWindowFocusChanged(true)`）。
     * 于是「结果在后台回来 ⇒ `onResume` 补弹」这条路每次都被焦点判据挡掉，而真正拿到焦点时
     * 又没有任何回调再叫它一次 —— 自动检查的提示框只在「结果恰好落在有焦点的那一瞬」才会出现，
     * 其余情况一律静默（入口行仍亮着「发现新版本 x」，用户却从没被提示过）。
     *
     * 只在 `hasFocus = true` 那一拍调：失去焦点（下拉通知栏、弹窗、切走）时不该弹。
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) announceUpdateIfNeeded()
    }

    override fun onDestroy() {
        rikka.shizuku.Shizuku.removeBinderReceivedListener(shizukuReceivedListener)
        rikka.shizuku.Shizuku.removeBinderDeadListener(shizukuDeadListener)
        rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        FreeformAccessibilityService.removeConnectionListener(a11yConnectionListener)
        ServiceEvents.removeListener(serviceStateListener)
        UpdateCenter.removeListener(updateBadgeListener)
        SettingsEvents.removeListener(panelChangeListener)
        worker.shutdown()
        super.onDestroy()
    }

    /**
     * 「恢复设置」的文件选择器回来了。
     *
     * 只处理 [REQUEST_RESTORE]：别的请求码（比如 Shizuku 授权）不归这里管。
     *
     * 拿到 Uri 后**先解析、再问用户**：把「这是谁的备份、什么时候导的、多少项」摆出来，
     * 用户点「覆盖恢复」才真动手——覆盖是不可逆的，不能点一下文件就直接写进去。
     */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_RESTORE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val parsed =
            runCatching { SettingsBackup.parse(this, uri) }.getOrElse { error ->
                DebugLog.warn("BACKUP_PARSE_FAILED", null, error)
                Toast.makeText(this, "读不了这个备份：${error.message}", Toast.LENGTH_LONG).show()
                return
            }
        // ★ 标题带上**导出时间**（用户 2026-10-10 踩的坑）：系统文件选择器按**文件名**排，
        //   而我们的文件名是时间戳 ⇒「20261008…」那种老备份反而排在最前面，点第一个就把设置
        //   恢复成半个月前的样子（轮盘少了一项、图标回到「默认」），用户却以为选的是最新那份。
        //   正文里本来也有一行「导出于 xxx」，但扫一眼容易漏；放到标题上躲不掉。
        AppDialog.show(
            activity = this,
            title = "恢复设置 · ${parsed.exportedAtText}",
            message =
                "将用这份备份**覆盖当前全部设置**（${parsed.count} 项）。\n" +
                    "备份来自 ${parsed.appVersion}。\n\n" +
                    "覆盖后无法撤销——建议先做一次备份。",
            positiveText = "覆盖恢复",
        ) { applyRestore(parsed) }
    }

    // ---- 界面构建 ----

    private fun buildContent(): View {
        val page = TabbedPage(this, "Flyme 小窗", TAB_ITEMS) { index -> selectTab(index) }

        callTab = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        featureTab = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        settingsTab = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        buildCallTab()
        buildFeatureTab()
        buildSettingsTab()

        // 三块各自落在轨道的一格里（横向跟手滑动靠三页同屏排开）。
        page.content(0).addView(callTab)
        page.content(1).addView(featureTab)
        page.content(2).addView(settingsTab)

        page.select(initialTab)
        selectTab(initialTab)
        return page
    }

    /**
     * 切了 tab 之后要做的事：刷一次状态。
     *
     * **底栏高亮不在这里管**：点标签和左右滑动两条路都先经过 [TabbedPage]，由它统一挪高亮
     * 再回调到这里，免得两条路各挪一次、顺序一乱就不同步。
     *
     * ★ 也不在这里切可见性：三页现在**同时**挂在轨道上（见 [TabbedPage]），滑到一半要看见
     * 邻页，`GONE` 掉会直接露出页面底色。位置全部由轨道偏移决定。
     */
    private fun selectTab(index: Int) {
        currentTab = index
        refreshStatus()
    }

    /**
     * 「首页」tab：一张**前提检查表**（运行环境 + 三项授权）+ 主行动。
     *
     * ⚠️ 顶上原来还有一段自我介绍（「免 root 的角落呼出 + 小窗工具集…」）。2026-10-08 用户要求
     * 清掉应用内多余的描述文字，它第一个被删：**用户已经装进来了，不需要再被推销一遍**，
     * 后半句「原生侧边栏面板、收迷你浮窗没有等价实现」更是在解释**没做**的东西。
     *
     * ## 为什么这一格最终**一个区块标题都不配**（2026-10-09）
     *
     * 走过一圈弯路，记下来免得再绕：运行环境这一行原本在「设置 → 关于」里，2026-10-08 挪到首页，
     * 并按用户当时的要求拆成「状态」「权限」两节。可这一挪就出了问题 —— 那一节只有**一行**内容，
     * 大标题比内容还显眼；更要紧的是「权限」那三行右端全是状态（已授予 / 已授权 / 已连接），
     * 于是并列的两个标题成了**上位词与下位词**（权限本身就是状态的一种），语义上自相矛盾。
     *
     * 结论：这四行回答的是**同一个问题**——「为什么点了没反应 / 我还缺什么」，本来就该在一组里。
     * 而[区块标题存在的条件是「有 ≥2 个组需要区分」]：「功能」tab 有「呼出与触感 / 应用与图标 / 小窗」
     * 三节、需要路标；首页只有这一组可枚举的行，标题不承担区分任务，纯占位。卡片自身
     * （白底圆角）已经是足够的分组信号。
     *
     * ⚠️ **别为了「好看」把标题加回来**，也别把这四行拆回两张卡 —— 拆卸一次就退回到上面那个矛盾。
     * 「关于」那边同理：这一行**不许**搬回去（关于页装的是「不会变的身份档案」：版本号、仓库地址、
     * 更新记录；而运行环境是**装到另一台机器上就会变**的运行时状态，两者性质不同）。
     */
    private fun buildCallTab() {
        // ★ 顶部留白得**自己补**：本格一个区块标题都没有（理由见上），而另外两格各自靠第一个
        // [Ui.sectionTitle] 自带的 [Ui.SPACE_SECTION_TOP] 把内容从大标题下拉下来。首页少了那一步，
        // 卡片就直接贴在「Flyme 小窗」下面（用户 2026-10-09：「首页的框很贴近 Flyme 小窗，
        // 和别的页面不一样，现在每页都不一样」）。取值见 [TAB_TOP_GAP_DP]。
        callTab.addView(Ui.spacer(this, TAB_TOP_GAP_DP))
        overlayRow =
            permissionRow(
                name = "悬浮窗权限",
                detail = "主动呼出必需",
                grantedText = "已授予",
                actionText = "去授权",
            ) {
                openPage(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                )
            }
        shizukuRow =
            permissionRow(
                name = "Shizuku",
                // ⚠️ 别再写成「增强项，可选」（2026-10-10 用户指出不对）。
                // 「可选」只对**主动呼出**成立（那条路 DirectStart 优先，Shizuku 只是兜底）；
                // 但 **窗内关闭**（单击小横条）**必需** —— 它的开关本身就被 Shizuku 卡着
                // （`OutsideTapSettingsActivity` 里 `enabled = ShizukuShell.hasPermission`），
                // **横条自动定位**也必需（读系统日志要 shell 身份）。
                // 写法对齐同一张卡里的其它行（「主动呼出必需」/「窗外关闭 · 识屏 · 截屏」）。
                detail = "窗内关闭 · 横条定位",
                grantedText = "已授权",
                actionText = "去授权",
            ) {
                ShizukuShell.requestPermission(REQUEST_SHIZUKU)
                mainHandler.postDelayed({ refreshStatus() }, 1_000L)
            }
        accessibilityRow =
            permissionRow(
                name = "无障碍服务",
                detail = "窗外关闭 · 识屏 · 截屏",
                grantedText = "已连接",
                actionText = "去开启",
            ) {
                FreeformAccessibilityService.openSettings(this)
            }
        // 第一行是「这台机器支不支持小窗」，下面三行是「该给的授权给了没」。合成一张卡 =
        // 一张前提检查表：从上往下扫一遍就知道还差什么。
        callTab.addView(
            CardGroup(this)
                .row(runtimeRow())
                .row(overlayRow.root)
                .row(shizukuRow.root)
                .row(accessibilityRow.root),
        )
        // 「无障碍服务」那一行**下面**的常驻说明（用户 2026-10-08 要求「在无障碍下面加描述提示」）。
        //
        // 为什么必须常驻、不能只在出问题时才说：这条是**每个用户每次开机都会遇到**的事，
        // 而且症状出现在应用外面（系统弹「检测到…获取无障碍权限」），用户第一反应是「这软件有问题」。
        // 放在这一行正下方，是他会来找答案的位置。
        //
        // 按 [Ui.hint] 的约定，说明文字放卡片**外面**（不进 [CardGroup] 的行），所以它排在卡片之后。
        // 文案只讲「为什么被关」和「弹框是什么」，**不讲**怎么办——怎么办由下面那两条药丸负责，
        // 免得和 [renderPermissionHints] 里的兜底提示重复。
        //
        // ★ **这段文案按系统分家**（[AccessibilityGrant.systemNote]）：ColorOS 上才有「反诈会关掉
        // 无障碍 + 补回后弹一次框」这回事，别的系统返回空串 ⇒ **一个字都不加**（用户 2026-10-09：
        // 「非 ColorOS 就不用提示 ColorOS 无障碍关闭的那个了」）。⚠️ 别为了「这地方别空着」
        // 硬凑一句通用的 —— 那是人人都看、人人都不需要的噪音。
        AccessibilityGrant.systemNote(this).takeIf { it.isNotBlank() }?.let { note ->
            callTab.addView(Ui.hint(this, note))
        }
        permissionHintBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        callTab.addView(permissionHintBox)
        // 「用 Shizuku 写回无障碍」**不常显**了（见 [renderPermissionHints]）：它只在无障碍
        // 真的没连上、且 Shizuku 可用时才露出来。用户反馈原来那个常显的大按钮 + 四行说明
        // 「太显眼、占用了一大块」——而它本来只是「重启后开关被系统清掉」时的兜底动作。
        callTab.addView(Ui.spacer(this, GROUP_GAP_DP))
        // 一屏只有一个 filled button，它是这一页的主行动。
        serviceButton = Ui.filledButton(this, "启动主动呼出") { toggleService() }
        callTab.addView(serviceButton)
    }

    /**
     * 「功能」tab：功能参数页的入口，**按大类分节**。
     *
     * 早先这一格是一张卡平铺五行、不配区块标题。用户 2026-10-08 指出「主动呼出 / 轮盘应用本来
     * 就是一个大类下的」，要求照「设置」tab 那样加小节标题，于是改成同一套写法
     * （[Ui.sectionTitle] + 一张 [CardGroup]）。
     *
     * ## 分节按「管的东西」切（2026-10-08 晚，第二版）
     *
     * 第一版是「呼出轮盘 / 面板与图标 / 小窗」，用户当天就指出两处不对：
     *
     * - **「图标」挂在「面板」下面是错的**——图标来源是**全局**的：轮盘、更多面板、底栏共用
     *   同一套，放进「面板与图标」会让人以为它只管面板；
     * - **「管理应用」跟「呼出」没关系**——它管的是「轮盘里放哪些应用」＝**内容**，而
     *   「主动呼出与轮盘」管的是「怎么呼出、轮盘多大」＝**外观与行为**，一个标题盖不住两样。
     *
     * 现在按用户给的分法：
     *
     * - **呼出与触感**——怎么呼出、轮盘多大、面板什么行为、哪些动作震（都是「这个东西怎么表现」）；
     * - **应用与图标**——放哪些应用、这些应用长什么样（都是「内容与素材」）；
     * - **小窗**——小窗怎么关。
     *
     * ⚠️ 第一节 2026-10-09 从「页面设置」改成「**呼出与触感**」：加了「触感」这一行之后，
     * 「页面设置」既和底栏那个「设置」tab 撞名，又和旁边两节的名词并列句式对不上；而「触感」
     * 之所以不叫「反馈」——「反馈」在中文里首先被读成「提意见 / 问题反馈」。
     */
    private fun buildFeatureTab() {
        // ⚠️ 这里**不要**补顶部留白：本格第一个元素就是 [Ui.sectionTitle]，它自带
        // [Ui.SPACE_SECTION_TOP]，再叠一段就比「设置」多出整整 30dp（2026-10-09 修掉的那处
        // 三格不齐，错的一头正是这里多出来的那一份 —— 见 [TAB_TOP_GAP_DP]）。
        // 计数放**副标题**，和「更多面板 / 默认页 · 横屏位置」一个样式；塞进标题的话标题长短会随
        // 计数跳（早先就是「管理应用（轮盘 4 / 6）」）。初始值先给 0，`refreshStatus()` 会立刻刷成真实值。
        appManageButton =
            Ui.entryRow(this, "管理应用", "轮盘 0 / ${SettingsStore.MAX_PINS_PER_PAGE}") {
                openPage(Intent(this, AppManagementActivity::class.java))
            }
        // 图标来源：标题写**当前**用的是哪一类。点它进 [IconSettingsActivity]（选择 + 对比
        // 预览都在那一页）；标题的初始值随便给，紧接着的 `refreshStatus()` 会刷成真实值。
        //
        // ⚠️ 原来还挂着一行副标题（`ICON_SOURCE_DETAIL` =「跟随系统图标集 / 默认 / 第三方图标包」），
        // 2026-10-08 用户要求清掉应用内多余的描述文字时删了：那三类来源进子页就全看得到，
        // 放在入口行上只是把子页的目录抄一遍。
        iconSourceButton =
            Ui.entryRow(this, "图标：默认") {
                openPage(Intent(this, IconSettingsActivity::class.java))
            }

        // ---- 呼出与触感：怎么呼出、面板什么行为、震哪些动作 ----
        //
        // ⚠️ 「触感」这一行要在 [CardGroup.row] **之前**调 [Ui.setRowEnabled]：CardGroup 装行时
        // 是看 `clickable` 决定刷不刷涟漪的（同「小窗关闭方式」那一行的处理），装完再压会留下
        // 「灰的还能点」。判据只有一个：本机有没有振动马达（[Haptics.isSupported]）—— 平板整机
        // 没有马达，那种机器上 `vibrate()` 不报错也不震，开关摆出来只会让人以为是我们没实现。
        val hapticsUsable = Haptics.isSupported(this)
        val hapticRow =
            Ui.entryRow(
                this,
                "触感",
                if (hapticsUsable) "轮盘 / 更多面板" else "本机无振动马达",
            ) {
                openPage(Intent(this, HapticSettingsActivity::class.java))
            }
        Ui.setRowEnabled(hapticRow, hapticsUsable)
        featureTab.addView(Ui.sectionTitle(this, "呼出与触感"))
        featureTab.addView(
            CardGroup(this)
                .row(
                    Ui.entryRow(this, "主动呼出与轮盘") {
                        openPage(Intent(this, CornerSettingsActivity::class.java))
                    },
                )
                // 副标题早先是「默认页 / 工具顺序」——工具顺序 2026-10-08 已经挪到「管理应用」
                // 那一页里去拖了，这一页现在管的是默认页与横屏贴哪边。
                .row(
                    Ui.entryRow(this, "更多面板", "默认页 / 横屏位置") {
                        openPage(Intent(this, DrawerSettingsActivity::class.java))
                    },
                )
                .row(hapticRow)
                .row(
                    Ui.entryRow(this, "游戏设置", "关闭主动呼出 / 窗外点击") {
                        openPage(Intent(this, GameSettingsActivity::class.java))
                    },
                ),
        )
        // 「呼出」这一块的**按系统分家**提醒（空串就不加这一行，见 [SystemSupport.overlayGestureNote]）。
        SystemSupport.overlayGestureNote(this).takeIf { it.isNotEmpty() }?.let { note ->
            featureTab.addView(Ui.hint(this, note))
        }

        // ---- 应用与图标：内容与素材 ----
        featureTab.addView(Ui.sectionTitle(this, "应用与图标"))
        featureTab.addView(
            CardGroup(this)
                .row(appManageButton)
                .row(iconSourceButton),
        )

        // ---- 小窗 ----
        featureTab.addView(Ui.sectionTitle(this, "小窗"))
        // 小窗这一整条链路（启动协议、识别、关闭动作）都要接**系统自己的**小窗框架，
        // 别的系统上**不会报错、只会点了没反应**。所以先问一句（[SystemSupport]）：
        // 不是本应用接得上的那一套，就把这一行压暗、去掉点击，并在下面写明为什么，
        // 别让用户点进去一个个试。
        //
        // ★ 文案按**系统画像**分三档（用户 2026-10-09：「flyme 原生就支持小窗，所以那块禁用，
        //   但是说明魅族已经支持，因为我们就是仿的 flyme」）：Flyme 上**不能说「不支持」**——
        //   人家系统本来就带小窗，这套交互还是照它做的。
        val freeformState = SystemSupport.freeformState(this)
        val freeformCards = CardGroup(this)
        // 「小窗尺寸」**只有 AOSP 形态有**：ColorOS 的窗口大小由系统自己定，我们一个像素都不碰，
        // 所以那一形态下**不列这一行**（不置灰 —— 摆了只会让人以为是我们没实现）。
        if (freeformState == SystemSupport.FreeformState.AOSP) {
            freeformCards.row(
                Ui.entryRow(
                    this,
                    "小窗尺寸",
                    "竖屏 ${store.aospFreeformScalePercent}% · " +
                        "横屏 ${store.aospFreeformScalePercentLandscape}%",
                ) {
                    openPage(Intent(this, FreeformSizeActivity::class.java))
                },
            )
        }
        val closeModeRow =
            Ui.entryRow(
                this,
                "小窗关闭方式",
                when (freeformState) {
                    // ★ OURS 与 AOSP **同一句**（2026-10-10）：两家的关闭动作同源 ——
                    //   窗外盖遮罩接住点击 + 窗内小横条补一记上滑（见 [CaptionTapClose] /
                    //   [OutsideTapSettingsActivity]），各写一份只会说岔。
                    SystemSupport.FreeformState.OURS,
                    SystemSupport.FreeformState.AOSP,
                    -> "窗外点击 / 窗内小横条"
                    SystemSupport.FreeformState.NATIVE -> "Flyme 原生小窗，无需启用"
                    SystemSupport.FreeformState.NONE -> "当前系统不支持"
                },
            ) {
                openPage(Intent(this, OutsideTapSettingsActivity::class.java))
            }
        // ⚠️ [Ui.setRowEnabled] 必须在 [CardGroup.row] **之前**调：CardGroup 是看 `clickable`
        //    决定刷不刷涟漪的，装完再压会留下「灰的还能点」。
        Ui.setRowEnabled(
            closeModeRow,
            freeformState == SystemSupport.FreeformState.OURS ||
                freeformState == SystemSupport.FreeformState.AOSP,
        )
        freeformCards.row(closeModeRow)
        featureTab.addView(freeformCards)
        when (freeformState) {
            // OURS / AOSP 都不加 hint：这两档下小窗是能用的，上面两行已经说清「尺寸」和
            // 「关闭方式」，再补一段解释只是噪音（用户 2026-10-10：「那个注释删了，没什么用」）。
            SystemSupport.FreeformState.OURS, SystemSupport.FreeformState.AOSP -> Unit
            SystemSupport.FreeformState.NATIVE ->
                featureTab.addView(
                    Ui.hint(
                        this,
                        "**Flyme 自带小窗**（下拉悬停、侧边呼出），本应用这一套就是把它的交互搬过来的" +
                            "——在魅族机型上直接用系统的就行，所以这块不用开。",
                    ),
                )
            SystemSupport.FreeformState.NONE ->
                featureTab.addView(
                    Ui.hint(
                        this,
                        "**小窗在这里还用不了**：启动 / 识别 / 关闭都得接系统自己的小窗框架，" +
                            "当前系统的形态还没适配。主动呼出、轮盘、更多面板不受影响。",
                    ),
                )
        }

    }

    /**
     * 把当前来源写进那一行的**标题**（这一行没有副标题，见 [buildFeatureTab]）。
     *
     * 图标包这一支**点名到具体是哪个包**（用户 2026-10-08：「图标：第三方图标包，能把第三方这个
     * 换成真实的名字吗」）。
     *
     * ⚠️ 以前这里写的是「只报类别、不点名」——理由是「那要扫描所有已安装应用，太贵」。那个理由
     * 其实不成立：**只查当前选中的那一个包**就够了（[iconPackLabel]），一次
     * `getApplicationLabel` 而已，主线程完全吃得消。要扫全部的是「让用户挑一个」那个场景
     * （`IconPackLoader.findIconPacks`），和这里无关。
     */
    private fun updateIconSourceLabel() {
        val texts = iconSourceButton.tag as? Ui.RowTexts ?: return
        val pack = store.iconPackPackage
        val want =
            when {
                pack.isNotBlank() -> "图标：${iconPackLabel(pack)}"
                store.useSystemIconSet -> "图标：跟随系统图标集"
                else -> "图标：默认"
            }
        setTextIfChanged(texts.title, want)
    }

    /**
     * 一个图标包**给人看**的名字（应用名，不是包名）。
     *
     * ⚠️ 只用于**已经选中的那一个**包。要拿「全部图标包的名字」得扫所有已安装应用
     * （见 `IconPackLoader.findIconPacks`），那是几百毫秒的活，**别放主页面**。
     *
     * 查不到（包被卸载 / 被禁用，但设置里还留着）就退回「第三方图标包」——
     * 这时候显示一串包名对用户更没有意义。
     */
    private fun iconPackLabel(pkg: String): String =
        runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault("第三方图标包")

    /** 「设置」tab：常规杂项 + 调试 + 关于。 */
    private fun buildSettingsTab() {
        buildAppearanceSection()

        // 这一节叫「常规」而不是「设置」：底栏那一格已经叫「设置」了，再套一层同名会把
        // 「这里是什么」和「我在哪一格」搅在一起。
        settingsTab.addView(Ui.sectionTitle(this, "常规"))
        overlayNoticeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        overlayNoticeRowState = null
        settingsTab.addView(overlayNoticeBox)
        renderOverlayNoticeRow()

        // 「备份与恢复」自成一节：它管的是**数据搬运**（把整份设置搬走 / 搬回来），
        // 和上面那个「后台隐藏」不是一个层面的东西，混进同一张卡会让人以为它也是普通开关。
        settingsTab.addView(Ui.sectionTitle(this, "备份与恢复"))
        settingsTab.addView(
            CardGroup(this)
                .row(
                    Ui.entryRow(this, "备份设置", "导出全部设置到「下载」") { doBackup() },
                )
                .row(
                    Ui.entryRow(this, "恢复设置", "从备份文件还原（覆盖当前设置）") { doPickBackup() },
                ),
        )
        settingsTab.addView(
            Ui.hint(
                this,
                "备份含**全部设置**与轮盘 / 底栏固定项，**不含权限**——悬浮窗、Shizuku、无障碍" +
                    "换机后要重新授权。",
            ),
        )

        // 「调试」自成一节，不挂在「设置」下面：运行日志跟前后两者没有关系，
        // 混在一张卡里会让人以为它也是某种「设置项」。
        settingsTab.addView(Ui.sectionTitle(this, "调试"))
        settingsTab.addView(
            CardGroup(this).row(
                Ui.entryRow(this, "运行日志") {
                    openPage(Intent(this, LogActivity::class.java))
                },
            ),
        )
        // 「关于」整块 2026-10-08 搬进了二级页（[AboutActivity]）：**Flyme 小窗**（版本 / 主页）
        // 和**更新与下载**（自动更新 / 手动更新 / 更新日志 / 下载）两个 tab。
        // 设置 tab 只留一个入口 —— 设置页要的是「找得到」，不是把人留在这儿读版本号。
        //
        // 副标题平时报版本，**有新版时改成「发现新版本 x」并染成主色**（见 [refreshAboutRow]）：
        // 那是全应用唯一会主动告诉用户「有新版本」的地方（自动检查不弹窗）。
        settingsTab.addView(Ui.sectionTitle(this, "关于"))
        aboutAppRow =
            Ui.entryRow(this, "Flyme 小窗", "版本 ${installedVersionText()} · GitHub 项目主页") {
                openPage(AboutActivity.intent(this, AboutActivity.SECTION_APP))
            }
        aboutUpdateRow =
            Ui.entryRow(this, "更新与下载", aboutUpdateDetail()) {
                openPage(AboutActivity.intent(this, AboutActivity.SECTION_UPDATE))
            }
        settingsTab.addView(CardGroup(this).row(aboutAppRow).row(aboutUpdateRow))
    }

    private fun renderOverlayNoticeRow() {
        if (!::overlayNoticeBox.isInitialized) return
        val available = ShizukuShell.hasPermission
        val checked = store.hideOverlayNotification
        if (overlayNoticeRowState == (available to checked)) return
        overlayNoticeRowState = available to checked
        overlayNoticeBox.removeAllViews()
        val row = Ui.switchRow(
            this, "隐藏悬浮窗提醒", checked,
            detail = (if (available) "自动隐藏系统的悬浮窗提醒，不影响悬浮窗功能。" else "需启动 Shizuku 并授予权限。") +
                "\n需保持 Shizuku 与主动呼出服务运行；关闭后停止自动隐藏，已隐藏的提醒不会立即恢复。",
            enabled = available,
        ) { enabled ->
            if (!ShizukuShell.hasPermission) {
                overlayNoticeRowState = null
                renderOverlayNoticeRow()
                return@switchRow
            }
            store.hideOverlayNotification = enabled
            overlayNoticeRowState = available to enabled
            if (enabled) worker.execute { ShizukuShell.hideOwnOverlayNotification(applicationContext) }
        }
        val recentsRow = Ui.switchRow(this, "后台隐藏", store.hideFromRecents) { checked ->
            store.hideFromRecents = checked
            AppContext.applyRecentsExclusion(this)
        }
        overlayNoticeBox.addView(CardGroup(this).row(recentsRow).row(row))
    }

    /** `1.1.0（110）`。 */
    private fun installedVersionText(): String =
        "${UpdateChecker.installedVersionName(this)}（${UpdateChecker.installedVersionCode(this)}）"

    /**
     * 「外观」：跟随系统 / 浅色 / 深色，三选一。
     *
     * 放在「设置」tab 最上面：它是整页的观感，不属于「常规」里那些功能开关。
     *
     * 三行都是 [Ui.choiceRow]（对勾 + 选中项染绿），和「小窗关闭方式」那类单选同一套长相；
     * **不做开关**——「夜间模式」不是开 / 关两态，而是「跟系统 / 我要浅 / 我要深」三态。
     *
     * ★ 三行装在一个**单独的容器**里（[appearanceBox]）：切档时只重画这三行，
     *   不重建整页（见 [applyThemeMode]）。
     */
    private fun buildAppearanceSection() {
        settingsTab.addView(Ui.sectionTitle(this, "外观"))
        appearanceBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        settingsTab.addView(appearanceBox)
        renderAppearanceRows()
        // 说明这一档的代价：轮盘 / 「更多」面板是浮在别人的界面上的，深色只影响**卡片**，
        // 不影响下层应用（用户容易以为「选了深色，小窗里的应用也该变」）。
        settingsTab.addView(
            Ui.hint(this, "只影响本应用自己的界面与浮层面板；小窗里的应用各用各的主题。"),
        )
    }

    /** 按 [store] 里的当前档位把「外观」那三行画一遍（切档后就地重画，不动整页）。 */
    private fun renderAppearanceRows() {
        if (!::appearanceBox.isInitialized) return
        val current = store.themeMode
        appearanceBox.removeAllViews()
        appearanceBox.addView(
            CardGroup(this)
                .row(
                    Ui.choiceRow(
                        this,
                        "跟随系统",
                        "系统切到深色时自动变深（默认）",
                        selected = current == SettingsStore.THEME_MODE_AUTO,
                    ) { applyThemeMode(SettingsStore.THEME_MODE_AUTO) },
                )
                .row(
                    Ui.choiceRow(
                        this,
                        "浅色",
                        selected = current == SettingsStore.THEME_MODE_LIGHT,
                    ) { applyThemeMode(SettingsStore.THEME_MODE_LIGHT) },
                )
                .row(
                    Ui.choiceRow(
                        this,
                        "深色",
                        selected = current == SettingsStore.THEME_MODE_DARK,
                    ) { applyThemeMode(SettingsStore.THEME_MODE_DARK) },
                ),
        )
    }

    /**
     * 改「外观」档位。
     *
     * ## ★ 配色没变时**绝不重建整页**（用户 2026-10-20：「跟随系统和下面颜色切换时，
     *    颜色也一样还会闪一下」）
     *
     * 「跟随系统」和「浅色」在系统是浅色时**看起来是同一个配色**，可档位语义不同（对勾要挪、
     * 以后系统切深色时行为不同）。早先这里一律「写完就 300ms 后 `recreate()`」，
     * 于是这种「颜色其实没变」的切换也把整页拆了重建一遍 —— 用户看到的就是白闪一下。
     *
     * 现在分两条路：
     * - **配色不变**（[Ui.isDark] == 目标色）→ 只重画那三行（[renderAppearanceRows]），
     *   页面本身一动不动，自然也就不用重建。
     * - **配色要变** → 颜色是建 View 时烘进 drawable / Paint 的，**整套 View 必须换掉**。
     *   ★ 本页在 manifest 里声明了 `configChanges="uiMode"`，所以系统**不会**销毁重建，
     *   而是回调 [onConfigurationChanged] —— 那里在同一个窗口里换视图树并淡出旧画面。
     *   Activity 重建是「窗口先没、新窗口后到」，中间那几帧谁也盖不住，怎么调都是一闪。
     */
    private fun applyThemeMode(mode: String) {
        if (store.themeMode == mode) return
        // 同上：拿本页真正画出来的配色当基准，别拿全局 palette（服务会抢着改它）。
        val wasDark = paintedDark
        store.themeMode = mode
        // 目标色自己算：刚点下去这一拍 `resources.configuration` 还是上一档的
        // （应用级夜间模式要等 applyAppNightMode 之后才跟上），不能拿它当目标。
        val wantDark = when (mode) {
            SettingsStore.THEME_MODE_LIGHT -> false
            SettingsStore.THEME_MODE_DARK -> true
            else -> Ui.systemDark(this)
        }
        if (wantDark == wasDark) {
            // 配色没变：只挪对勾。**不碰 applyAppNightMode 之外的东西，也不重建。**
            Ui.applyAppNightMode(this)
            renderAppearanceRows()
            return
        }
        // ★ **同步换色，不等系统那次配置变更**：`setApplicationNightMode` 的变更在 ColorOS 上
        //   可能迟到几百毫秒（用户：「延迟了很久才变」），个别时候干脆不来（「必须退出重进」）。
        Ui.attachAs(this, wantDark)
        repaintForTheme()
        // 系统控件（Switch / SeekBar）与 `values-night` 靠它跟上。它引发的配置变更到这里
        // 已经是同一套配色，[onConfigurationChanged] 会直接返回，不会再重建一次。
        Ui.applyAppNightMode(this)
    }

    /**
     * 配置变更（主要是深浅色）。
     *
     * ★ 本页声明了 `configChanges="uiMode"`，所以这里是**唯一**会走到「换配色」的地方，
     * 而且是**同一个窗口内**换：先把旧画面抓下来，`setContentView` 换整套视图，再把旧画面
     * 盖上去淡出（见 [ThemeFade]）。窗口不销毁就没有那几帧空白，过渡才真的平滑。
     *
     * 只处理配色真的变了的情况：字体缩放、密度之类的配置变更也会进来，那些不归这里管。
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isFinishing || isDestroyed) return
        // ★ 判据必须是 [paintedDark]（本页**画出来**的那套），不能用 [Ui.isDark]：
        //   `Ui` 是进程级单例，[OverlayGestureService] 也收到了这次配置变更、抢先
        //   `Ui.attach` 把 palette 换掉了。拿 `Ui.isDark` 比就是「自己和自己比」——
        //   永远相等，于是本页一次都不重画（用户：「跟随系统，系统从状态栏切换了颜色
        //   这里不会变，得退出」）。
        val wasDark = paintedDark
        Ui.attach(this)
        if (Ui.isDark == wasDark) return
        repaintForTheme()
    }

    /**
     * 按当前 palette 把整套视图换掉（同一个窗口内，旧画面盖上去淡出）。
     *
     * 颜色是建 View 时烘进去的 ⇒ 配色变了只能重建视图树，改 drawable / Paint 没用。
     * 调用前 palette 必须已经是目标配色（见 [Ui.attach]）。
     */
    private fun repaintForTheme() {
        val shot = ThemeFade.capture(this)
        // 停在哪一格要带过去（buildContent 按 [initialTab] 落位）。
        initialTab = currentTab
        setContentView(buildContent())
        paintedDark = Ui.isDark
        refreshStatus()
        if (shot != null) ThemeFade.play(this, shot)
    }

    /** 「更新与下载」入口行的默认副标题：**里面有什么**（版本号在它上面那一行）。 */
    private fun aboutUpdateDetail(): String = "自动更新 / 更新日志 / 下载"

    /**
     * 刷新「更新与下载」入口行的副标题。
     *
     * 两种状态：平时列里面有什么（次级灰），[UpdateCenter] 里有新版本时换成「发现新版本 x」
     * （主色）—— 不这么做的话，自动检查的结果就只存在于那一页里，而用户没理由天天点进去。
     */
    private fun refreshAboutRows() {
        val texts = aboutUpdateRow.tag as? Ui.RowTexts ?: return
        val latest = UpdateCenter.state.latestVersion
        if (latest == null) {
            setTextIfChanged(texts.detail, aboutUpdateDetail())
            texts.detail?.setTextColor(Ui.COLOR_ON_SURFACE_VARIANT)
        } else {
            setTextIfChanged(texts.detail, "发现新版本 $latest · 点进来看")
            texts.detail?.setTextColor(Ui.COLOR_PRIMARY)
        }
    }

    /**
     * 文案没变就不写。
     *
     * `TextView.setText` 即使内容一模一样也会重建 layout 并 `requestLayout()`；而 [refreshStatus]
     * 每次切页都会跑一遍，六七处一起重排，正好落在吸附动画收尾那一帧上——用户看到的就是
     * 「切页时闪一下」。
     */
    private fun setTextIfChanged(view: TextView?, text: String) {
        if (view != null && view.text?.toString() != text) view.text = text
    }

    /**
     * 自动检查发现新版本后**弹一次**提示框（用户 2026-10-08：「自动更新有新版本弹窗」）。
     *
     * 详细理由写在 `AboutActivity.announceUpdateIfNeeded`（同一份逻辑，两页都可能在前台，
     * 所以两边都要有）。要点两条：
     *
     * 1. 待办挂在 [UpdateCenter] 的状态里，**谁在前台谁消费** —— 后台那一页弹了用户也看不见，
     *    系统根本不会显示；
     * 2. 消费顺序是「先清待办、再弹窗」，因为清待办会再触发一次本方法。
     */
    private fun announceUpdateIfNeeded() {
        if (isFinishing || isDestroyed) return
        val state = UpdateCenter.state
        val version = state.latestVersion ?: return
        if (!state.pendingAnnounce) return
        if (!hasWindowFocus()) return
        UpdateCenter.acknowledgeAnnounce()
        UpdatePrompt.show(this, version, UpdateChecker.installedVersionName(this))
    }

    // ---- 备份与恢复 ----

    /**
     * 备份第一步：**先问一次**，确认了才真导出。
     *
     * 用户 2026-10-08：「备份设置点进去直接就执行了，加个二次确认比较好」。
     * 和「恢复设置」那边对齐——那个也是选完文件先弹一个「覆盖恢复」确认框
     * （见 [onActivityResult]）。区别是备份**不改任何东西**、只是往「下载」写一个文件，
     * 所以文案重点讲清「会往哪写、写什么」，不学恢复那边吓唬人。
     */
    private fun doBackup() {
        if (backingUp) return
        AppDialog.show(
            activity = this,
            title = "备份设置",
            message =
                "把**全部设置**导出成一个 json 文件，保存到系统「下载」目录。\n\n" +
                    "不会改动当前设置，也不含权限（悬浮窗 / Shizuku / 无障碍）。",
            positiveText = "备份",
        ) { runBackup() }
    }

    /**
     * 备份第二步：真正导出。
     *
     * 具体怎么写、为什么走 MediaStore、为什么是 JSON，都在 [SettingsBackup] 的类注释里。
     * 这里只管交互：导出完成后弹一个小对话框问要不要**分享**——换机场景里「直接发到新手机」
     * 比「自己去找文件、再想办法传」顺手得多（分享复用同一个文件，不额外产生副本）。
     */
    private fun runBackup() {
        if (backingUp) return
        backingUp = true
        worker.execute {
            val result = SettingsBackup.export(this)
            mainHandler.post {
                backingUp = false
                if (isFinishing || isDestroyed) return@post
                if (result == null) {
                    Toast.makeText(this, "备份失败，请重试", Toast.LENGTH_SHORT).show()
                    return@post
                }
                DebugLog.info("SETTINGS_BACKUP", "已导出 ${result.count} 项到 ${result.name}")
                AppDialog.show(
                    activity = this,
                    title = "备份完成",
                    message = "${result.count} 项设置已保存到「下载」：\n${result.name}",
                    positiveText = "分享",
                    negativeText = "好",
                ) { SettingsBackup.share(this, result.uri) }
            }
        }
    }

    /**
     * 恢复第一步：让用户挑一个备份文件。
     *
     * 用 `ACTION_OPEN_DOCUMENT`（SAF）而不是自己扫「下载」目录：**不需要任何存储权限**，
     * 而且用户把备份放哪儿都能选到（微信下载目录、网盘同步目录、数据线拷进来的都行）。
     *
     * ★ 跳之前先 [AppContext.noteInternalNavigation]：文件选择器是别的应用的界面，但 ColorOS
     * 连跳自家页面都会回调本页的 `onUserLeaveHint()`（见 [AppContext] 里那段）——「后台隐藏」
     * 开着的话本页会被连 task 一起清掉，**回来就收不到结果了**。
     */
    private fun doPickBackup() {
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                // 用 `*/*` 而不是 `application/json`：不少文件管理器把 .json 认成
                // `application/octet-stream`，按 json 过滤会让文件**看不见**。选错文件的代价由
                // 内容校验兜底（[SettingsBackup.parse] 会拒收不是备份的文件），不靠 MIME。
                type = "*/*"
                putExtra(
                    Intent.EXTRA_MIME_TYPES,
                    arrayOf(SettingsBackup.MIME, "text/plain", "application/octet-stream"),
                )
            }
        AppContext.noteInternalNavigation()
        runCatching { startActivityForResult(intent, REQUEST_RESTORE) }.onFailure {
            DebugLog.warn("BACKUP_PICK_FAILED", null, it)
            Toast.makeText(this, "打不开文件选择器", Toast.LENGTH_SHORT).show()
        }
    }

    /** 恢复第二步：写回 prefs，把运行态对齐，并重建界面。 */
    private fun applyRestore(parsed: SettingsBackup.Parsed) {
        val outcome = runCatching { SettingsBackup.apply(this, parsed) }
        val applied =
            outcome.getOrElse { error ->
                DebugLog.warn("SETTINGS_RESTORE_FAILED", null, error)
                Toast.makeText(this, "恢复失败：${error.message}", Toast.LENGTH_LONG).show()
                return
            }
        DebugLog.info(
            "SETTINGS_RESTORED",
            "恢复了 ${applied.written} 项设置" +
                if (applied.skipped > 0) "，跳过 ${applied.skipped} 项本版不认识的" else "",
        )
        // 界面上的开关、状态文字、固定项计数全是按旧值建的，整块重建最省事也最不容易漏。
        rebuildTabs()
        // ★ 光写进 prefs 只是让「读设置的地方」看到新值；几处**运行态**是各自持有的，
        // 必须挨个通知一遍，否则就会出现「设置页显示变了、功能还是旧的」。
        syncRuntimeAfterRestore()
        // 跳过的项要**说出来**：正常恢复（备份不比本机新）时不该有跳过项，
        // 一旦出现就说明这份备份来自更新的版本 —— 那几项会被丢下、让新版走默认值。
        Toast.makeText(
            this,
            if (applied.skipped > 0) {
                "已恢复 ${applied.written} 项；跳过 ${applied.skipped} 项本版没有的设置"
            } else {
                "已恢复 ${applied.written} 项设置"
            },
            Toast.LENGTH_SHORT,
        ).show()
    }

    /**
     * 把「运行态」对齐到刚恢复的设置。
     *
     * ★ 这是用户 2026-10-08 反馈的「**备份可以恢复，设置里内容也生效了，但是功能没生效**」的修法。
     *
     * [rebuildTabs] 只管界面；真正干活的那几个东西是**各自持有**设置的，得挨个叫醒：
     *
     * 1. **主动呼出服务**（[OverlayGestureService]）—— 触摸条、轮盘几何、轮盘固定项都在它手里，
     *    而且大部分是**启动时**读进字段 / View 的。见 [restartServiceForRestoredSettings]。
     * 2. **无障碍侧**（[FreeformAccessibilityService]）—— 「点小窗外关闭」的遮罩、「识屏」都挂在
     *    它身上，它按设置重铺。平时这条同步挂在 [onResume]（用户从系统设置回来时触发），
     *    而恢复流程页面**没走 `onResume`**，必须在这里手动补一次。
     * 3. **窗内小横条关闭**的常驻监听（[CaptionTapClose]）挂在服务上：服务被重启的话它自己会
     *    重读，没重启（比如恢复后 `enabled=false`）就得靠这一句。
     * 4. **日志开关**是进程内的静态量（[DebugLog.enabled]），它不跟着 prefs 走。
     * 5. **「后台隐藏」的标志**打在 task 上（[AppContext.applyRecentsExclusion]），同样不跟着
     *    prefs 走 —— 而且恢复完页面**不会**重新 `onResume`，必须在这里补一次。
     */
    private fun syncRuntimeAfterRestore() {
        DebugLog.enabled = store.debugLogEnabled
        CaptionTapClose.sync(this)
        FreeformAccessibilityService.refreshIfRunning()
        restartServiceForRestoredSettings()
        // ★ 5. 「后台隐藏」也是运行态：标志打在 task 上，不随 prefs 变。恢复完必须按新值
        // 重打一遍，否则「备份里是关的、本机原本开着」这种情况，卡片会一直躲着（见 [AppContext]）。
        AppContext.applyRecentsExclusion(this)
    }

    /**
     * 按恢复后的 [SettingsStore.enabled] 对齐「主动呼出」服务。
     *
     * - 备份说**不要**：正在跑就停掉（设置与运行态必须一致），没跑就什么都不做；
     * - 备份说**要**：没跑就启动；正在跑则 **stop → start 整条重启**。
     *
     * ## 为什么是「重启」而不是 `OverlayGestureService.reload`
     *
     * `reload` 只是往服务投一个 `ACTION_START`，服务收到后走一遍 `applySettings()` +
     * `refreshApps()`。那两步覆盖了触摸条、轮盘与固定项，**但触摸条的窗口参数、轮盘的几何、
     * 遮罩的位置都是「启动时」建出来的**，重发命令不保证它们重建。恢复是低频动作，
     * 多一次闪烁换「一定生效」，值得。
     */
    private fun restartServiceForRestoredSettings() {
        val running = OverlayGestureService.isRunning
        if (!store.enabled) {
            if (running) OverlayGestureService.stop(this)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            // 悬浮窗权限是主动呼出的**唯一硬前提**，没有它服务起不来。这里不能静默失败——
            // 说清「设置已恢复、授权后才会跑」，否则用户会以为恢复没生效。
            Toast.makeText(this, "设置已恢复。主动呼出需要悬浮窗权限，授权后即生效", Toast.LENGTH_LONG).show()
            return
        }
        if (running) {
            OverlayGestureService.stop(this)
            // `stop` 走的是 `stopSelf()`，异步（要等 `onDestroy` 把浮层收干净）。
            // 立刻 `start` 可能撞上还在收尾的旧实例，隔一小段更稳。
            mainHandler.postDelayed({ OverlayGestureService.start(this) }, SERVICE_RESTART_GAP_MS)
            // 重启是异步的，按钮文字与状态晚一点再对一次。
            mainHandler.postDelayed({ if (!isFinishing && !isDestroyed) refreshStatus() }, SERVICE_RESTART_GAP_MS * 2)
        } else {
            OverlayGestureService.start(this)
        }
    }

    /**
     * 把三格内容整体重建一遍。
     *
     * 不重建整页（重新 `setContentView`）是刻意的：那会把「当前停在哪一格」和滚动位置一起
     * 重置，而这里要的只是「把按旧设置画出来的东西换成新的」。各格的可见性由 [selectTab] 管，
     * `removeAllViews` 不影响它，所以重建完还停在原来那一格。
     */
    private fun rebuildTabs() {
        callTab.removeAllViews()
        featureTab.removeAllViews()
        settingsTab.removeAllViews()
        buildCallTab()
        buildFeatureTab()
        buildSettingsTab()
        refreshStatus()
    }

    // ---- 呼出晃动角度 ----
    //
    // 设置项 2026-10-08 已从这里的「调试」节挪进正式设置：
    // 「功能」tab → 主动呼出与轮盘 → 「轮盘动画」→ 「呼出晃动」（滑块，0~60°）。
    // 数据仍是同一个 [SettingsStore.menuSwingDeg]，这里不再留任何入口。

    /**
     * **首页**那张前提检查表的**第一行**：当前是什么系统、小窗能不能用。
     *
     * 2026-10-08 从「设置 → 关于」搬来（用户：「coloros 16、小窗可用 放在首页的状态」），
     * 2026-10-09 起和下面三行权限**同处一张卡**（为什么不分节见 [buildCallTab]）。
     * 它不是「关于」里那种翻一次就走的静态信息，而是**判断「点了没反应」的第一现场**：
     * 本应用只在 ColorOS 上验证过，别的系统上小窗会静默失效（见 [SystemSupport]）。
     *
     * 右侧给的是**状态文字**，不是无障碍那几行那种「去授权」药丸 —— 这一条没有可去的地方，
     * 只回答「小窗是个什么局面」（[SystemSupport.freeformStateLabel]）。
     * ★ 只有「谁都没有」才用错误色；**「系统自带」不是错**（Flyme），走普通次要色。
     */
    private fun runtimeRow(): View {
        val state = SystemSupport.freeformState(this)
        val texts =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.rowTitle(this@MainActivity, "运行环境"))
                addView(Ui.rowDetail(this@MainActivity, SystemSupport.romLabel(this@MainActivity)))
            }
        val stateView =
            TextView(this).apply {
                text = SystemSupport.freeformStateLabel(this@MainActivity)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, scaledSp(12f))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                // ★ **只有「谁都没有」才是警告**。Flyme 上小窗是系统自带的（2026-10-09 用户：
                // 「魅族就写 flyme 原生小窗」）—— 那报红等于说人家系统不行，所以走普通次要色。
                setTextColor(
                    when (state) {
                        SystemSupport.FreeformState.OURS -> Ui.COLOR_ACCENT
                        // AOSP 形态是「能用一半」：按小窗打开这条路是通的 ⇒ 给可用色，
                        // 差的那半（关闭方式）写在功能页那一行的说明里。
                        SystemSupport.FreeformState.AOSP -> Ui.COLOR_ACCENT
                        SystemSupport.FreeformState.NATIVE -> Ui.COLOR_TEXT_SECONDARY
                        SystemSupport.FreeformState.NONE -> Ui.COLOR_DANGER
                    },
                )
                gravity = Gravity.CENTER
                // 左边留一点，免得系统名太长时顶到状态文字上（和权限行一个做法）。
                setPadding(scaledSp(12f).toInt(), 0, 0, 0)
            }
        return Ui.row(this).apply {
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(stateView)
        }
    }


    // ---- 权限状态行 ----

    /** 一行权限：左边「名称 + 用途」，右边「当前状态」或「去授权」——两者**同一时刻只出现一个**。 */
    private class PermissionRow(
        val root: LinearLayout,
        val statusText: TextView,
        val actionButton: TextView,
    )

    /**
     * 一行权限。
     *
     * 版面按「左边说**这是什么、用来干嘛**，右边说**现在怎么样、要不要动**」分：
     * 权限名与用途拆成主副两行（名字是固定身份、用途是解释），状态挪到行尾。
     *
     * 右侧是**二选一**的：已授权时是一行状态文字，没授权时换成那颗「去授权」药丸。
     * 这样比原来「左下角一行状态 + 右下角一颗药丸」清爽——原来已授权时左侧那个 `✓ 已授予`
     * 和右侧空位对不齐、看着像没排完；现在右边缘永远只有一样东西，不会两块挤在一起。
     * 左列是 `weight=1`，所以右侧内容无论长短，标题都不会被推着左右跳。
     *
     * [detail] 是**用途**（「窗户关闭 · 识屏 · 截屏」这类），不随状态变；状态值由
     * [updatePermissionRow] 在刷新时填。
     */
    private fun permissionRow(
        name: String,
        detail: String,
        grantedText: String,
        actionText: String,
        onAction: () -> Unit,
    ): PermissionRow {
        val container = Ui.row(this)
        val left =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.rowTitle(this@MainActivity, name))
                addView(Ui.rowDetail(this@MainActivity, detail))
            }
        container.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // 已授权时显示的状态文字。颜色在刷新时按状态给（见 [updatePermissionRow]）。
        val status =
            TextView(this).apply {
                text = grantedText
                setTextSize(TypedValue.COMPLEX_UNIT_PX, scaledSp(12f))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Ui.COLOR_ACCENT)
                gravity = Gravity.CENTER
                // 左边留一点，免得长标题顶到状态文字上。
                setPadding(scaledSp(12f).toInt(), 0, 0, 0)
                visibility = View.GONE
            }
        container.addView(status)

        // 未授权时才出现的次要动作：M3 里它就是一枚 tonal 小按钮。
        val action =
            TextView(this).apply {
                text = actionText
                setTextSize(TypedValue.COMPLEX_UNIT_PX, scaledSp(12f))
                setTextColor(Ui.COLOR_ON_PRIMARY_CONTAINER)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(scaledSp(14f).toInt(), scaledSp(8f).toInt(), scaledSp(14f).toInt(), scaledSp(8f).toInt())
                background =
                    GradientDrawable().apply {
                        cornerRadius = scaledSp(20f)
                        setColor(Ui.COLOR_PRIMARY_CONTAINER)
                    }
                isClickable = true
                setOnClickListener { onAction() }
            }
        container.addView(action)
        return PermissionRow(container, status, action)
    }

    /**
     * 刷新某行权限：只动右侧那一格。
     *
     * [granted] 决定**显示哪一样**——状态文字和动作药丸互斥，不是叠在一起。
     * [actionText] 每次都给：无障碍那一行的动作会随状态在「去开启 / 重新连接」之间换。
     */
    private fun updatePermissionRow(
        row: PermissionRow,
        granted: Boolean,
        grantedText: String,
        actionText: String,
    ) {
        // ★ 值没变就别碰：`setText` 即使内容相同也会重建 layout 并 requestLayout，
        // 而本方法每次切页都会跑一遍 —— 三行一起重排，正好卡在吸附动画收尾那一帧上。
        if (row.statusText.text?.toString() != grantedText) row.statusText.text = grantedText
        val statusVis = if (granted) View.VISIBLE else View.GONE
        if (row.statusText.visibility != statusVis) row.statusText.visibility = statusVis
        if (row.actionButton.text?.toString() != actionText) row.actionButton.text = actionText
        val actionVis = if (granted) View.GONE else View.VISIBLE
        if (row.actionButton.visibility != actionVis) row.actionButton.visibility = actionVis
    }

    // ---- 状态刷新 ----

    private fun refreshStatus() {
        renderOverlayNoticeRow()
        val overlayGranted = Settings.canDrawOverlays(this)
        val shizukuGranted = ShizukuShell.hasPermission
        val a11yEnabled = FreeformAccessibilityService.isEnabledInSettings(this@MainActivity)
        val a11yConnected = FreeformAccessibilityService.isConnected

        // 状态文字保持**短**：用途已经写在副标题里了，这里再说一遍只会把整块撑长。
        updatePermissionRow(overlayRow, overlayGranted, "已授予", "去授权")
        updatePermissionRow(shizukuRow, shizukuGranted, "已授权", "去授权")
        // 判定**只看「有没有连上」**，不看那个可能被系统短暂改写的开关（见
        // [FreeformAccessibilityService.isEnabledInSettings]）：连上了就是连上了，
        // 这时候还显示「未开启」正是用户报的那个 bug。
        //
        // 没连上时不给状态文字、只给药丸：开关还在（只是服务没 bind 完）就说「重新连接」，
        // 开关真的没了才是「去开启」。以前是两个都显示，右侧于是挤成「已开但未连接 重新连接」。
        updatePermissionRow(
            accessibilityRow,
            a11yConnected,
            "已连接",
            if (a11yEnabled) "重新连接" else "去开启",
        )

        renderPermissionHints(overlayGranted, a11yConnected, a11yEnabled, shizukuGranted)

        setTextIfChanged(serviceButton, if (OverlayGestureService.isRunning) "停止主动呼出" else "启动主动呼出")
        // 悬浮窗权限是「主动呼出」的**唯一硬前提**：触摸条和轮盘面板都是悬浮窗，没有它什么都铺不出来。
        // 没授权就**置灰、点不动**（用户要求），而不是点下去才弹一句提示。
        // 已经跑起来时永远允许点（那是「停止」），哪怕权限中途被撤。
        Ui.setButtonEnabled(serviceButton, OverlayGestureService.isRunning || overlayGranted)
        setTextIfChanged(
            (appManageButton.tag as? Ui.RowTexts)?.detail,
            "轮盘 ${store.pinnedAll.size} 个 · ${store.pinPageCount} 页",
        )
        // 图标来源可能在别处（以后加别的入口）被改，回页面时对一次。
        updateIconSourceLabel()
        // 「更新与下载」入口的副标题要跟着「有没有新版本」变（自动检查在 [UpdateCenter] 里跑）。
        refreshAboutRows()
    }

    /**
     * 只在**缺东西的时候**给一句可读的提示：少了它，哪些功能用不了、怎么补。
     *
     * 原来这里还挂着一整块「哪个功能要哪个权限」的说明，用户反馈「太丑了，一大块」——
     * 那份对应关系已经压缩进每一行的**标题**里（见 [permissionRow] 的 label），
     * 这里就只留真正需要用户动作的内容，没有缺项时这一块**什么都不显示**。
     */
    private fun renderPermissionHints(
        overlayGranted: Boolean,
        a11yConnected: Boolean,
        a11yEnabled: Boolean,
        shizukuGranted: Boolean,
    ) {
        val running = OverlayGestureService.isRunning
        // ★ 同一种缺项状态不重建：这一段是 `removeAllViews` + 重新拼装，切页时每次重来一遍
        // 都会留一帧空白（用户看到的就是「一切页闪一下」）。
        val key = "$overlayGranted/$a11yConnected/$a11yEnabled/$shizukuGranted/$running"
        if (key == hintKey) return
        hintKey = key
        permissionHintBox.removeAllViews()
        if (!overlayGranted) {
            permissionHintBox.addView(
                Ui.hint(
                    this,
                    "**缺悬浮窗权限**：主动呼出启动不了（下面按钮是灰的）。点上面那一行的按钮授权即可。",
                ),
            )
        }
        if (running && !a11yConnected) {
            permissionHintBox.addView(
                Ui.hint(
                    this,
                    "**缺无障碍服务**：轮盘里的「点小窗外关闭」「识屏」「截屏」点了没反应，其余工具不受影响。",
                ),
            )
        }
        if (running && !shizukuGranted) {
            permissionHintBox.addView(
                Ui.hint(
                    this,
                    "**没有 Shizuku**：只是「小窗启动被拒时的兜底」和「关不掉时强制停掉该应用」用不了。",
                ),
            )
        }
        // 无障碍没就绪时给两条**自助路**，只在真的缺的时候才露出来（平时这一块完全不存在）。
        //
        // ★ 2026-10-08 起**不再自动写回**了（见 `AccessibilityGrant` 里那段说明）：那次
        // `settings put` 必然招来 ColorOS 的反诈弹框，而用户手动补也一样会弹 ⇒ 自动补并不省事。
        // 所以改成把选择权交回用户，并给一个**下次不用开应用**的入口——状态栏磁贴。
        if (!a11yConnected) {
            val pills = mutableListOf<View>()
            // 「一键写回」只在**开关真的没了**（系统把名单清了）时给。
            // 开关还在、只是服务还没连上（重开应用后那一两秒就是这种状态）时不给：那种情况写回
            // 也帮不上忙，而且会让这颗药丸在启动瞬间闪一下又消失。
            if (!a11yEnabled && shizukuGranted) {
                pills +=
                    Ui.smallAction(this, "用 Shizuku 写回无障碍", emphasized = false) {
                        // 系统把开关清掉之后，应用自己**没有权限**再打开它（那是
                        // WRITE_SECURE_SETTINGS 保护的系统设置），但 Shizuku 的 shell 身份写得动。
                        val ok = AccessibilityGrant.restore(this)
                        Toast.makeText(
                            this,
                            if (ok) {
                                // 尾注**按系统分家**：那个「检测到…获取无障碍权限」的系统框只有 ColorOS 有
                                // （见 [AccessibilityGrant.restoreToastSuffix]）；别家只报「已写回」。
                                "已写回系统名单" + AccessibilityGrant.restoreToastSuffix(this)
                            } else {
                                "写回失败，请手动去无障碍设置里打开"
                            },
                            Toast.LENGTH_LONG,
                        ).show()
                        // 不用在这里等：服务连上时自己会回调（见 [a11yConnectionListener]）。
                    }
            }
            pills += Ui.smallAction(this, "添加状态栏磁贴", emphasized = false) { requestAddTile() }
            // 外面套一层横向容器（见 [Ui.actionRow]）：纵向 `addView` 的默认参数是**整宽**，
            // 不套的话药丸会被拉成一整条大按钮——用户说的「太显眼、占用了一大块」就是这个。
            permissionHintBox.addView(Ui.actionRow(this, *pills.toTypedArray()))
        }
    }

    /**
     * 让系统弹一次「把磁贴加到快捷设置？」。
     *
     * ★ 入口是 [StatusBarManager.requestAddTileService]（API 33+，本工程 `minSdk = 35` 所以必定可用）
     * ——**不是** `TileService.requestAddTileService`，那个方法不存在；结果码也在 `StatusBarManager` 上。
     * 这是**唯一**能主动弹添加磁贴确认的官方入口，比让用户自己去「编辑快捷开关」里翻好找得多。
     * 要求调用方在前台（我们在 [MainActivity] 里，满足）。
     *
     * ## 为什么要给这个入口（2026-10-08 用户要求「在授权时加一个添加状态栏磁贴」）
     *
     * 无障碍被系统清掉之后，**开机时会自动补一次**（`BootReceiver` →
     * [AccessibilityGrant.restoreIfMissing]，带 10 分钟冷却），但**补不回来的时候不少**：
     * 没装 / 没授权 Shizuku、用户自己关过功能、或那一次恰好落在冷却窗口里。
     * 于是「怎么把无障碍弄回来」成了高频动作 —— 磁贴就是给这些时候准备的**手动入口**：
     * 下拉通知栏点一下，走 [AccessibilityGrant.restore] 一键写回，不必先打开本应用。
     *
     * ⚠️ （2026-10-09 更正：这段原先写「我们已经**不再开机自动写回**」—— **是错的**，
     * `BootReceiver` 一直在调 `restoreIfMissing`，首页那句「本应用会自动补回」才是实情。
     * 别再照那句旧话去删开机自动补回。）
     *
     * ⚠️ **它不等于「无障碍保活」**：磁贴是**手动一键恢复**，并不能阻止 ColorOS 的反诈策略
     * 把无障碍关掉（那是直接改 `Settings.Secure`，与本应用进程活不活无关）。详见
     * `.workbuddy/memory/A11Y-GRANT.md`。
     */
    private fun requestAddTile() {
        val manager = getSystemService(StatusBarManager::class.java)
        if (manager == null) {
            DebugLog.warn("TILE_ADD_NO_SBM", "拿不到 StatusBarManager")
            toastTileManualHint()
            return
        }
        val component = ComponentName(this, FreeformTileService::class.java)
        val icon = Icon.createWithResource(this, R.mipmap.ic_launcher_round)
        runCatching {
            manager.requestAddTileService(
                component,
                FreeformTileService.TILE_LABEL,
                icon,
                mainExecutor,
            ) { result ->
                DebugLog.info("TILE_ADD_REQUEST", "result=$result")
                when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED,
                    -> Toast.makeText(this, "磁贴已就位，下拉通知栏就能点", Toast.LENGTH_SHORT).show()
                    else -> toastTileManualHint()
                }
            }
        }.onFailure {
            DebugLog.warn("TILE_ADD_REQUEST_FAILED", null, it)
            toastTileManualHint()
        }
    }

    /** 系统没让我们弹添加确认（用户拒绝 / 被拦截）时的兜底指引。 */
    private fun toastTileManualHint() {
        Toast.makeText(
            this,
            "没加上。可手动添加：下拉通知栏 → 编辑（铅笔）→ 找到「${FreeformTileService.TILE_LABEL}」拖进快捷开关",
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun toggleService() {
        if (OverlayGestureService.isRunning) {
            store.enabled = false
            OverlayGestureService.stop(this)
        } else {
            // 兜底：正常路径上这颗按钮在没授权时是**灰的、点不动**（见 [refreshStatus]），
            // 走不到这儿。真到了也只可能是什么都没给——那一行右侧本来就在闪「去授权」，
            // 上面还有「缺悬浮窗权限」的提示，这里不必再写一遍。
            if (!Settings.canDrawOverlays(this)) return
            store.enabled = true
            OverlayGestureService.start(this)
        }
        // 主路径已经是 [ServiceEvents] 的通知（服务 `onCreate` / `onDestroy` 各喊一声，界面立刻
        // 重刷）；这一拍留着当兜底，防通知恰好没到。
        mainHandler.postDelayed({ refreshStatus() }, 400L)
    }

    /**
     * 权限行里的文字尺寸（px）。
     *
     * 直接走 [Ui.sp]，和界面其它地方**同一把尺子**（dp 短边口径 + 大屏封顶，见
     * [CornerGeometry.designShortEdgePx]）——早先这里是独立的一份 `短边像素 / 400`，
     * 平板上会跟着放大 2.29 倍，行文字比标题还大。
     */
    private fun scaledSp(designSp: Float): Float = Ui.sp(this, designSp)

    private companion object {
        const val REQUEST_SHIZUKU = 200

        /** 「恢复设置」的文件选择器请求码（见 [doPickBackup] / [onActivityResult]）。 */
        const val REQUEST_RESTORE = 201

        /**
         * 恢复设置后重启服务的间隔（ms）。
         *
         * `OverlayGestureService.stop` 走 `stopSelf()`，是异步的（`onDestroy` 要收完浮层）。
         * 给 400ms 让旧实例先退干净，避免 `start` 撞上还在收尾的自己。
         */
        const val SERVICE_RESTART_GAP_MS = 400L

        /**
         * 改「外观」档位后，自检「系统到底重建了没有」的等待时间（ms）。
         *
         * 太短会在系统那次配置变更到达之前就抢先 `recreate()` —— 那就是**多重建一次、白闪一下**。
         * 700ms 足够 `setApplicationNightMode` 的一次 IPC + 配置派发 + Activity 重建走完；
         * 它只在「系统压根没重建」那条兜底路上等，正常路径用户感知不到这段延迟。
         */
        const val THEME_SETTLE_MS = 700L

        /**
         * 「图标」那一行**没有副标题**。
         *
         * 原来这里挂着 `ICON_SOURCE_DETAIL`（「跟随系统图标集 / 默认 / 第三方图标包」），
         * 2026-10-08 用户要求清掉应用内多余的描述文字时删了——那三类来源进 [IconSettingsActivity]
         * 就全看得到，挂在入口行上只是把子页的目录抄一遍。当前用的是哪一类写在**标题**里
         * （[updateIconSourceLabel]），这才是这一行真正要传达的信息。
         *
         * 顺带记一下命名的来历：中间那一类叫「默认」（取应用自带图标、再套本项目的圆形遮罩），
         * 不叫「系统默认图标」——后者会让人以为取的是系统那套图标集。用户 2026-10-08 拍板。
         */
        const val TAB_CALL = 0
        const val TAB_FEATURE = 1
        const val TAB_SETTINGS = 2

        /** `savedInstanceState` 里「当前停在哪一格」的键，见 [initialTab]。 */
        const val STATE_TAB = "main_tab"

        /** 底栏三格。图标见 `res/drawable/ic_tab_*.xml`，画成单色、由 [TabStrip] 上色。 */
        val TAB_ITEMS =
            listOf(
                TabItem("首页", R.drawable.ic_tab_home),
                TabItem("功能", R.drawable.ic_tab_tools),
                TabItem("设置", R.drawable.ic_tab_settings),
            )

        /** 切页入场时的起始缩放：只差一点点，够让翻页「有体积」，别让人看着像在抖。 */

        /**
         * **没有区块标题**的那一格，用这段留白把内容从大标题下拉下来（原来是标题自己占的高度）。
         * 每格内容都不到一屏，留白给宽一点，免得整块挤在标题下面（用户：「现在切分成 tab
         * 每页感觉很空」「可以适当拉大间距」）。
         *
         * ## ★ 现在只该有**首页**用它（2026-10-09 收敛）
         *
         * 顶部留白是有**唯一来源**的：第一个 [Ui.sectionTitle] 自带的 [Ui.SPACE_SECTION_TOP]。
         * 「功能」「设置」两格的第一个元素都是区块标题，所以它们**不需要**这段 spacer；
         * 只有首页（四行前提检查表，一个标题都不配）得自己补上同样的一份。
         *
         * 曾经三个值分别是 **0 / 30 / 60**：功能格在 10-08 加了小节标题之后这份 spacer
         * 没撤（叠加成 60），首页在 10-09 撤掉「状态 / 权限」两个标题之后又没补回来（归零）。
         * ⚠️ 它的值**直接绑到 [Ui.SPACE_SECTION_TOP]**（不是抄一个 30 过来）：三格顶部留白
         * 本就是这个值的两个出口，绑在一起才不会再各走各的。
         */
        const val TAB_TOP_GAP_DP = Ui.SPACE_SECTION_TOP

        /** 同一格内，卡片与卡片 / 卡片与主按钮之间的实缝。比全局的 [Ui.SPACE_CARD] 更宽——这几屏内容少。 */
        const val GROUP_GAP_DP = 26
    }
}
