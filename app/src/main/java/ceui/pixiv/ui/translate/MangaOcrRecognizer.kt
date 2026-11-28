package ceui.pixiv.ui.translate

import android.content.Context
import android.graphics.Bitmap

/**
 * manga-ocr 重识别的**空壳**实现。
 *
 * <p>Wear OS 版本把端侧漫画翻译整条链路裁掉（见 `ceui.pixiv.wearos.WearOsConfig`），
 * 这里保留类与方法签名，不再持有 ONNX Runtime 会话：
 * `app/build.gradle` 去掉 `libs.onnxRuntime` 后 APK 里没有推理 runtime。
 *
 * <p>调用方（[MangaTranslateModels] / `MangaBatchTranslateCenter` 等）行为：
 * `loadModel` 什么都不做 → `isLoaded` 恒 false → 各自的「模型未就绪」分支直接生效，
 * `recognize()` 兜底返回空文本，不会抛 `IllegalStateException("Model not loaded")`。
 *
 * 原始实现（供参考，已移除）：manga-ocr encoder/decoder 两个 ORT session，
 * cropped bitmap → 归一化 → 视觉编码 → 自回归解码日文；置信度取每 token softmax 最大概率的几何平均。
 */
/**
 * manga-ocr 重识别结果。
 *
 * @property text 解码后的文字
 * @property confidence 每 token softmax 最大概率的几何平均(exp(平均 logP))。
 *   正经文本 0.6-0.95;模型在噪声 crop 上 hallucinate 通常 < 0.3
 */
data class OcrResult(val text: String, val confidence: Float)

/**
 * manga-ocr 会话。普通 class，进程内共用的那份由 [MangaTranslateModels] 持有。
 *
 * <p>Wear OS：**永不加载**，所有方法都是空实现。
 */
class MangaOcrRecognizer {

    /** Wear OS 裁剪后不会有会话，恒为 false。 */
    val isLoaded: Boolean get() = false

    /** 空实现：不解压模型、不创建 ONNX session。 */
    fun loadModel(context: Context, model: MangaOcrModel) {
        // Wear OS: 端侧推理已裁剪 —— no-op。
    }

    /** 空实现：没有会话可释放，直接报告「已释放」。 */
    fun release(): Boolean = true

    /**
     * 空实现：永远识别不出文字。
     *
     * <p>返回空字符串 + 0 置信度，调用方按「低置信度」跳过该区域，
     * 而不是像原来那样因为 session 为 null 抛异常。
     */
    suspend fun recognize(bitmap: Bitmap): OcrResult = OcrResult("", 0f)
}
