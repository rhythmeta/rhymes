<p align="center">
  <img src="ios/rhymes/Assets.xcassets/AppIcon.appiconset/AppIcon.png" width="96" alt="rhymes">
</p>

<h1 align="center">rhymes</h1>

<p align="center">
  <strong>maimai DX、CHUNITHM 和 ONGEKI 的随身成绩本</strong><br>
  查谱面、记成绩、看 Best 表，挑出下一首想练的歌。
</p>

<p align="center"><b>简体中文</b> · <a href="README-en-US.md">English</a></p>

在 rhymes 里，每个玩家档案对应一款游戏和一个服务器。切换档案就能查看对应的曲库、成绩和 Rating。档案、成绩和游玩记录保存在本机，无需登录即可使用核心功能。

rhymes 提供 Android 和 iOS 客户端，支持简体中文、繁体中文、英语和日语。Android 需要 **Android 10 及以上**。下文以 Android 客户端为例。

## Android 下载与更新

[打开 GitHub Actions](https://github.com/rhythmeta/rhymes/actions/workflows/build-apk.yml)，登录后从最新成功构建的 Artifacts 下载与设备架构匹配的 `rhymes-<ABI>.apk`。大多数新款 Android 手机选择 `rhymes-arm64-v8a.apk`。从旧的通用版首次升级时需手动安装一次。后续可在 **设置 → 关于 → 检查更新** 获取新版本。更新要求签名一致，本地 Debug 版通常无法直接覆盖安装发布版。

在「关于」页开启 **自动检查更新** 后，每次启动会检查一次，仅在有更新时弹出面板。此选项默认关闭。Debug 版也会提示同版本号的发布包。

手动或自动检查更新时，应用会向 ip.sb 查询公网出口 IP 的归属地，失败时再查询 ipwho.is。选线路时只使用国家或地区代码，不保存 IP。中国大陆出口优先使用 GH-Proxy，其他地区或探测失败时优先使用 nightly.link。清单获取失败时会尝试另一条线路。APK 通过 GH-Proxy 下载。

## 第一次使用

1. 在「设置 → 玩家档案」新建档案。maimai DX 和 CHUNITHM 可选日服、国际服或国服，ONGEKI 目前支持日服。同一款游戏可以建立多个档案，创建后不能更改所属游戏。
2. 打开「设置 → 静态数据 → 曲库」，下载对应游戏的曲库。默认只显示当前服务器可玩的歌曲。想查看其他谱面时，在筛选里打开「显示不可玩歌曲」。
3. 在「歌曲」里搜索曲名、艺术家或别名，打开谱面手动录入成绩。maimai DX 和 CHUNITHM 还支持拍照识别和[批量导入](#成绩导入)。
4. 回到主页查看 Rating 和 Best 表。打开「吃分推荐」，对照当前成绩、推荐目标和预计增益，选择下次要练的谱面。

已有旧客户端的云端备份？下载曲库后可直接[引继档案和成绩](#从旧客户端迁移)。

## 成绩与练习

| 功能 | maimai DX | CHUNITHM | ONGEKI |
| --- | --- | --- | --- |
| 默认 Best 表 | Best 50（旧曲 B35 + 新曲 B15） | Best 50（旧曲 B30 + 新曲 N20） | Best 110（旧曲 B50 + 新曲 N10 + 白金分 P50） |
| 成绩详情 | 达成率、DX 分数、FC、FS | 分数、CLEAR、COMBO、CHAIN | 技术分、白金分、FC、AB、FB |
| 吃分推荐 | 目标评级 | 目标分数与分差 | 目标分数与分差、FC／AB／FB、白金星级 |
| 特殊谱面 | 宴谱面 | WORLD’S END | LUNATIC |
| 特色功能 | 各版本段位认定曲目 | 历代课程与 OVER POWER 进度 | 自定义卡面并导出印刷图片 |

CHUNITHM 和 ONGEKI 的「吃分推荐」会显示距离下一档 Rating 还差多少。你可以分几首歌累计提升，也可以选择「直接涨分」，只看单次达标就能提高显示值的目标。

- **复盘成绩**。查看单曲历史、评级分布和谱面定数变化。maimai DX 和 CHUNITHM 可调整 Best 表的新旧曲数量，Best 表和定数表均可保存或分享为图片。
- **选曲和练习**。预览谱面，调整播放速度和镜像。把练习谱面加入收藏夹，用链接或分享码发给朋友，也可以按筛选条件随机选曲。
- **拍照录入（maimai DX、CHUNITHM）**。在「设置 → 静态数据 → 扫描」按需下载运行库、共享 OCR 和对应游戏的识别模型。准备好后可用相机或相册图片离线识别，核对谱面与成绩后保存。
- **桌面小组件**。在「设置 → 小组件」预览 2×2 的 rhymes 小组件。它沿用主题字体，可跟随当前档案或固定显示一个档案。所有小组件共用这一选择。
- **社区与收藏品**。浏览社区别名、投稿和投票。按名称或 ID 查找称号、姓名框等收藏品，也可以查看 maimai DX 的搭档、CHUNITHM 的角色和 ONGEKI 的卡片。

## 成绩导入

ONGEKI 目前在谱面详情中手动录入成绩。maimai DX 和 CHUNITHM 的「设置 → 成绩同步」会按当前游戏和服务器显示导入来源。即使中途切换档案，成绩仍会写入发起导入时选定的档案。

| 适用档案 | 导入来源 |
| --- | --- |
| maimai DX、CHUNITHM | 水鱼查分器（Diving Fish）、落雪咖啡屋（LXNS） |
| maimai DX、CHUNITHM 日服 | Otogame 近期游玩记录 |
| maimai DX | AstroDX v3 / v4 本机存档，可手动选取文件或通过 Shizuku 读取 |
| maimai DX 国服 | SGWCMAID |
| maimai DX 国际服 | SDGA |
| CHUNITHM | 包含游玩记录或最高成绩的 JSON 存档 |
| CHUNITHM 国服 | CHUNITHM NET，需微信授权 |

第三方来源需要相应的账号、授权或存档。SGWCMAID 和 SDGA 还取决于构建时的部署配置。遇到未匹配的谱面，先确认目标档案的游戏和服务器，再更新曲库。

## 从旧客户端迁移

1. 在 [maimaid](https://github.com/rhythmeta/maimaid) 或 [chunithmd](https://github.com/rhythmeta/chunithmd) 中将数据备份到 Rhythmeta。
2. 在 rhymes 中下载对应游戏的曲库，进入「设置 → 云端账户」，登录同一 Rhythmeta 账户并刷新备份列表。
3. 选择旧客户端的备份，确认引继。两份旧备份可以按任意顺序引继，也可以分次完成。
4. 核对档案、成绩和收藏后，手动创建一份 rhymes 备份。

> **引继会合并，恢复会替换。** 引继旧客户端备份会保留本机已有记录和当前档案。恢复 rhymes 备份会替换本地档案、成绩和收藏。不含 ONGEKI 的旧版 rhymes 备份会保留本机的 ONGEKI 数据。恢复前请先备份当前数据，并妥善保管备份下载链接。

## 从源码构建 Android

构建入口在 [android/](android/)。准备好 JDK 和 Android SDK，安装项目指定的 SDK Platform 37.2，并通过 Android Studio 或 `android/local.properties` 配置 SDK 路径。本项目使用 Gradle Wrapper，开发环境使用 JDK 25 构建通过。

本地和 CI 构建都用 `git rev-list --count HEAD` 的提交数作为 Android 版本号（`versionCode`）。请使用完整的 Git 历史。浅克隆或源码压缩包可通过环境变量 `RHYMES_BUILD_NUMBER` 指定对应的提交数。

在仓库根目录执行以下命令。

```sh
cd android
./gradlew :app:assembleDebug
```

生成的 APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`。如需安装到已连接并授权 USB 调试的设备，在 `android/` 下运行 `./gradlew :app:installDebug`。

普通构建无需私有部署文件。可选配置由 [app/build.gradle.kts](android/app/build.gradle.kts) 读取。配置会进入 APK，请勿提交私有文件或在公开构建中嵌入敏感信息。

[发布工作流](.github/workflows/build-apk.yml) 在 `main` 分支分别构建 `arm64-v8a`、`armeabi-v7a`、`x86_64` 和 `x86` 四种 APK。本地可在 `android/` 下运行 `./gradlew :app:assembleRelease -PRHYMES_SPLIT_APKS=true` 生成未签名的分架构安装包。请在 GitHub Actions Secrets 中配置 Base64 编码的 PKCS#12 密钥库 `ANDROID_KEYSTORE_BASE64`、密钥库密码 `ANDROID_KEYSTORE_PASSWORD`、别名 `ANDROID_KEY_ALIAS` 和密钥密码 `ANDROID_KEY_PASSWORD`。应用读取 `rhymes-update` 清单，按设备支持的 ABI 优先顺序选择安装包。

## 代码结构

| 目录 | 内容 |
| --- | --- |
| [android/app](android/app/) | Kotlin、Jetpack Compose 与 Mochi Compose 界面，扫描、图片导出和桌面小组件 |
| [android/shared](android/shared/) | Kotlin Multiplatform 模块，包含曲库、成绩、Rating、备份及平台适配 |
| [ios](ios/) | SwiftUI 客户端，使用共享模块处理曲库、成绩和 Rating |
| [scripts/profile_versions.py](scripts/profile_versions.py) | 从 maimaid 和 chunithmd 的静态数据包更新离线版本信息 |

## 致谢与许可

感谢曲库、查分器、谱面资源的维护者，以及参与标注、反馈和开发的玩家。完整鸣谢与第三方许可可在「设置 → 关于」查看。

rhymes 是非官方玩家工具。游戏名称、商标和相关素材归各自权利人所有。

项目许可为 `GPL-3.0-only AND LicenseRef-GPLNC-1.0`，包含 No-Claude 附加条款。请阅读 [LICENSE 英文原文](LICENSE) 和 [中文译本](LICENSE.zh-CN)，以英文原文为准。
