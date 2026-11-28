package ceui.lisa.activities;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.viewbinding.ViewBinding;
import androidx.fragment.app.FragmentActivity;
import ceui.lisa.R;
import ceui.lisa.interfaces.FeedBack;
import ceui.lisa.utils.Common;
import ceui.lisa.utils.Local;
import ceui.pixiv.banner.BannerHostOwner;
import ceui.pixiv.download.DownloadsRegistry;

import static android.provider.DocumentsContract.EXTRA_INITIAL_URI;


public abstract class BaseActivity<Layout extends ViewBinding> extends AppCompatActivity implements BannerHostOwner {

    protected Context mContext;
    protected FragmentActivity mActivity;
    protected int mLayoutID;
    protected Layout baseBind;
    protected String className = this.getClass().getSimpleName() + " ";

    /**
     * Wear OS 全局 UI 缩放。
     *
     * <p>表盘物理宽度只有 ~1.4 英寸（约 450px / 320dpi），按手机密度渲染出来的 16sp 正文、
     * 50dp 按钮、56dp 列表图在这块屏上会「只放得下一屏两个按钮」。这里把整窗 density 压到
     * 62%，字号再单独压到 85%，等于把所有 dp/sp 尺寸一次性等比缩小 —— 比重写几十个布局稳定，
     * 且新加的页面自动继承。
     *
     * <p>只动 {@code configuration} 的 densityDpi / fontScale，不改语言与其它属性；
     * 用 {@code createConfigurationContext} 而不调 {@code Resources.updateConfiguration}
     * （后者全局生效、会把其他进程/Activity 一起改掉，也会绕过 AppCompat 的 locale 包装）。
     */
    public static final float DENSITY_SCALE = 0.62f;
    public static final float FONT_SCALE = 0.85f;

    public static final int ASK_URI = 42;
    private FeedBack mFeedBack;
    @Nullable
    private SafGrantInterceptor mSafGrantInterceptor;

    /**
     * 把 MMKV 里持久化的 locale tag 转成 Configuration 包到 base context 上。
     * 这是「FragmentLogin 选完语言不 recreate、直接 startActivity 进下一页」也能正确显示语言的根。
     * AppCompat 自己的 per-app locale 持久化在 onboarding 那条路径上是空的（我们故意没调
     * setApplicationLocales 以避开 recreate），所以必须由这里兜底。
     *
     * <p>Wear OS 分支在此基础上再叠一层「手表尺寸」的密度/字号缩放，见 {@link #applyWatchUiScale}。
     */
    @Override
    protected void attachBaseContext(Context newBase) {
        Context localized = ceui.pixiv.i18n.AppLocales.INSTANCE.wrapWithSavedLocale(newBase);
        super.attachBaseContext(applyWatchUiScale(localized));
    }

