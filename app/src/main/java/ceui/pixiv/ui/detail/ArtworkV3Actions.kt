package ceui.pixiv.ui.detail

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import ceui.lisa.R
import ceui.lisa.activities.BaseActivity
import ceui.lisa.activities.Shaft
import ceui.lisa.activities.TemplateActivity
import ceui.lisa.download.IllustDownload
import ceui.lisa.utils.Common
import ceui.lisa.utils.Dev
import ceui.lisa.utils.Params
import ceui.lisa.utils.PixivOperate
import ceui.lisa.utils.ShareIllust
import ceui.pixiv.api.model.Illust
import ceui.pixiv.cache.ObjectPool
import ceui.pixiv.download.DownloadRecordStateSource
import ceui.pixiv.snapshot.showSnapshotCreateDialog
import ceui.pixiv.ui.bookmark.SelectTagBottomSheet
import ceui.pixiv.ui.bulk.UgoiraEngine
import ceui.pixiv.ui.detail.frames.openUgoiraFrames
import ceui.pixiv.ui.interpolate.RifeInterpolator
import ceui.pixiv.ui.interpolate.RifePrefs
import ceui.pixiv.ui.muted.MuteTagSheet
import ceui.pixiv.ui.navigation.TemplateRoute
import ceui.pixiv.ui.share.saveArtworkPoster
import ceui.pixiv.ui.share.shareFirstImage
import ceui.pixiv.ui.upscale.IllustAiHelper
import ceui.pixiv.ui.upscale.IllustAiStore
import ceui.pixiv.ui.upscale.UpscaleStatus
import ceui.pixiv.ui.upscale.ModelPickerDialog
import ceui.pixiv.ui.upscale.RembgModelPickerDialog
import ceui.pixiv.utils.playToggleHaptic
import ceui.pixiv.utils.setOnClick
import ceui.pixiv.ui.filter.openImageFilter
import ceui.pixiv.utils.toTagsBeans
import ceui.pixiv.wallpaper.WallpaperSetter
import ceui.pixiv.witstudio.dialog.WitDialog
import ceui.pixiv.witstudio.widget.WitLiquidGlassLayout
import ceui.pixiv.witstudio.widget.WitLiquidGlassMenu
import ceui.pixiv.witstudio.widget.WitLiquidGlassView
import kotlinx.coroutines.launch
import timber.log.Timber
/** 详情页圆弧按钮层的 view tag，避免重复安装。 */
private const val WATCH_ARC_TAG = "wearos_arc_actions"

/**
 * 详情页的作品操作入口:悬浮胶囊上的下载 / 收藏(单击与长按)、下载完成后刷新胶囊、右上角更多菜单。
 *
 * 只管「点了做什么」;胶囊的着色、位置、显隐归 [V3FabBarController] 与宿主。快照模式不建本类
 * (快照只读,胶囊点击由宿主统一 toast)。一个视图生命周期一个实例。
 *
 * @param currentPageIndex 页码浮标当前指着的页(0 基,不在场时为 -1),海报按它取图。
 * @param aiHelper 宿主随视图持有的 AI 助手,菜单点到时现取。
 */
