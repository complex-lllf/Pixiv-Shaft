package ceui.lisa.fragments;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.viewbinding.ViewBinding;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

import ceui.lisa.R;

import java.util.UUID;

public abstract class BaseFragment<Layout extends ViewBinding> extends Fragment {

    protected View rootView;
    @NonNull protected Layout baseBind;
    protected String className = getClass().getSimpleName() + " ";

    protected int mLayoutID = -1;

    protected FragmentActivity mActivity;
    protected Context mContext;
    private boolean isVertical;
    protected boolean isInit;
    protected String uuid;

    public BaseFragment() {
        uuid = UUID.randomUUID().toString();
        Log.d(className, " newInstance " + uuid);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            mActivity = requireActivity();
            mContext = requireContext();

            Bundle bundle = getArguments();
            if (bundle != null) {
                initBundle(bundle);
            }

            Intent intent = mActivity.getIntent();
            if (intent != null) {
                Bundle activityBundle = intent.getExtras();
                if (activityBundle != null) {
                    initActivityBundle(activityBundle);
                }
            }

            initModel();

            // 获取屏幕方向
            if (getResources() != null) {
                int ori = getResources().getConfiguration().orientation;
                if (ori == Configuration.ORIENTATION_LANDSCAPE) {
                    isVertical = false;
                } else if (ori == Configuration.ORIENTATION_PORTRAIT) {
                    isVertical = true;
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        try {
            isInit = true;
            if (rootView != null) {
                if (baseBind == null) {
                    baseBind = bindView(rootView);
                }
                return rootView;
            }
            initLayout();

            if (mLayoutID != -1) {
                rootView = inflater.inflate(mLayoutID, container, false);
                baseBind = bindView(rootView);
                initView();
                initData();
                return rootView;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return super.onCreateView(inflater, container, savedInstanceState);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        try {
            rootView.setTag(uuid);
            if (isVertical) {
                vertical();
            } else {
                horizon();
            }
            applyToolbarInsets(mActivity, view);
            applyWatchListInsets(view);
            requestListFocus(view);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Wear OS：把焦点交给页面上第一个 {@link androidx.recyclerview.widget.RecyclerView}。
     *
     * <p>旋转表冠 / 表圈（rotary input）是走 {@code KeyEvent} / {@code MotionEvent.SCROLL}
     * 投递到「当前焦点 View」的，默认焦点常常落在根容器或者某个按钮上，结果表冠转了列表不动。
     * 列表拿到焦点后，RecyclerView 自己的 {@code onGenericMotionEvent} 与
     * {@code focusSearch} 就会把表冠位移翻译成滚动。
     *
     * <p>只在 onViewCreated 尝试一次、失败静默：列表可能是懒加载后才加进视图树的，
     * 那些页面由各自的 onListReady / 渲染器再调一次 {@link #requestListFocus(View)}。
     */
    public static void requestListFocus(@NonNull View root) {
        try {
            View list = findFirstRecyclerView(root);
            if (list == null) {
                return;
            }
            list.setFocusable(true);
            list.setFocusableInTouchMode(true);
            list.requestFocus();
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    /** Wear OS 列表安全带：上 44dp / 下 48dp，左右 0，且不裁切 padding 区，见 {@link #applyWatchListInsets(View)}。 */
    public static final int WATCH_LIST_PADDING_TOP_DP = 46;
    public static final int WATCH_LIST_PADDING_BOTTOM_DP = 46;

    /**
     * 给视图树里所有 {@link androidx.recyclerview.widget.RecyclerView} 套上圆屏安全带。
     *
     * <p>圆屏上下各是一段弧：列表如果从 y=0 铺到 y=H，首尾卡片一定被弧线切掉。
     * 留 44dp / 48dp 的上下 padding 让卡片停在屏幕中央的安全区，
     * 同时 {@code clipToPadding=false} 让内容可以滚进这块区域 —— 视觉上仍然铺满到物理边缘，
     * **不会出现矩形黑边**（这正是 {@code android.R.id.content} 不能加 inset 的原因）。
     *
     * <p>baseFragment 兜底处理非 FeedFragment 的列表（设置页、历史页、评论页等）；
     * 真正的瀑布流走 {@code :feeds} 的 {@code applyWatchListInsets}，在 onListReady 时再套一次。
     */
    public static void applyWatchListInsets(@NonNull View root) {
        android.content.res.Resources res = root.getResources();
        float density = res.getDisplayMetrics().density;
        int padTop = Math.round(WATCH_LIST_PADDING_TOP_DP * density);
        int padBottom = Math.round(WATCH_LIST_PADDING_BOTTOM_DP * density);
        applyWatchListInsetsRecursive(root, padTop, padBottom);
    }

    private static void applyWatchListInsetsRecursive(View view, int padTop, int padBottom) {
        if (view instanceof androidx.recyclerview.widget.RecyclerView) {
            androidx.recyclerview.widget.RecyclerView list =
                    (androidx.recyclerview.widget.RecyclerView) view;
            list.setClipToPadding(false);
            list.setPadding(0, padTop, 0, padBottom);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyWatchListInsetsRecursive(group.getChildAt(i), padTop, padBottom);
            }
        }
    }

    /** 深度优先找视图树里第一个 RecyclerView；没有就返回 null。 */
    @Nullable
    private static View findFirstRecyclerView(@Nullable View root) {
        if (root == null) {
            return null;
        }
        if (root instanceof androidx.recyclerview.widget.RecyclerView) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findFirstRecyclerView(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Shared with plain Fragments that use the settings toolbar layout. */
    public static void applyToolbarInsets(@NonNull FragmentActivity activity, @NonNull View root) {
        View toolbar = root.findViewById(R.id.toolbar);
        if (toolbar == null) {
            return;
        }
        // Wear OS：高度压到 34dp、左右各 42dp，让标题/菜单向表盘顶部圆弧中心收拢。
        ceui.lisa.activities.BaseActivity.applyWatchToolbar(toolbar);
        if (!toolbar.getFitsSystemWindows()) {
            return;
        }
        if (activity instanceof ceui.lisa.activities.BaseActivity
                && !((ceui.lisa.activities.BaseActivity<?>) activity).hideStatusBar()) {
            return;
        }
        ViewCompat.setOnApplyWindowInsetsListener(
                toolbar,
                (v, windowInsets) -> {
                    Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
                    v.setPadding(v.getPaddingLeft(), insets.top, v.getPaddingRight(), 0);
                    return WindowInsetsCompat.CONSUMED;
                });
    }

    /**
     * 把 {@link #mLayoutID} inflate 出来的根 View 绑成 baseBind，子类一行
     * {@code XxxBinding.bind(root)}。DataBinding 已移除，没有按 layout id 反查绑定类的通用路径了。
     */
    @NonNull
    protected abstract Layout bindView(@NonNull View root);

    protected abstract void initLayout();

    protected void initBundle(Bundle bundle) {}

    protected void initActivityBundle(Bundle bundle) {}

    protected void initView() {}

    protected void initData() {}

    public void horizon() {}

    public void vertical() {}

    public void finish() {
        if (mActivity != null) {
            mActivity.finish();
        }
    }

    public void initModel() {}

    protected long tryParseId(String str) {
        try {
            return Long.parseLong(str);
        } catch (Exception ex) {
            ex.printStackTrace();
        }
        return 0;
    }
}
