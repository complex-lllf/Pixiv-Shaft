<div align="center">

# Pixiv-Shaft · Wear OS 版

从 [CeuiLiSA/Pixiv-Shaft](https://github.com/CeuiLiSA/Pixiv-Shaft) `classic` 分支拉出的**手表专用裁剪分支**（`wearos-mod`）。
只做一件事：把「看插画」这件事塞进一块 1.4 英寸的圆形 AMOLED 里，并且**能用表冠滚、能用手指点到**。

</div>

---

## 这个版本是什么

不是上游的「换皮主题」，而是一次**功能取舍 + 交互重写**：

| 维度 | 手机版（上游） | 本分支（Wear OS） |
|---|---|---|
| 屏幕 | 矩形，任意尺寸 | 圆形表盘，全幅铺满，**不做矩形黑边内缩** |
| 导航 | 底部 5 tab + 抽屉 | **沿表盘内壁圆弧贴边的圆按钮**（顶部 3 颗 / 底部 4 颗） |
| 登录 | 浏览器 OAuth | **粘贴 Refresh Token 一键登录**（OAuth 保留为兜底） |
| 端侧 AI | 超分 / 抠图 / 漫画翻译 / RIFE / 小说 AI 翻译 | 全部裁剪为空函数占位，**推理 runtime 与模型权重已从 APK 移除** |
| 内容 | 插画 + 小说 + 漫画 + 特辑 + FANBOX + 画单 | 只保留**插画浏览**（推荐 / 排行榜 / 搜索 / 我的） |
| 下载 | 批量 / 原图 / Aria2 NAS | 全部 stub，详情页不显示下载与动图播放入口 |
| 动图 | 解压 + 帧合成 + 补帧播放 | **只显示静态封面** |
| 体积 | ~70 MB | **约 18 MB（release，含双 ABI）** |
| ABI | arm64-v8a | **armeabi-v7a + arm64-v8a**（Galaxy Watch 4~7 是 32 位用户空间） |

**保留的底线功能**：以图搜图、Refresh Token 登录、插画推荐、排行榜、搜索、我的（红心收藏 / 关注画师）、
网络直连（SNI 绕过 / OkHttp 拦截器 / 证书校验）—— 这些一行都没有被裁。

## 安装

CI 每次构建都会产出两个 artifact（`Actions` → 选一次 run → 底部 `Artifacts`）：

- `Pixiv-Shaft-WearOS-release` —— R8 收缩后的发布包，**日常装机用这个**
- `Pixiv-Shaft-WearOS` —— debug 包，仅手动触发 `build_type=debug` 时产出

```bash
# 首次安装（或从其它签名的包切过来）
adb install -r Pixiv-Shaft-WearOS-release.apk
```

包名：release `ceui.pixiv.pshaft`、debug `ceui.pixiv.cshaft`（两个可以共存）。

### 覆盖升级不丢登录态

从某个版本起，本分支固定用**同一把签名证书**（`wearos_fixed.jks`）签所有包，
因此后续版本可以 `adb install -r` 直接覆盖，登录态 / 设置 / 缓存都保留。
CI 每次都会把实际签进 APK 的证书指纹打到日志与 Job Summary：

```
V2 Signer: certificate DN: CN=WearOS, OU=Mod, O=WearOS, L=Local, ST=Local, C=CN
V2 Signer: certificate SHA-256 digest: e5b3550505843afe400b5352bda7b5c6d200278d418734c0e5909ce87a91add6
```

如果某次构建的指纹和上面**不一致**，说明签名材料没注入成功，那个包不要用来升级（先卸载再装）。

## 构建

### 云端（推荐）

`.github/workflows/build_wearos.yml`：

- `push` 到 `wearos-mod` → **只出 release**（单 flavor，约 13 分钟）
- 手动 `Run workflow`，可三选一：`release`（默认）/ `debug` / `both`

### 本地

```bash
./gradlew assembleGithubRelease      # 出 app/build/outputs/apk/github/release/app-github-release.apk
./gradlew assembleGithubDebug        # 调试包
```

本地没有 keystore 时会自动回退到 Android 默认 debug 签名（能装，但不能覆盖升级线上的包）：

```bash
# 想本地也复现固定签名，把证书放到 app/wearos_fixed.jks 并注入三个环境变量
export KEY_STORE_PASSWORD=wearos123456
export KEY_ALIAS=wearos_key
export KEY_PASSWORD=wearos123456
```

工具链版本**刻意不动**：Gradle 9.1.0 / AGP 9.0.1 / Kotlin 2.2.21（与上游 `classic` 一致），
只在 `pluginManagement` 里补了 `google()` / `mavenCentral()`，避免插件 marker 解析单点依赖 Plugin Portal。

## 圆屏 UI 是怎么做的

### 1. 全幅，不切方块

根容器 `android.R.id.content` **不设任何矩形内边距**，纯黑背景一直铺到表盘物理边缘。
背景与瀑布流是满屏的，避让圆弧的责任交给每个控件自己。

### 2. 沿内壁圆弧贴边的按钮

圆屏上「贴角」不只是难看，而是**点不到**：3 点钟位置的悬浮按钮有一半落在物理屏幕之外，
触摸事件根本不会命中；顶栏右上角的「更多」同理。

`ceui.pixiv.wearos.CircularArcEdgeLayout` 用极坐标摆按钮：

```
orbit    = R - 半个按钮 - 6dp
centerX  = R + orbit * cos(θ)
centerY  = R + orbit * sin(θ)      // 3 点钟 = 0°，6 点钟 = 90°，12 点钟 = 270°
```

按钮外缘因此恰好贴着内壁、不切角，中央整块留给插画：

| 位置 | 角度 | 功能 |
|---|---|---|
| 顶弧 | 235° | 搜索 |
| 顶弧 | 270° | 以图搜图 |
| 顶弧 | 305° | 抽屉 / 更多 |
| 底弧 | 126° | 推荐 |
| 底弧 | 102° | 排行榜 |
| 底弧 | 78° | 搜索 |
| 底弧 | 54° | 我的 |

按钮视觉直径 38dp（半透明磨砂圆底 `#B3181818` + 1dp 描边 `#33FFFFFF`），
**触控热区 46dp × 46dp**，满足 Wear OS 44dp 最小可点击面积。

### 3. 缩放与列表留白

- `BaseActivity.attachBaseContext` 把 `densityDpi` 压到 **0.72**、`fontScale` 压到 **0.85**：
  手表上按手机密度渲染，一屏只放得下两个按钮；压过头又会点不中，0.72 是实测的平衡点。
- 所有列表 `clipToPadding = false` + 上下各 **52dp** padding：内容可以滚进这块区域（视觉上仍然满屏），
  但首尾卡片会停在屏幕中央的安全区里，能看也能点。
- 列表与表冠：`RecyclerView.requestFocus()`，旋转表圈/表冠直接驱动滚动。

## 代码级裁剪清单

被裁剪的模块**没有删类**，而是在入口方法里读 `ceui.pixiv.wearos.WearOsConfig` 的常量并立刻返回空。
这样上游同步时能正常 merge，调用方也拿得到「空 / 失败」态去走自己的空态分支。

| 模块 | 处理 | 入口 |
|---|---|---|
| AI 超分 / 抠图 | `NcnnUpscaler.upscale` / `BackgroundRemover.removeBackground` → `null` | 详情页菜单已移除 |
| 漫画翻译 / 漫画 OCR | `ComicTextDetector` / `MangaOcrRecognizer` 重写为纯 stub；`MangaBatchTranslateCenter.start` → false | 设置页 AI 分类已移除 |
| 小说 AI 翻译 | `AiTranslator.translate/translateBatch` → 原样返回 | — |
| RIFE 补帧 | `isAvailable` → false，`interpolate` → null | 动图菜单已移除 |
| 小说 / 漫画 | 抽屉、发现页大卡、我的页、设置项入口全删 | — |
| 特辑 / FANBOX / pixiv comic | 同上，`PivisionRailFeedFragment` 不再创建 | — |
| 动图 / 下载器 / Aria2 | `IllustDownload` 各下载入口、`QueueDownloadManager.start`、`Aria2Dispatcher.shouldDispatch`、`UgoiraEngine` 导出 → 空 | 详情页不显示下载与播放 |
| 扫码换机 / 评论区 | `DeviceTransfer.send/receive` 不开 socket；评论加载/发送/删除置空 | 相关按钮已隐藏 |
| 小组件 / 前台服务 | Manifest 删 4 个 widget `<receiver>`、`NovelTtsService`、`FOREGROUND_SERVICE*` | — |
| 自动更新 / 统计上报 | `shouldAutoCheck()` → false；Firebase 采集关闭；EventReporter / 遥测 / 在线上报不启动 | — |

依赖层面的实际减重：移除 `onnxruntime-android-shaft`、`ncnn-android-shaft` 与 `assets/models`（约 5.9 MB 权重）。
`MMKV` 由 2.2.3 **降到 1.3.9** —— 2.x 只发 64 位，而 32 位手表需要 `armeabi-v7a/libmmkv.so`。

## 低功耗 / 低内存

- 图片一律取 `imageUrls.medium`（原图入口整体降级），Wi-Fi 吞吐降到原来的几分之一
- Glide：`DecodeFormat.PREFER_RGB_565`（位图内存减半）+ 16 MB 内存缓存 / 位图池上限
- 全局 `MODE_NIGHT_YES`：AMOLED 上黑像素不发光，这一条比任何动画裁剪都省电
- 关掉启动期的自动检查更新、统计上报与后台队列消费循环

## 与上游的关系

- 基分支：`CeuiLiSA/Pixiv-Shaft` 的 `classic`，版本线 4.9.11
- 本分支只做增量修改，不回推上游；`main` / `master` / `classic` 保持干净
- 同步上游：`git fetch upstream && git merge upstream/classic`，冲突点集中在
  `BaseActivity`、`MainActivity`、`glide`/`manifest` 与 `ui/detail`（都是本分支刻意改写过的地方）

## 已知限制

- 详情页的横向胶囊已换成 118°/90°/62° 三颗弧线按钮（收藏 / 更多 / 返回）；「以图搜图」在详情页需要一张本地图片 Uri，目前仍在主界面顶弧 270° 与抽屉里，点选图片后即可搜
- 弹窗（Dialog/BottomSheet）尚未统一按 14% 屏宽内缩；搜索页（SearchActivity）的白色搜索框与三个 Tab 仍按手机版布局，等下一轮收口
- 固定签名证书由维护者本地生成并托管在 Repository Secrets，轮换时需要重新发布一次「需卸载」的过渡包

## 致谢与许可

上游作者 [CeuiLiSA](https://github.com/CeuiLiSA) 与本项目所有贡献者。
本项目沿用上游的 [LICENSE](./LICENSE)；Pixiv 相关商标与内容版权归 pixiv Inc. 所有。
本仓库是第三方客户端，与 pixiv Inc. 无隶属关系。
