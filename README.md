<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_app_icon.png" width="150" height="150" alt="HyperTune Logo" />

# HyperTune

### 让所有支持杜比全景声的安卓设备，实现dax配置可视化

简体中文

[![License: AGPL v3](https://img.shields.io/badge/License-AGPL%20v3-blue.svg)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF.svg?logo=kotlin)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4.svg?logo=jetpackcompose)](https://developer.android.com/jetpack/compose)

</div>

---

## 前言：HyperTune要解决的问题是

发布者认为每次调音都要去dax配置文件找参数调节 认为很不方便 并且有可能上一秒调完这个参数 下一秒就不知道这个参数是干嘛的了 于是作者决定将dax文件可视化 用于方便调音

## 实现：
发布者通过了解发现支持杜比全景声的安卓设备，根目录里都藏着一份杜比配置文件（不同厂商文件名各异，如 `dax-default.xml`、`dax-default-spatializer.xml`、`dax-moto_1.xml`、`multimedia_dolby_dax_default.xml` 等）。这里面藏着对白增强、低音增强、虚拟低音、环绕、EQ 等几十个参数，项目做的就是把这些参数变成一套**可视化、可实时调整的界面**，让折腾者像调节手机音效一样，亲手调出自己喜欢的声音。

> 本项目**不限品牌**：只要以下任一目录存在dax配置文件，即视为设备支持杜比全景声

## 支持的设备与环境

- **设备**：任意内置杜比全景声配置的安卓设备
- **系统**：Android 13 – 16（`minSdk 33` / `targetSdk 36`）
- **条件**：设备拥有root

首次打开会完成杜比配置与挂载环境检测，通过后进入调音界面。

## 目录结构

```
HyperTune/
├── app/src/main/
│   ├── kotlin/io/github/hypertune/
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

- HyperIsland — UI设计参照
- [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) — 页面布局、首次设置流程与 README 结构参照

---

## 许可证

本项目采用 **[AGPL-3.0](LICENSE)** 许可证开源。

<div align="center">

</div>