internal class ArtworkV3Actions(
    private val fragment: Fragment,
    private val illustId: Long,
    private val viewModel: ArtworkV3ViewModel,
    private val fabBar: V3FabBarController,
    private val currentPageIndex: () -> Int,
    private val aiHelper: () -> IllustAiHelper?,
    private val onOpenComicReader: () -> Unit,
    private val onForceOriginal: () -> Unit,
    private val requestRifeModelDownload: () -> Unit,
) {
    private val context: Context
        get() = fragment.requireContext()

    private var activeMoreMenu: WitLiquidGlassMenu? = null

    private fun currentIllust(): Illust? = ObjectPool.get<Illust>(illustId).value

    fun refreshMoreMenuToggles() {
        activeMoreMenu?.refreshToggles()
    }

    fun dismissMoreMenu(animated: Boolean = false) {
        activeMoreMenu?.dismiss(animated)
        activeMoreMenu = null
    }

    /** 下载 / 收藏按钮的单击与长按,以及下载完成广播。 */
    fun bindFabBar() {
        // Wear OS：整条悬浮胶囊贴死 3 点钟边缘，有一半在物理屏幕之外（实机截图里那颗白心）。
        // 圆屏上正确做法是沿内壁圆弧摆按钮（见 ceui.pixiv.wearos.CircularArcEdgeLayout），
        // 这里先把它整块收掉，避免「看得见点不到」的死按钮。
        fabBar.binding.root.visibility = android.view.View.GONE
        installWatchArcActions()

        // Wear OS：下载 FAB 整块隐藏（下载器已裁剪，见 WearOsConfig.DOWNLOAD_AND_UGOIRA_ENABLED）。
        // 隐藏而不是留死按钮：表上误触一个永远转圈的下载键比看不到它更糟。
        if (ceui.pixiv.wearos.WearOsConfig.DOWNLOAD_AND_UGOIRA_ENABLED.not()) {
            fabBar.binding.fabDownloadContainer.visibility = android.view.View.GONE
        }
        bindDownload()
        bindDownloadFinishReceiver()
        bindBookmark()
    }

    /**
     * Wear OS：详情页外圈改为**完整的 4 等分圆环扇区**（每块 90°）。
     *
     * <p>圆心角对齐屏幕正方向，四块分别落在 12:00 / 03:00 / 06:00 / 09:00，
     * 中央 `R - 34dp` 的圆区整块留给插画（内圆触摸完全透传，双指缩放照常）。
     *
     * <ul>
     *   <li>12:00：作品详情 —— 弹出 Material 3 圆角信息卡（标题 / 画师 / 标签）</li>
     *   <li>03:00：关注 / 取消关注画师 —— 走既有的 PixivOperate 关注逻辑</li>
     *   <li>06:00：红心收藏 —— 复用被隐藏的 FAB 点击逻辑，收藏态仍是同一份状态源</li>
     *   <li>09:00：返回上一页</li>
     * </ul>
     *
     * <p>同时把旧版贴角控件收掉：顶栏与右上角（1 点钟方向）那一排分享/折叠胶囊。
     * 挂在 Fragment 自己的 View 上，页面销毁时整层跟着走。
     */
    private fun installWatchArcActions() {
        try {
            val root = fragment.requireView() as? android.view.ViewGroup ?: return
            // 旧版贴角控件：顶栏 + 右上角分享/折叠胶囊（1 点钟方向，实机被圆弧切一半）
            root.findViewById<android.view.View>(R.id.top_end_pill_row)?.visibility =
                android.view.View.GONE
            root.findViewById<android.view.View>(R.id.toolbar)?.visibility =
                android.view.View.GONE
            if (root.findViewWithTag<android.view.View>(WATCH_ARC_TAG) != null) return

            val arc = ceui.pixiv.wearos.AnnularSectorRingView(fragment.requireContext())
            arc.tag = WATCH_ARC_TAG
            root.addView(
                arc,
                android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            // 4 等分：第 0 项自动居中于 12 点，顺时针依次 03:00 / 06:00 / 09:00
            arc.addItem(R.drawable.ic_collections_black_24dp, "详情") { showWatchInfoDialog() }
            arc.addItem(R.drawable.ic_setcat_person, "关注") { toggleFollowArtist() }
            arc.addItem(R.drawable.ic_like_heart_fill, "收藏") {
                fabBar.binding.fabBookmark.performClick()
            }
            arc.addItem(R.drawable.ic_more_vert_black_24dp, "返回") {
                fragment.requireActivity().onBackPressedDispatcher.onBackPressed()
            }
            arc.setSelectedIndex(2)
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    /** 03:00 扇区：关注 / 取关当前作品作者。 */
    private fun toggleFollowArtist() {
        val illust = currentIllust() ?: return
        val user = illust.user ?: return
        if (user.is_followed == true) {
            PixivOperate.postUnFollowUser(user.id)
        } else {
            PixivOperate.postFollowUser(user.id, Params.TYPE_PUBLIC)
        }
    }

    /**
     * 12:00 扇区：Material 3 圆角信息卡。
     *
     * <p>宽度取屏宽 74%（圆屏内圆的安全弦长），20dp 圆角、#1E1F22 面片、纯黑外圈，
     * 内容只有三行：标题 / 画师 / 前 8 个标签。
     */
    private fun showWatchInfoDialog() {
        val illust = currentIllust() ?: return
        val ctx = fragment.requireContext()
        val density = ctx.resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val column = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        column.addView(android.widget.TextView(ctx).apply {
            text = illust.title.orEmpty()
            setTextColor(0xFFE3E3E3.toInt())
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        column.addView(android.widget.TextView(ctx).apply {
            text = illust.user?.name.orEmpty()
            setTextColor(0xFFC4C7C5.toInt())
            textSize = 11f
            setPadding(0, (6 * density).toInt(), 0, 0)
        })
        val tagText = illust.tags
            ?.mapNotNull { it?.name }
            ?.take(8)
            ?.joinToString("  ") { "#$it" }
            .orEmpty()
        column.addView(android.widget.TextView(ctx).apply {
            text = tagText
            setTextColor(0xFFD0BCFF.toInt())
            textSize = 10f
            setPadding(0, (6 * density).toInt(), 0, 0)
        })

        val dialog = android.app.Dialog(ctx)
        dialog.setContentView(column)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 20 * density
                setColor(0xFF1E1F22.toInt())
            })
            w.setLayout(
                (ctx.resources.displayMetrics.widthPixels * 0.74f).toInt(),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        dialog.show()
    }

    private fun bindDownload() {
        fabBar.binding.fabDownloadContainer.setOnClick {
            // 下载 FAB 的两条 bean 缺失早退(这里 + ViewModel.triggerDownload)会让点击彻底
            // 无声无息 —— issue #1105「点了下载什么都没发生」就是这个形态。经典详情页
            // (FragmentIllust.setupDownloadButton)一直有这条点击日志，V3 侧补齐，好让
            // 「点击没到」和「点击到了但入队被丢」在日志里分得开。
            val illust = currentIllust() ?: run {
                Timber.tag(DownloadRecordStateSource.LOG_TAG)
                    .w("click dropped illustId=%d reason=bean_missing", illustId)
                return@setOnClick
            }
            val currentDownloadState = viewModel.downloadFabState.value
            if (currentDownloadState is DownloadFab.Paused || currentDownloadState is DownloadFab.Resume) {
                Timber.tag(DownloadRecordStateSource.LOG_TAG).d("click resume paused download illustId=%d", illustId)
                viewModel.resumeDownload()
            } else {
                Timber.tag(DownloadRecordStateSource.LOG_TAG).d(
                    "click illustId=%d pages=%d resolution=%s",
                    illustId, illust.page_count, IllustDownload.defaultImageResolution(),
                )
                viewModel.triggerDownload(fragment.requireActivity() as? BaseActivity<*>)
                if (Shaft.sSettings.isAutoPostLikeWhenDownload && !illust.isBookmarked) {
                    fabBar.setBookmarked(true)
                    PixivOperate.postLikeDefaultStarType(illust)
                }
            }
        }
        fabBar.binding.fabDownloadContainer.setOnLongClickListener {
            val illust = currentIllust() ?: return@setOnLongClickListener true
            val baseAct = fragment.requireActivity() as? BaseActivity<*>
            val resNames =
                arrayOf(
                    context.getString(R.string.resolution_original),
                    context.getString(R.string.resolution_large),
                    context.getString(R.string.resolution_medium),
                    context.getString(R.string.resolution_square_medium),
                )
            val resValues =
                arrayOf(
                    Params.IMAGE_RESOLUTION_ORIGINAL,
                    Params.IMAGE_RESOLUTION_LARGE,
                    Params.IMAGE_RESOLUTION_MEDIUM,
                    Params.IMAGE_RESOLUTION_SQUARE_MEDIUM,
                )
            WitDialog.MenuDialogBuilder(context)
                .addItems(resNames) { dialog, which ->
                    if (illust.page_count == 1) {
                        IllustDownload.downloadIllustFirstPageWithResolution(
                            illust,
                            resValues[which],
                            baseAct,
                        )
                    } else {
                        IllustDownload.downloadIllustAllPagesWithResolution(
                            illust,
                            resValues[which],
                            baseAct,
                        )
                    }
                    viewModel.refreshDownloadFab()
                    dialog.dismiss()
                }
                .show()
            true
        }
    }

    /** Manager 下载完成广播 → 刷新 FAB(轮询期间不干扰)。注册随视图生命周期。 */
    private fun bindDownloadFinishReceiver() {
        val owner = fragment.viewLifecycleOwner
        val downloadFinishReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    // ViewPager 的前后缓存页也注册了 receiver，但它们仅 STARTED；只让当前 RESUMED
                    // 页面查下载状态，避免一次完成广播唤醒三页 DB 探测。
                    if (
                        owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            !viewModel.isPollingProgress
                    ) {
                        viewModel.refreshDownloadFab()
                    }
                }
            }
        LocalBroadcastManager.getInstance(context)
            .registerReceiver(
                downloadFinishReceiver,
                IntentFilter(Params.DOWNLOAD_FINISH),
            )
        owner.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    LocalBroadcastManager.getInstance(context)
                        .unregisterReceiver(downloadFinishReceiver)
                }
            }
        )
    }

    private fun bindBookmark() {
        fabBar.binding.fabBookmark.setOnClick {
            val illust = currentIllust() ?: return@setOnClick
            val willBookmark = !illust.isBookmarked
            // 乐观着色与权威渲染(isBookmarked observer)同走 controller,取同一个内容色,
            // 避免取消收藏当帧闪一帧错色(详见 V3FabBarController.setBookmarked)。
            fabBar.setBookmarked(willBookmark)
            playToggleHaptic(it, willBookmark)
            PixivOperate.postLikeDefaultStarType(illust)
            if (willBookmark && Shaft.sSettings.isAutoDownloadAfterStar) {
                // 同样尊重「默认下载分辨率」。刻意**不**带 activity:收藏是个轻动作,不该顺手
                // 弹出 SAF 重选目录的对话框;闸门留给用户主动点下载 FAB 那条路径。
                IllustDownload.downloadIllustAllPagesWithResolution(
                    illust,
                    IllustDownload.defaultImageResolution(),
                )
            }
        }

        fabBar.binding.fabBookmark.setOnLongClickListener {
            val illust = currentIllust() ?: return@setOnLongClickListener true
            SelectTagBottomSheet.show(
                fragment,
                illust.id,
                Params.TYPE_ILLUST,
                illust.tagNames.toTypedArray(),
            )
            true
        }
    }

    fun showMoreMenu(
        glassHost: WitLiquidGlassLayout? = null,
        anchor: View? = null,
        tone: WitLiquidGlassView.Tone = WitLiquidGlassView.Tone.THEME,
    ) {
        val illust = currentIllust() ?: return
        if (illust.isGif() && RifePrefs.isEnabled() && !RifeInterpolator.isAvailable(context)) {
            RifePrefs.setEnabled(false)
            UgoiraEngine.invalidateAll()
        }
        val itemsBlock: (
            addItem: (String, Int, () -> Unit) -> Unit,
            addSwitch: (String, Int, () -> Boolean, (Boolean) -> Unit) -> Unit,
            addSubmenu: (String, Int, ((String, Int, () -> Unit) -> Unit) -> Unit) -> Unit,
            addDivider: () -> Unit,
        ) -> Unit = { item, switchItem, submenu, divider ->
            // Wear OS：动图帧序列 / RIFE 补帧入口整组移除（帧合成已裁剪，只留静态封面）。
            if (illust.isGif() && ceui.pixiv.wearos.WearOsConfig.DOWNLOAD_AND_UGOIRA_ENABLED) {
                item(context.getString(R.string.ugoira_frames_menu), R.drawable.ic_ugoira_frames_24) {
                    openUgoiraFrames(context, illust)
                }
                switchItem(
                    context.getString(R.string.ugoira_rife_enable),
                    R.drawable.baseline_auto_awesome_24,
                    { RifePrefs.isEnabled() },
                    { enabled ->
                        if (enabled && !RifeInterpolator.isAvailable(context)) {
                            requestRifeModelDownload()
                        } else {
                            RifePrefs.setEnabled(enabled)
                            UgoiraEngine.invalidateAll()
                            Common.showToast(context.getString(R.string.string_428))
                        }
                    },
                )
                divider()
            }
            // Wear OS：漫画阅读器入口移除（漫画翻页模块已裁剪）。
            if (!illust.isGif() && illust.page_count == 1
                    && ceui.pixiv.wearos.WearOsConfig.NOVEL_AND_COMIC_ENABLED) {
                item(context.getString(R.string.comic_reader_enter_illust), R.drawable.ic_baseline_menu_book_24) {
                    onOpenComicReader()
                }
                divider()
            }
            submenu("${context.getString(R.string.share)}…", R.drawable.ic_share_black_24dp) { subItem ->
                subItem(context.getString(R.string.webview_handler_share), R.drawable.ic_share_black_24dp) {
                    object : ShareIllust(context, illust) {
                        override fun onPrepare() {}
                    }.execute()
                }
                subItem(context.getString(R.string.menu_copy_link), R.drawable.ic_baseline_launch_24) {
                    Common.copy(context, ShareIllust.URL_Head + illust.id)
                }
                subItem(context.getString(R.string.string_454), R.drawable.ic_share_black_24dp) {
                    fragment.shareFirstImage(illust)
                }
            }
            item(context.getString(R.string.artwork_poster_save), R.drawable.ic_setcat_photo) {
                // 多图作品按右上角页码浮标当前指向的那一页生成；已经滑进简介区时回退首图。
                fragment.saveArtworkPoster(illust, currentPageIndex().coerceAtLeast(0))
            }
            item(context.getString(R.string.snapshot_create), R.drawable.ic_snapshot_24) {
                fragment.showSnapshotCreateDialog(illust)
            }
            item(context.getString(R.string.artlist_add), R.drawable.ic_collections_black_24dp) {
                ceui.pixiv.ui.artlist.ArtlistNavigation.add(context, illust)
            }
            if (Dev.showPlazaShareInArtwork) {
                item(
                    context.getString(R.string.plaza_share_illust_to_plaza),
                    R.drawable.ic_plaza_feed_24,
                ) {
                    val intent = Intent(context, TemplateActivity::class.java)
                    intent.putExtra(
                        TemplateActivity.EXTRA_FRAGMENT,
                        TemplateRoute.PLAZA_COMPOSE.key,
                    )
                    intent.putExtra(
                        ceui.pixiv.plaza.ui.PlazaComposeFragment.ARG_PREFILL_ILLUST_ID,
                        illust.id,
                    )
                    intent.putExtra(
                        ceui.pixiv.plaza.ui.PlazaComposeFragment.ARG_OBJECT_TYPE,
                        if (illust.type == "manga") "manga" else "illust",
                    )
                    fragment.startActivity(intent)
                }
            }
            if (!illust.isGif()) {
                divider()
                // issue #898 / #515:详情页直接设壁纸(首图),不必先进全屏看图页。动图 original 是 zip,跳过。
                item(
                    context.getString(R.string.string_set_wallpaper),
                    R.drawable.ic_baseline_wallpaper_24,
                ) {
                    fragment.viewLifecycleOwner.lifecycleScope.launch {
                        WallpaperSetter.setFromIllust(fragment.requireActivity(), illust, 0)
                    }
                }
                item(context.getString(R.string.string_0), R.drawable.ic_remove_red_eye_black_24dp) {
                    onForceOriginal()
                }
                // Wear OS：AI 超分 / AI 抠图两个菜单项整体移除 —— 端侧推理已裁剪，
                // 留着只会点开模型选择框再失败。
                if (ceui.pixiv.wearos.WearOsConfig.LOCAL_AI_ENABLED) {
                item(context.getString(R.string.string_ai_upscale), R.drawable.ic_upscale_add_photo) {
                    val pageIndex = currentPageIndex().coerceAtLeast(0)
                    val state = IllustAiStore.get(illust.id, pageIndex)
                    if (state?.hasUpscaleResult == true) {
                        Common.showToast(R.string.string_ai_upscale_already_completed)
                        return@item
                    }
                    if (state?.upscaleRunning == true || state?.upscaleStatus == UpscaleStatus.Queued) {
                        Common.showToast(R.string.string_ai_task_already_running)
                        return@item
                    }
                    ModelPickerDialog.pickOrUseDefault(fragment.childFragmentManager) { model ->
                        aiHelper()?.performUpscale(illust, model, pageIndex)
                    }
                }
                item(context.getString(R.string.string_ai_rembg), R.drawable.ic_baseline_filter_24) {
                    val pageIndex = currentPageIndex().coerceAtLeast(0)
                    val state = IllustAiStore.get(illust.id, pageIndex)
                    if (state?.hasRembgResult == true) {
                        Common.showToast(R.string.string_ai_rembg_already_completed)
                        return@item
                    }
                    if (state?.rembgRunning == true || state?.rembgStatus == UpscaleStatus.Queued) {
                        Common.showToast(R.string.string_ai_task_already_running)
                        return@item
                    }
                    RembgModelPickerDialog.pickOrUseDefault(fragment.childFragmentManager) { model ->
                        aiHelper()?.performRembg(illust, model, pageIndex)
                    }
                }
                }
                item(context.getString(R.string.image_filter), R.drawable.ic_photo_filter_24) {
                    // 多图作品按页码浮标当前指向的那一页；已经滑进简介区时回退首图（同海报）。
                    openImageFilter(context, illust, currentPageIndex().coerceAtLeast(0))
                }
            }
            divider()
            item(context.getString(R.string.string_1), R.drawable.ic_baseline_settings_24) {
                MuteTagSheet.show(fragment.childFragmentManager, illust.tags?.toTagsBeans(), illust.user)
            }
            item(context.getString(R.string.string_355), R.drawable.ic_visibility_off_black_24dp) {
                PixivOperate.muteIllust(illust)
            }
            item(context.getString(R.string.flag_post), R.drawable.ic_baseline_flag_24) {
                val intent = Intent(context, TemplateActivity::class.java)
                intent.putExtra(TemplateActivity.EXTRA_FRAGMENT, TemplateRoute.FLAG_REASON.key)
                intent.putExtra(ceui.pixiv.ui.flag.FlagDescFragment.FlagObjectIdKey, illust.id)
                intent.putExtra(
                    ceui.pixiv.ui.flag.FlagDescFragment.FlagObjectTypeKey,
                    ceui.lisa.models.ObjectSpec.POST,
                )
                fragment.startActivity(intent)
            }
        }

        if (glassHost != null && anchor != null) {
            var created: WitLiquidGlassMenu? = null
            created = WitLiquidGlassMenu.show(glassHost, anchor) {
                this.tone = tone
                this.borderless = true
                this.transparentBackground = true
                this.anchorIconRes = ceui.pixiv.witstudio.R.drawable.wit_ic_more_vert
                onDismiss = {
                    if (activeMoreMenu === created) activeMoreMenu = null
                }
                itemsBlock(
                    { label, icon, onClick -> item(label, icon, onClick = onClick) },
                    { label, icon, isChecked, onToggle -> switchItem(label, icon, isChecked, onToggle) },
                    { label, icon, subBlock ->
                        submenu(label, icon) {
                            subBlock { subLabel, _, subOnClick ->
                                item(subLabel, 0, onClick = subOnClick)
                            }
                        }
                    },
                    { divider() },
                )
            }
            if (created != null) activeMoreMenu = created
            return
        }

        fragment.showV3Menu {
            itemsBlock(
                { label, icon, onClick -> item(label, icon, onClick) },
                { label, icon, isChecked, onToggle -> switchItem(label, icon, isChecked, onToggle) },
                { _, _, subBlock ->
                    subBlock { subLabel, subIcon, subOnClick ->
                        item(subLabel, subIcon, subOnClick)
                    }
                },
                {},
            )
        }
    }
}
