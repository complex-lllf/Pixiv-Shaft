package ceui.lisa.utils;

import android.text.TextUtils;

import com.bumptech.glide.load.model.GlideUrl;


import ceui.pixiv.api.model.Illust;
import ceui.loxia.ImageUrls;
import ceui.pixiv.api.model.MetaPage;
import ceui.loxia.User;

import java.util.List;


public class GlideUtil {

    public static GlideUrl getMediumImg(Illust illustsBean) {
        ImageUrls urls = illustsBean.getImage_urls();
        return urls == null ? null : getUrl(urls.getMedium());
    }

    public static GlideUrl getUrl(String url) {
        // 空 URL 时返回 null,交给 Glide 的 .error()/.fallback() 兜底,而不是让 GlideUrl 构造抛
        // "Must not be null or empty"。精简/网页来源的 bean 缺头像 URL 时尤其会触发(issue #569)。
        if (TextUtils.isEmpty(url)) {
            return null;
        }
        return new GlideUrlChild((url));
    }

    /**
     * Wear OS 画质闸门：所有「大图」请求一律先取 {@code image_urls.medium}。
     *
     * <p>手表只有 1.4 英寸、约 450px 的屏，{@code large}/{@code original} 动辄几 MB，
     * 解码后还要再占一块 RGB_565 位图；走 Wi-Fi/蜂窝拉一张原图的电够拉十几张 medium，
     * 而肉眼在这块屏上分辨不出差别。medium 缺失时才逐级回退，保证弱网/精简 bean 不致空白。
     */
    private static GlideUrl firstNonEmpty(ImageUrls urls, String... orderedCandidates) {
        if (urls == null || orderedCandidates == null) {
            return null;
        }
        for (String candidate : orderedCandidates) {
            GlideUrl url = getUrl(candidate);
            if (url != null) {
                return url;
            }
        }
        return null;
    }

    public static GlideUrl getLargeImage(Illust illustsBean) {
        ImageUrls urls = illustsBean == null ? null : illustsBean.getImage_urls();
        return firstNonEmpty(urls, urls == null ? null : urls.getMedium(),
                urls == null ? null : urls.getLarge(),
                urls == null ? null : urls.getSquare_medium());
    }

    public static final String DEFAULT_HEAD_IMAGE = "https://s.pximg.net/common/images/no_profile.png";

    public static GlideUrl getHead(User user) {
        if (user == null) {
            return null;
        }

        ImageUrls urls = user.getProfile_image_urls();
        if (urls == null) {
            return null;
        }

        String image = urls.findMaxSizeUrl();
        return getUrl(image);
    }

    public static GlideUrl getSquare(Illust illustsBean) {
        ImageUrls urls = illustsBean.getImage_urls();
        return urls == null ? null : getUrl(urls.getSquare_medium());
    }

    public static GlideUrl getLargeImage(Illust illustsBean, int i) {
        if (illustsBean.getPage_count() == 1) {
            return getLargeImage(illustsBean);
        }
        // 精简/网页来源的多图 bean 没有 meta_pages,这里降级到封面,避免 .get(i) NPE(issue #569)。
        List<MetaPage> mp = illustsBean.getMeta_pages();
        if (mp == null || i < 0 || i >= mp.size()) {
            return getLargeImage(illustsBean);
        }
        MetaPage page = mp.get(i);
        ImageUrls urls = page == null ? null : page.getImage_urls();
        // Wear OS：详情翻页同样只要 medium，不回退到 large。
        GlideUrl pageUrl = firstNonEmpty(urls, urls == null ? null : urls.getMedium(),
                urls == null ? null : urls.getLarge());
        return pageUrl == null ? getLargeImage(illustsBean) : pageUrl;
    }

    /**
     * Wear OS：原图入口整体降级为 medium。
     *
     * <p>详情预览、大图拖动这类调用方都走这里，原实现会直接拿
     * {@code meta_single_page.original_image_url} / {@code meta_pages.original}——
     * 一张 4K 原图在手表上要下载数 MB、解码后占几十 MB 位图，是待机耗电和 OOM 的主要来源。
     * 现在统一回到 {@link #getLargeImage(Illust, int)}（内部已闸到 medium）。
     * 下载器另有自己的 URL 选择逻辑，不受这里影响。
     */
    public static GlideUrl getOriginalImage(Illust illustsBean, int i) {
        return getLargeImage(illustsBean, i);
    }
}
