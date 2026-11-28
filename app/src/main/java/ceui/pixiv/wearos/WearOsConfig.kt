package ceui.pixiv.wearos

/**
 * Wear OS 裁剪总闸。
 *
 * <p>手表版本的取舍只有一条：**能看，不能算**。圆形小屏 + 几百 mAh 电池上，端侧推理
 * （超分 / 抠图 / OCR / 补帧）、批量下载、局域网扫码迁移这些「重活」全都要砍掉；
 * 插画推荐、排行榜、搜索、我的（收藏 / 关注）、以图搜图这些浏览型功能原样保留。
 *
 * <p>被裁剪的模块并不删除类（删类会连带删掉几十个调用点，且后续合并上游时无法自动对齐），
 * 而是统一在各模块的**入口方法**里读这个常量并立刻返回空结果：
 *
 * - 业务逻辑依然在源码里，上游同步时能正常 merge；
 * - 运行时不加载模型、不建 Socket、不进下载队列，APK 里也不再有推理依赖；
 * - 调用方拿到的永远是「空 / 失败」态，各自的 error / 空态分支照旧显示。
 *
 * <p>用 `const val true` 而不是 `BuildConfig.DEBUG` 之类的运行时判断：Kotlin 编译期就把
 * 常量内联，R8 在 release 里连被裁掉的分支一起移除。
 */
object WearOsConfig {

    /** 端侧 AI（超分 / 抠图 / 漫画翻译 / RIFE 补帧 / 小说 AI 翻译）总开关。 */
    const val LOCAL_AI_ENABLED: Boolean = false

    /** 小说（Novels）与漫画翻页（Comic/Manga）模块。 */
    const val NOVEL_AND_COMIC_ENABLED: Boolean = false

    /** 特辑（Pixivision）、FANBOX、公开画单（Galleries）。 */
    const val EXTERNAL_CONTENT_ENABLED: Boolean = false

    /** 动图合成、批量/原图下载器（含 Aria2 推送）。 */
    const val DOWNLOAD_AND_UGOIRA_ENABLED: Boolean = false

    /** 扫码换机迁移（局域网 Socket）与评论区。 */
    const val TRANSFER_AND_COMMENTS_ENABLED: Boolean = false

    /** 桌面小组件（Manifest 中的 receiver 已移除，这里给代码层留同一口径）。 */
    const val WIDGETS_ENABLED: Boolean = false
}
