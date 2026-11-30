# Third-party notices

## Telegram Android

Pixiv-Shaft includes the Telegram Android `SpoilerEffect2` particle renderer and its GLSL
shaders, adapted only to the local package and application utility APIs.

- Upstream project: https://github.com/DrKLO/Telegram
- Upstream revision: `45ab8f4308496e1f01026a97fcdb0d58a5274474`
- Upstream files:
  - `TMessagesProj/src/main/java/org/telegram/ui/Components/spoilers/SpoilerEffect2.java`
  - `TMessagesProj/src/main/res/raw/spoiler_vertex.glsl`
  - `TMessagesProj/src/main/res/raw/spoiler_fragment.glsl`
- License: GNU General Public License, version 2

The full GPL v2 license text is available in [LICENSE](./LICENSE).

## 适用范围

下面两项**只随 `wearos-mod-mihomo` 分支的 APK 分发**；`wearos-mod` 分支的 APK 里不包含它们。
本仓库自身代码仍按根目录 [LICENSE](./LICENSE) 的 **GPL-2.0** 发布，不会因为聚合分发而被改成 GPL-3.0。

## mihomo (Clash Meta) — `wearos-mod-mihomo` 分支

- Version: **v1.19.34**
- License: **GNU General Public License v3.0 (GPL-3.0)**
- Upstream source: https://github.com/MetaCubeX/mihomo/tree/v1.19.34
- License text: https://github.com/MetaCubeX/mihomo/blob/v1.19.34/LICENSE
- Shipped as: `libmihomo.so` (the official `mihomo-android-arm64-v8` / `mihomo-android-armv7`
  build, unmodified), placed in `jniLibs/`; the CI workflow downloads it from the upstream
  release at build time. Only `llvm-strip --strip-all` is applied (symbols removed, no logic change).
- Why this does not relicense the app: the kernel is a **separate executable** started with
  `ProcessBuilder` and talked to over a local TCP port; it is not linked into the app, so it is
  distributed as an aggregate (separate works).
- Corresponding source for the exact binary we ship: the upstream tag linked above. If an
  offline copy is needed, open an issue and we will provide a source archive.

## meta-rules-dat (geodata) — `wearos-mod-mihomo` 分支

- Version: **latest** (fetched at build time)
- License: **GNU General Public License v3.0 (GPL-3.0)**
- Upstream source/data: https://github.com/MetaCubeX/meta-rules-dat
- License text: https://github.com/MetaCubeX/meta-rules-dat/blob/master/LICENSE
- Shipped as: `Country.mmdb`, `geosite.dat` in assets, copied to the app's private dir on first run.
---

### mihomo (MetaCubeX/mihomo)
- **License**: GNU General Public License v3.0 (GPL-3.0)
- **Source Code**: https://github.com/MetaCubeX/mihomo
- **Usage**: Bundled as an unmodified standalone executable (`libmihomo.so`) and invoked as a separate child process communicating strictly over local loopback sockets (`127.0.0.1`), aggregated alongside the main application without linking.
