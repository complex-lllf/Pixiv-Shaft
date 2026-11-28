package ceui.pixiv.ui.translate

import android.content.Context
import android.graphics.Bitmap

/**
 * comic-text-detector (dmMaze) 的**空壳**实现。
 *
 * <p>Wear OS 版本把整个端侧漫画翻译链路裁掉了（见 `ceui.pixiv.wearos.WearOsConfig`），
 * 这里保留类、数据类与方法签名，只是不再持有 ONNX Runtime 会话：
 *
 * - 依赖侧：`app/build.gradle` 里去掉 `libs.onnxRuntime` 后 APK 少掉整套推理 runtime；
 * - 调用侧：`MangaTranslateModels` / `MangaBatchTranslateCenter` 等仍按原签名调用，
 *   **拿到的是「检测不到任何文本框」的结果**，各自走 fallback / 空态分支，不会崩、不会空指针；
 * - 行为侧：不读模型文件、不建 session、不占内存、不烧 CPU。
 *
 * <p>上游同步时这一整个文件都是「我方桩」，冲突解法固定为「保留上游数据类 + 保留本桩类体」。
 *
 * 原始实现（供参考，已移除）：
 * YOLOv5-base + DBNet 两阶段，输入 [1,3,1024,1024] float32 RGB/255 letterbox，
 * 输出 `blk` raw anchors + 文本 mask；精度比 PaddleOCR 通用检测高一档且天然按气泡分组。
 */
data class DetectionBox(
    /** 原图坐标系下的中心 + 尺寸(已反 letterbox 还原) */
    val cx: Float,
    val cy: Float,
    val width: Float,
    val height: Float,
    val confidence: Float,
    val classId: Int, // 0=text(free), 1=balloon(bubble)
)

/**
 * Detect 一次的结果。
 *
 * @property boxes 文本/气泡 box 列表,原图坐标系
 * @property textMask 文本像素 mask,**坐标系跟传入 bitmap 一致**(同 width/height);
 *  null = 模型没暴露可识别的 mask 输出 / 解码失败,调用方应回退到 fallback 路径
 */
data class DetectionResult(
    val boxes: List<DetectionBox>,
    val textMask: TextMask?,
)

/**
 * 1-bit-per-pixel 文本 mask,packed 成 byte 数组:row-major,每字节 0 或 1。
 * 用 ByteArray 不用 BooleanArray 因为 JVM `BooleanArray` 也是 1 byte/element 没省,
 * ByteArray 显式表意 + 跟 [Bitmap.getPixels] 等 API 互操作更顺。
 */
data class TextMask(
    val width: Int,
    val height: Int,
    /** length = width * height,每个元素 0 或 1。 */
    val data: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is TextMask && other.width == width && other.height == height && other.data.contentEquals(data)
    override fun hashCode(): Int = (width * 31 + height) * 31 + data.contentHashCode()
}

/**
 * comic-text-detector 会话。普通 class,进程内共用的那份由 [MangaTranslateModels] 持有。
 *
 * <p>Wear OS：**永不加载**。三个方法都是空实现，`isLoaded` 恒为 false，
 * `detect()` 恒返回空结果（0 个 box、无 mask）。
 */
class ComicTextDetector {

    private companion object {
        /** 保留上游默认阈值常量，调用方传参与测试引用不受影响。 */
        private const val DEFAULT_CONF_THRESHOLD = 0.25f
        private const val DEFAULT_IOU_THRESHOLD = 0.45f
    }

    /** Wear OS 裁剪后不会有会话，恒为 false。 */
    val isLoaded: Boolean get() = false

    /** 空实现：不解压模型、不创建 ONNX session。 */
    fun loadModel(context: Context, model: ComicTextDetectorModel) {
        // Wear OS: 端侧推理已裁剪 —— no-op。
    }

    /** 空实现：没有会话可释放，直接报告「已释放」。 */
    fun release(): Boolean = true

    /**
     * 空实现：永远检测不到文本框。
     *
     * <p>返回 `boxes = []` + `textMask = null`，调用方的 fallback 路径（整页翻译 / 选区翻译）
     * 会照原逻辑接手；不会抛异常，也不需要 `CancellationException` 处理。
     */
    suspend fun detect(
        bitmap: Bitmap,
        confThreshold: Float = DEFAULT_CONF_THRESHOLD,
        iouThreshold: Float = DEFAULT_IOU_THRESHOLD,
    ): DetectionResult = DetectionResult(emptyList(), null)
}
