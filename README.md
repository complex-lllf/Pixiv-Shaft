
<div align="center">

# Pixiv-Shaft · Wear OS

<small>AI-work_attention</small>

---

为三星 Galaxy Watch 4–7 深度适配的 [Pixiv-Shaft](https://github.com/CeuiLiSA/Pixiv-Shaft) 客户端 —— 界面**全部**用
Jetpack Compose for Wear OS（Material 3）重写（基于上游 `classic` 分支 4.9.11）。

</div>

---

## 两个分支

| 分支 | 内容 | Release 体积 |
| :--- | :--- | :--- |
| **`wearos-mod`** | 纯客户端。接口/图片走直连（SNI 直连 + OkHttp），不内置任何代理。 | **~19.5 MB** |
| **`wearos-mod-mihomo`** | 在上面基础上**内置 mihomo（Clash Meta）内核**，提供应用内代理 + 节点选择，并随包带地理库。 | **~66 MB** |

两者共用同一套 UI 与业务代码，签名证书相同，可以互相覆盖安装（登录态保留）。

## 界面（100% Compose + Material 3）

- **主界面**：`ScalingLazyColumn`（`autoCentering = null`）弧形缩放列表 + 官方 `ScrollIndicator`；
  双行常驻顶栏（搜索/我的 + 推荐/排行/关注/收藏），随滚动收起、往回拉 14dp 立刻呼出
- **下拉刷新**：到顶下拉 44dp 触发，**置顶 40dp 圆底转圈**跟随手势放大淡入 + 短震动
- **返回保持位置**：从详情/看图页返回，列表停在原来那张卡片（`HomeState` + 路由级会话持有滚动状态），
  只有切来源 / 切榜单周期 / 提交新搜索词才回到顶部
- **详情页**：M3 分层卡片流（预览大图 / 收藏·关注·保存 / 标题与画师 / 标签 / 相关·系列入口）
- **看图页**：`HorizontalPager` + 双指缩放（1–4x）、双击 1x/2.2x、单击隐藏 chrome
- **搜索页**：关键词 + 范围（标签/精确/标题）+ 排序，本地搜索历史；提交后自动收起输入法
- **设置页**：列表画质 / 隐藏 R-18 / 图片缓存 / Refresh Token / 重新登录；mihomo 分支额外有
  配置文件、内核启停、节点选择

## 使用内置代理（仅 `wearos-mod-mihomo`）

1. 准备一份 Clash / mihomo 订阅 YAML，推到手表：

   ```bash
   adb push 你的配置.yaml /sdcard/Download/
   ```

2. 手表 **设置 → 浏览文件选择 YAML**（Wear OS 没有 DocumentsUI，`ACTION_OPEN_DOCUMENT` 只会落到空壳，
   所以 App 内置了文件浏览器）。首次使用需要「所有文件访问」权限，可用 ADB 直接授权：

   ```bash
   adb shell appops set ceui.pixiv.pshaft MANAGE_EXTERNAL_STORAGE allow
   ```

3. **设置 → 内置代理** 点一下启动内核。App 会自动重启一次，之后所有请求（接口 + 图片 + 登录）都走
   `127.0.0.1:7890`。

4. **设置 → 代理节点**：顶部胶囊切换策略组（订阅里的 `Proxy` / `Auto` / `GLOBAL`），点节点即切换，
   「测速」显示每个节点的延迟（ms），选择会记住；切节点后会清空连接池，立即生效。

实现要点（踩过的坑都在这）：

- 代理挂在**动态 `ProxySelector`** 上，而不是 `OkHttpClient.Builder().proxy(...)` —— client 是懒加载单例，
  写死会把「直连」冻结进单例（内核在跑但 `/connections` 恒为 0 的根因）
- `CronetInterceptor` 按请求判断：本地代理激活时 `chain.proceed()` 让位，否则才会走 Cronet
- 走代理时跳过本地 IPv4 过滤与 PxveAPI 域名改写，域名原样透传给 mihomo 按 rules 分流
- 内核 `stdout` 重定向到 `files/mihomo/core.log`（用管道的话 App 重启时的 EPIPE 会把内核带走）
- 随包带 `Country.mmdb` + `geosite.dat`，避免内核启动时联网下载地理库而卡死

## 下载与安装

1. 到 [Releases](https://github.com/complex-lllf/Pixiv-Shaft/releases) 下载最新 APK；
   或在 **Actions** 页打开最新绿色构建，下载 `Pixiv-Shaft-WearOS-release` 产物。
2. 打开手表 **设置 → 开发者选项 → 无线调试**，然后：

   ```bash
   adb connect <手表IP>:<端口>
   adb install -r Pixiv-Shaft-WearOS-release.apk
   ```

包名隔离：Release 为 `ceui.pixiv.pshaft`，Debug 为 `ceui.pixiv.cshaft`，可共存。

**平滑覆盖升级**：所有构建使用同一把固定签名证书，后续更新直接 `adb install -r` 覆盖，登录态与缓存保留。

```
CN=WearOS, OU=Mod, O=WearOS, L=Local, ST=Local, C=CN
SHA-256: e5b3550505843afe400b5352bda7b5c6d200278d418734c0e5909ce87a91add6
```

## 登录

手表上敲 Refresh Token 太痛苦，两种省事办法：

- 手机端复制 Token，长按手表输入框粘贴（依赖三星跨设备剪贴板同步）
- ADB 直接写入手表剪贴板：

  ```bash
  adb shell cmd clipboard set text "你的_Refresh_Token"
  ```

## 省电与轻量

- 全局纯黑（AMOLED 像素不发光）+ 仅深色主题
- 列表缩略图默认 medium，Glide 强制 `RGB_565`，内存缓存封顶 16 MB
- 移除所有桌面小组件、后台前台服务与启动期遥测；内核只在用户手动开启时运行

## 自行编译

```bash
./gradlew assembleGithubRelease   # 输出 app/build/outputs/apk/github/release/
```

云端：推送到 `wearos-mod` / `wearos-mod-mihomo` 会自动编译 Release（约 13 分钟；mihomo 分支会额外拉取
内核二进制与地理库，约 15 分钟）。本地未配置证书时使用默认调试签名；要与云端一致的覆盖签名，把密钥放到
`app/wearos_fixed.jks` 并配置 `KEY_STORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`。

## 已知限制

- **以图搜图已移除**（手表上没有可用的相册选择器，且该功能收益低）
- 手表没有 DocumentsUI，选文件只能走 App 内置的文件浏览器
- 内核进程需要「所有文件访问」权限才能列出手表里的 YAML
- 腾讯/三星部分机型在**熄屏**时 `adb screencap` 会返回旧帧，调试时注意先唤醒

## 致谢与声明

基于 [CeuiLiSA/Pixiv-Shaft](https://github.com/CeuiLiSA/Pixiv-Shaft)（classic 分支 4.9.11）修改，感谢原作者与所有贡献者。
本项目沿用上游 **GPL-2.0**；`wearos-mod-mihomo` 随包分发的 mihomo 内核与地理库为 **GPL-3.0**（独立进程聚合分发），
详见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。Pixiv 相关商标及作品版权归 pixiv Inc. 所有，本客户端与官方无隶属关系。
