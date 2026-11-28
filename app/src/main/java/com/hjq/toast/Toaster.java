package com.hjq.toast;

import android.app.Application;
import android.content.Context;

import ceui.lisa.activities.Shaft;
import ceui.pixiv.wearos.WatchToast;

/**
 * `com.hjq.toast.Toaster` 的**同名替换实现**（Wear OS 分支）。
 *
 * <h3>为什么要有这个类</h3>
 * 原库把 `android.widget.Toast.show()` 丢进自己的 Handler 延迟执行，而三星 Wear OS 上
 * `Toast.show()` 会抛 {@code RuntimeException: setView must have been called} ——
 * 崩在没有应用栈的回调里，调用处的 try/catch 拦不住，日志里只剩 `xh.k.run`。
 *
 * <p>与其把全仓 153 个 `Toaster.show*` 调用点逐个改成别的 API（改动面大、以后合并上游还要再改一遍），
 * 不如**保留这个公开类名与方法签名**，内部整体改成自绘浮层
 * （[WatchToast]）。这样：
 * <ul>
 *   <li>153 个调用点一行都不用改，`import com.hjq.toast.Toaster` 继续有效；</li>
 *   <li>真正的 toaster 库已经从 `app/build.gradle` 移除，不再有任何 `android.widget.Toast` 调用；</li>
 *   <li>以后上游改回原库时，删掉本文件并恢复依赖即可。</li>
 * </ul>
 *
 * <p>方法签名按调用点实际用到的形状提供：`show/showShort/showLong` 各有
 * `CharSequence`、`@StringRes int`、泛型三个重载，外加 `init/setGravity/cancel`。
 */
public final class Toaster {

    private Toaster() {
    }

    /** 兼容原库初始化；本实现不需要任何初始化。 */
    public static void init(Application application) {
    }

    public static void init(Application application, Object style) {
    }

    /** 兼容原库的悬浮位置设置；本实现固定贴底居中，见 WatchToast。 */
    public static void setGravity(int gravity, int xOffset, int yOffset) {
    }

    public static void cancel() {
        WatchToast.INSTANCE.cancel();
    }

    // ── show ────────────────────────────────────────────────────────────

    public static void show(CharSequence text) {
        WatchToast.INSTANCE.show(context(), text, false);
    }

    public static void show(int resId) {
        WatchToast.INSTANCE.show(context(), resolve(resId), false);
    }

    public static <T> void show(T text) {
        WatchToast.INSTANCE.show(context(), stringify(text), false);
    }

    // ── showShort ───────────────────────────────────────────────────────

    public static void showShort(CharSequence text) {
        WatchToast.INSTANCE.show(context(), text, false);
    }

    public static void showShort(int resId) {
        WatchToast.INSTANCE.show(context(), resolve(resId), false);
    }

    public static <T> void showShort(T text) {
        WatchToast.INSTANCE.show(context(), stringify(text), false);
    }

    // ── showLong ────────────────────────────────────────────────────────

    public static void showLong(CharSequence text) {
        WatchToast.INSTANCE.show(context(), text, true);
    }

    public static void showLong(int resId) {
        WatchToast.INSTANCE.show(context(), resolve(resId), true);
    }

    public static <T> void showLong(T text) {
        WatchToast.INSTANCE.show(context(), stringify(text), true);
    }

    // ── 内部 ────────────────────────────────────────────────────────────

    private static Context context() {
        return Shaft.getContext();
    }

    private static CharSequence resolve(int resId) {
        Context context = context();
        return context == null ? null : context.getString(resId);
    }

    private static CharSequence stringify(Object text) {
        return text == null ? null : String.valueOf(text);
    }
}
