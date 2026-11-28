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