    /** 见 {@link #DENSITY_SCALE}。失败就原样返回，绝不让缩放把 Activity 起崩。 */
    public static Context applyWatchUiScale(Context base) {
        try {
            android.content.res.Configuration config =
                    new android.content.res.Configuration(base.getResources().getConfiguration());
            int scaledDpi = Math.round(config.densityDpi * DENSITY_SCALE);
            // Android 只保证 120 以上密度可用；再低会算不出可用像素尺寸。
            config.densityDpi = Math.max(120, scaledDpi);
            config.fontScale = FONT_SCALE;
            return base.createConfigurationContext(config);
        } catch (Throwable t) {
            t.printStackTrace();
            return base;
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            updateTheme();

            mLayoutID = initLayout();

            mContext = this;
            mActivity = this;

            Intent intent = getIntent();
            if (intent != null) {
                Bundle bundle = intent.getExtras();
                if (bundle != null) {
                    initBundle(bundle);
                }
            }

            // 系统栏统一走 EdgeToEdge：非全屏 Activity 让顶部 AppBar/Toolbar 的
            // fitsSystemWindows + colorPrimary 背景吃掉状态栏区域；
            // 全屏 Activity 走默认透明 scrim，由页面自己用 WindowInsets 处理。
            // 不再调 setDecorFitsSystemWindows(true) —— 它和 EdgeToEdge 互斥，
            // 在部分 OEM (HarmonyOS / EMUI) 上会让状态栏退回主题透明色而下方填 windowBackground (issue #853)。
            //
            // 状态栏图标固定走 dark()（= 浅色/白色图标）：状态栏区始终压在 colorPrimary
            // 这条深色头栏上，跟系统的日夜没关系。用 auto() 会在系统浅色模式下把图标转成
            // 黑色，黑图标叠蓝头栏看不清（issue #926，迁 EdgeToEdge 前是 setStatusBarColor
            // 直接配白图标）。导航栏仍走 auto()——它的背景跟随日夜内容色，图标该自适应。
            if (hideStatusBar()) {
                EdgeToEdge.enable(this);
            } else {
                int primaryColor = Common.resolveThemeAttribute(mContext, androidx.appcompat.R.attr.colorPrimary);
                EdgeToEdge.enable(this,
                        SystemBarStyle.dark(primaryColor),
                        SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT));
            }
            try {
                // 仍走 setContentView(int)：按 content 容器 inflate，根布局的 layout_* 属性照常生效
                // （setContentView(View) 会把根的 LayoutParams 换成 MATCH_PARENT）。
                setContentView(mLayoutID);
                ViewGroup content = findViewById(android.R.id.content);
                baseBind = bindView(content.getChildAt(0));
            } catch (Exception ex) {
                ex.printStackTrace();
            }

            // Wear OS 圆屏：内容统一收进表盘内接矩形，纯黑底衬托 AMOLED。
            applyWatchFullBleed();
            applyToolbarInsets();
            initModel();
            initView();
            initData();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void initModel() {

    }

    protected void initBundle(Bundle bundle) {

    }

    protected abstract int initLayout();

    /** 把 {@link #initLayout()} 对应布局的根 View 绑成 baseBind，子类一行 {@code XxxBinding.bind(root)}。 */
    @NonNull
    protected abstract Layout bindView(@NonNull View root);

    protected abstract void initView();

    protected abstract void initData();

    public boolean hideStatusBar() {
        return false;
    }

    /**
     * Wear OS 全幅沉浸：**不加任何四周内边距**。
     *
     * <p>早期版本用「圆内接正方形」的思路给 {@code android.R.id.content} 加了
     * {@code width * 0.146} 的四边 padding，结果是把圆形表盘切成中间一个小方块：
     * 瀑布流两侧出现两道宽黑边，插画永远铺不到表盘边缘，圆屏的观感全毁。
     *
     * <p>现在反过来做：内容铺满整块屏幕（{@code padding = 0}、纯黑底、{@code clipToPadding=false}），
     * 靠**每个控件自己**收进内圈来避让圆弧 ——
     * 列表用 44dp/48dp 的上下 padding 让首尾卡片滚到屏幕中央，
     * Toolbar 用 42dp 左右内边距、底栏用 44dp 外边距向圆心聚拢，见
     * {@link #applyWatchToolbar(View)} 与 MainActivity 的底栏。
     *
     * <p>同时隐藏系统栏并保持 {@code BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE}：
     * 手表本来没有状态栏，个别 OEM 会在 DND / 低电量时插一条占用屏高的系统条。
     */
    protected void applyWatchFullBleed() {
        try {
            ViewGroup content = findViewById(android.R.id.content);
            if (content != null) {
                content.setBackgroundColor(Color.BLACK);
                content.setClipToPadding(false);
                content.setClipChildren(false);
                content.setPadding(0, 0, 0, 0);
            }
            WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            WindowInsetsControllerCompat controller =
                    WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
            if (controller != null) {
                controller.hide(WindowInsetsCompat.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    /** Toolbar 圆形收拢参数，见 {@link #applyWatchToolbar(View)}。 */
    public static final int WATCH_TOOLBAR_HEIGHT_DP = 34;
    public static final int WATCH_TOOLBAR_PADDING_H_DP = 42;

    /**
     * 顶部 Toolbar / 搜索栏向屏幕正上方的圆弧中心收拢。
     *
     * <p>表盘顶部是一条弧：贴边摆放的标题、返回箭头、菜单键会被弧线切掉一半。
     * 把高度压到 34dp、左右各留 42dp（约等于圆在 y≈顶部区域的内接宽度差），
     * 内容就全部落在弧线以内；宽度仍 match_parent，所以左右留白是「黑底」而不是「白块」。
     *
     * <p>不隐藏返回箭头：手表上唯一的返回手段就是它和系统手势，删了会有页面退不出去。
     */
    public static void applyWatchToolbar(@Nullable View toolbar) {
        if (toolbar == null) {
            return;
        }
        try {
            int heightPx = Math.round(WATCH_TOOLBAR_HEIGHT_DP
                    * toolbar.getResources().getDisplayMetrics().density);
            ViewGroup.LayoutParams lp = toolbar.getLayoutParams();
            if (lp != null) {
                lp.height = heightPx;
                toolbar.setLayoutParams(lp);
            }
            int padH = Math.round(WATCH_TOOLBAR_PADDING_H_DP
                    * toolbar.getResources().getDisplayMetrics().density);
            toolbar.setPadding(padH, 0, padH, 0);
            if (toolbar instanceof androidx.appcompat.widget.Toolbar) {
                androidx.appcompat.widget.Toolbar bar = (androidx.appcompat.widget.Toolbar) toolbar;
                // 表上纵向空间按 10dp 计：标题 + 副标题两行一定被裁，副标题一律去掉。
                bar.setSubtitle(null);
                bar.setMinimumHeight(heightPx);
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    private void applyToolbarInsets() {
        if (baseBind == null) {
            return;
        }
        View toolbar = baseBind.getRoot().findViewById(R.id.toolbar);
        if (toolbar == null || !toolbar.getFitsSystemWindows()) {
            applyWatchToolbar(toolbar);
            return;
        }
        applyWatchToolbar(toolbar);
        ViewCompat.setOnApplyWindowInsetsListener(toolbar, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), insets.top, v.getPaddingRight(), 0);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    public static void newInstance(Intent intent, Context context) {
        context.startActivity(intent);
    }

    public void gray(boolean gray) {
        if (gray) {
            Paint grayPaint = new Paint();
            ColorMatrix colorMatrix = new ColorMatrix();
            colorMatrix.setSaturation(0.0f);
            grayPaint.setColorFilter(new ColorMatrixColorFilter(colorMatrix));
            getWindow().getDecorView().setLayerType(View.LAYER_TYPE_HARDWARE, grayPaint);
        } else {
            Paint normalPaint = new Paint();
            getWindow().getDecorView().setLayerType(View.LAYER_TYPE_HARDWARE, normalPaint);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == ASK_URI) {
            if (resultCode != RESULT_OK || data == null) {
                return;
            }
            Uri treeUri = data.getData();
            if (treeUri == null) {
                return;
            }
            Common.showLog(className + "onActivityResult " + treeUri.toString());
            Shaft.sSettings.setRootPathUri(treeUri.toString());
            Local.setSettings(Shaft.sSettings);
            try {
                final int takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                mContext.getContentResolver().takePersistableUriPermission(treeUri, takeFlags);
            } catch (SecurityException ignored) {
                // 某些 OEM 给了 tree URI 但拒绝持久化授权，本次会话内仍可用，不卡死流程。
            }
            // 把存储重绑到新授权的 SAF 目录；之前 FragmentSettings 在 setFeedBack 里干这件事，
            // 但 Activity 被回收时回调丢失，落库不完整。抬到 Activity 层后保证一定执行。
            boolean intercepted = false;
            SafGrantInterceptor interceptor = mSafGrantInterceptor;
            if (interceptor != null) {
                try {
                    intercepted = interceptor.onSafGranted(treeUri);
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            }
            if (!intercepted) {
                try {
                    applyDefaultSafGrant(treeUri);
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            }
            Common.showToast(getString(R.string.saf_grant_success));
            doAfterGranted();
        }
    }

    /** 未被页面级拦截器接管时的默认 SAF 落库策略；拆成独立方法便于子类/单测观察。 */
    protected void applyDefaultSafGrant(@NonNull Uri treeUri) {
        DownloadsRegistry.rebindSafStorage(treeUri);
    }

    public void doAfterGranted() {
        if (mFeedBack != null) {
            mFeedBack.doSomething();
        }
    }

    public void setFeedBack(FeedBack feedBack) {
        mFeedBack = feedBack;
    }

    public interface SafGrantInterceptor {
        boolean onSafGranted(Uri treeUri);
    }

    public void setSafGrantInterceptor(@Nullable SafGrantInterceptor interceptor) {
        mSafGrantInterceptor = interceptor;
    }

    public void clearSafGrantInterceptor(@NonNull SafGrantInterceptor interceptor) {
        if (mSafGrantInterceptor == interceptor) {
            mSafGrantInterceptor = null;
        }
    }

    private void updateTheme() {
        AppThemeStyle.applyTo(this);
    }

    protected long tryParseId(String str) {
        try {
            return Long.parseLong(str);
        } catch (Exception ex) {
            ex.printStackTrace();
        }
        return 0;
    }

    /**
     * 唯一一处启动 SAF 目录选择器的入口。所有「设置 SAF 目录」按钮都汇到这里。
     *
     * vivo OriginOS / Funtouch 在非 debuggable apk 上会拦掉 implicit
     * {@link Intent#ACTION_OPEN_DOCUMENT_TREE},silently 把请求重定向到 app 自己的
     * LAUNCHER —— 用户体感就是点 SAF 后切到 MainActivity 重启,落到首启动语言选择页;
     * debug apk 不走这条管控所以正常。这里先 resolveActivity 找到 DocumentsUI 的
     * ComponentName,再 setComponent 把 intent 改成 explicit,vivo 才不会动它。
     */
    public static void launchSafTreePicker(Activity activity) {
        if (activity == null) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(() -> launchSafTreePicker(activity));
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && Shaft.sSettings != null
                && !TextUtils.isEmpty(Shaft.sSettings.getRootPathUri())) {
            try {
                intent.putExtra(EXTRA_INITIAL_URI,
                        Uri.parse(Shaft.sSettings.getRootPathUri()));
            } catch (Exception ignored) {
            }
        }
        ComponentName component = intent.resolveActivity(activity.getPackageManager());
        if (component == null) {
            Common.showToast(activity.getString(R.string.saf_no_file_picker), true);
            return;
        }
        intent.setComponent(component);
        try {
            activity.startActivityForResult(intent, ASK_URI);
        } catch (Exception e) {
            Common.showToast(activity.getString(R.string.saf_no_file_picker), true);
        }
    }
}
