<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_app_icon.png" width="150" height="150" alt="HyperTune Logo" />

# HyperTune

### 让所有支持杜比全景声的安卓设备，交给用户自己调

简体中文

[![License: AGPL v3](https://img.shields.io/badge/License-AGPL%20v3-blue.svg)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF.svg?logo=kotlin)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4.svg?logo=jetpackcompose)](https://developer.android.com/jetpack/compose)

</div>

---

## 前言：为什么会有这个项目

市面上的 Magisk 调音模块，绝大多数是**作者调好之后发给社区**的成品：用户能听到什么、不能听到什么，完全取决于作者怎么调；很多模块还**绑定特定机型**，换一台设备就用不了。用户既不知道里面改了什么，也没法按自己的耳朵和口味去微调。

HyperTune 想解决的就是这件事：**把调音的权力交还给用户本人。**

支持杜比全景声的安卓设备，系统里都藏着一份杜比配置文件（不同厂商文件名各异，如 `dax-default.xml`、`dax-default-spatializer.xml`、`dax-moto_1.xml`、`multimedia_dolby_dax_default.xml` 等）。这里面藏着对白增强、低音增强、虚拟低音、环绕、EQ 等几十个参数，只是它们一直以“看不懂的 XML”形式存在，普通用户无从下手。HyperTune 做的，就是把这些参数变成一套**可视化、可实时调整的界面**，让用户像调节手机音效一样，亲手调出自己喜欢的声音——不再依赖任何人预制好的方案。

> 本项目**不限品牌**：只要以下任一目录存在（按频率排序），即视为设备支持杜比全景声，可以使用：`/vendor/etc/dolby`、`/odm/etc/dolby`、`/system/vendor/etc/dolby`、`/system/etc/dolby`、`/system/system/vendor/etc/dolby`、`/system/system/etc/dolby`、`/oppo_product/vendor_overlay`、`/etc/dolby`。多个目录都有的话，自动选取其中 `dax-default.xml` 的 bundle 版本最大的那一份作为调音对象。

## 支持的设备与环境

- **设备**：任意内置杜比全景声配置的安卓设备（不限品牌）
- **系统**：Android 13 – 16（`minSdk 33` / `targetSdk 36`）
- **Root**：已授权 Root 即可，不依赖 Root 管理器、Magisk 模块或元模块。
- **配置文件**：任一已知目录存在 `dax-default.xml` 即视为支持；多个目录都有时选 bundle 版本最大的那一份。

首次打开会完成 Root 与杜比配置检测，通过后进入调音界面，且**只在首次打开时检查**。后续每次打开都在后台静默读取，不显示任何检测首屏。

## 实时生效

调音后点菜单中的「生效」：HyperTune 把生成的配置写入应用私有目录，通过 `mount --bind` 覆盖真实杜比配置路径，随后重启杜比服务（杀掉 `vendor.dolby` 与 `audioserver`，由系统自动拉起），参数**立即生效，无需重启设备**。全局杜比、`恢复原厂`、`预设`同样实时生效。

> 注意：`mount --bind` 在设备重启后失效，重启后需重新打开应用再点一次「生效」。不写模块、不修改系统分区。

## 目录结构

```
HyperTune/
├── app/src/main/
│   ├── kotlin/io/github/HyperTune/
│   │   ├── compose/
│   │   │   ├── backend/     # XML 引擎、配置模型、Root 仓库、更新检查、分享配置
│   │   │   ├── component/   # 液态玻璃底栏、通用组件
│   │   │   ├── navigation/  # 页面导航
│   │   │   ├── page/        # 均衡器、音效、关于三页
│   │   │   ├── startup/     # Root Shell、首次检查流程
│   │   │   └── theme/       # 主题与壁纸
│   │   └── MainActivity.kt
│   └── res/                 # 图标、颜色、主题、字符串
├── app/src/test/            # 单元测试 + 真实 XML 样本
├── LICENSE                  # AGPL-3.0
└── README.md
```

## 致谢

本项目在设计与实现上参考了以下开源项目，感谢它们的开发者：

- HyperIsland — 液态玻璃顶 / 底栏与组件设计参照
- [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) — 页面布局、首次设置流程与 README 结构参照
- HyperLight — 设备适配思路参照

---

## 许可证

本项目采用 **[AGPL-3.0](LICENSE)** 许可证开源。

<div align="center">

Made with ☕ and a lot of AI conversations by **清高的泡泡**

</div>
