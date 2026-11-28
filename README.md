
<div align="center">

# Pixiv-Shaft · Wear OS

为三星 Galaxy Watch 4–7 深度适配的轻量化 [Pixiv-Shaft](https://github.com/CeuiLiSA/Pixiv-Shaft) 客户端（基于 `classic` 分支重构）。

</div>

---

## 核心改动

针对 1.4 英寸圆形表盘与 32 位手表硬件做了以下重构：

| 维度 | 原版（手机端） | Wear OS 版（本分支） |
| :--- | :--- | :--- |
| **屏幕适配** | 矩形布局，装在手表上四角会被圆弧裁切 | **全屏纯黑铺满**，取消生硬的矩形黑边内缩 |
| **操作导航** | 底部 5 标签栏 + 侧滑抽屉 | **沿表盘内弧贴边排布的圆形按钮**（顶弧 3 颗 / 底弧 4 颗），不遮挡中央画面 |
| **登录方式** | 网页 OAuth（手表端极易卡在人机验证） | **支持直接粘贴 Refresh Token 一键登录**（保留原版 OAuth 作为备选） |
| **功能体量** | 包含小说、漫画、特辑、FANBOX、端侧 AI 超分/补帧 | **仅保留核心插画浏览与以图搜图**，其余重型模块与权重彻底剥离 |
| **安装包体积** | ~70 MB | **约 18 MB**（Release 包，含双架构支持） |
| **CPU 架构** | 仅 64 位（`arm64-v8a`） | **原生支持 32 位 `armeabi-v7a`** + `arm64-v8a`（适配 Galaxy Watch 4–7） |

> **完整保留**：以图搜图、Refresh Token 登录、插画推荐、排行榜、搜索、红心收藏、关注画师，以及原生网络直连（SNI 绕过 / OkHttp 拦截器）。

---

## 下载与安装

1. 前往仓库的 **Actions** 页面，点开最新一条绿色构建记录，在底部 **Artifacts** 中下载 `Pixiv-Shaft-WearOS-release` 并解压。
2. 打开手表 **设置 → 开发者选项 → 无线调试**，通过 ADB 侧载安装：

```bash
adb connect <手表IP>:<端口>
adb install -r Pixiv-Shaft-WearOS-release.apk
```
包名隔离：Release 版包名为 ceui.pixiv.pshaft，Debug 版为 ceui.pixiv.cshaft，两者可共存。

平滑覆盖升级：本分支所有构建均使用同一把固定签名证书（wearos_fixed.jks），后续更新直接执行 adb install -r 覆盖即可，登录态与本地缓存均会保留。构建日志中的证书指纹如下（若遇指纹变更则需先卸载旧版）：

Plaintext
CN=WearOS, OU=Mod, O=WearOS, L=Local, ST=Local, C=CN
SHA-256: e5b3550505843afe400b5352bda7b5c6d200278d418734c0e5909ce87a91add6
免敲字快捷登录技巧
在登录页选择 Token 登录 时，无需在手表小键盘上逐字输入：

手机同步粘贴：在手机端复制 Refresh Token 后，直接长按手表输入框粘贴（依赖三星 Wearable 跨设备剪贴板同步）。

ADB 直接推送：连上 ADB 后执行一行命令即可将 Token 写入手表剪贴板：

Bash```
adb shell cmd clipboard set text "你的_Refresh_Token"
```
圆屏交互与省电优化
1. 沿表盘弧线排布的交互按钮
通过极坐标动态计算按钮轨道（orbit = R - 按钮半径 - 6dp），将操作键贴合表盘内圆弧排列，把中央视野完全留给插画，同时避开圆屏四角触摸盲区：

顶弧操作区：235° 搜索 · 270° 以图搜图 · 305° 菜单与设置

底弧导航区：126° 推荐 · 102° 排行榜 · 78° 搜索 · 54° 我的

防误触热区：按钮视觉直径 38dp（半透明磨砂底 + 微亮描边），实际点击热区扩展至 46dp × 46dp，符合 Wear OS 触控规范。

2. 表冠滚动与视觉舒适度
全局注入温和的 DPI 缩放（0.72x）与字号缩放（0.85x），兼顾小屏信息密度与手指点按准确率。

列表首尾自动留出 52dp 圆弧缓冲边距，支持旋转表圈 / 表冠直接驱动上下滚动。

3. 轻量化裁剪与续航控制
彻底瘦身：移除 ncnn、onnxruntime 及约 5.9 MB 本地模型权重；将 MMKV 回退至 1.3.9 版本以完整支持 32 位 armeabi-v7a 动态库；小说、漫画、评论区、动图合成及下载器均改为轻量级空占位（Stub），既防止报错又方便日后合并上游更新。

极致省电：全局锁定纯黑深色模式（AMOLED 像素不发光）；列表与预览强制加载 medium 中等画质以降低 Wi-Fi 吞吐功耗；Glide 启用 RGB_565 解码并将内存缓存严格限制在 16 MB 以内；移除所有桌面小组件、后台前台服务与启动期遥测上报。

自行编译
云端构建（GitHub Actions）
推送代码至 wearos-mod 分支时自动编译 Release 包（约 13 分钟）。

在 Actions 页面手动点击 Run workflow 时，可自由选择构建 release、debug 或 both。

本地构建
Bash```
./gradlew assembleGithubRelease   # 输出路径: app/build/outputs/apk/github/release/app-github-release.apk
```
(本地未配置证书时将自动使用 Android 默认调试签名；若需与云端保持一致的覆盖安装签名，将密钥放入 app/wearos_fixed.jks 并配置 KEY_STORE_PASSWORD、KEY_ALIAS、KEY_PASSWORD 环境变量即可。)

已知限制
详情页以图搜图：受限于本地缓存图片路径获取，详情页底部圆弧按钮暂提供「收藏 / 更多 / 返回」，以图搜图入口统一收拢在主界面顶弧正中（270°）与侧边抽屉中。

局部页面适配：部分次级弹窗与搜索页顶部筛选栏仍在持续收口圆弧内边距适配中。

致谢与声明
基于 CeuiLiSA/Pixiv-Shaft（classic 分支 4.9.11）修改，感谢原作者与所有贡献者的工作。

本项目沿用上游 LICENSE 开源协议；Pixiv 相关商标及作品版权归 pixiv Inc. 所有，本客户端与官方无任何隶属关系。

