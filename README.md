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

> 本项目**不限品牌**：只要以下任一目录存在（按频率排序），即视为设备支持杜比全景声，可以使用：`/vendor/etc/dolby`、`/odm/etc/dolby`、`/system/vendor/etc/dolby`、`/system/etc/dolby`、`/system/system/vendor/etc/dolby`、`/system/system/etc/dolby`、`/oppo_product/vendor_overlay`、`/etc/dolby`。目录下的**全部** `.xml` 都会被收录并逐一修改（default 主音色 / spatializer 环绕声场 / moto_1~6 听感方案 / 地区机型专属），文件名不限。

---

## 这个项目是怎么来的：一次完整的 AI 对话式开发实验

这个项目从第一行代码到最终开源，**没有一行是由人手工敲出来的**——它是作者与 AI 编程助手进行**数百轮自然语言对话**、一步步“聊”出来的。作者本人是开发新手（自述“第一次接触开发软件”），不熟悉 Kotlin、Compose、Android 系统挂载，更没写过 Root 模块。整个项目采用的就是一句话：**人负责提出需求、审看效果、指出问题；AI 负责理解、实现、打包、修复。**

这是一份**完整的“对话式 AI 辅助开发”实录**。本仓库特意把从想法诞生到开源交付的**全部对话过程**整理成文，希望给所有想用 AI 做项目的人一个真实、可复盘的样本：

- 需求是怎么从“一句话”逐步长成一个完整 App 的；
- 作者是怎么用截图 + 大白话纠正 UI 细节的；
- AI 是怎么理解“移植开源项目”“不要自作主张重构”这类约束的；
- 后端、Root 挂载、XML 解析这些硬骨头是怎么在被“教”的过程中解决的；
- 以及——**AI 也会犯错**，真机上崩了、报错了，作者是怎么一句“解释一下这是什么问题”“修复一下”把它拽回来的。

完整的 36 轮关键对话、每一轮的原话、当时的决策与产出，都记录在 **[开发实录 DEVELOPMENT_STORY.md](docs/DEVELOPMENT_STORY.md)**。这不是一份美化过的事情后总结，而是尽量保留原始语气的真实还原——包括那些“不是哥们”“你怎么搞的啊”的吐槽。因为正是这些来回拉扯，构成了一次真实的 AI 协作开发。

### 制作方式总结

| 维度 | 做法 |
|:---|:---|
| 驱动方式 | 纯自然语言对话驱动，零手写代码 |
| 需求表达 | 中文大白话 + 截图参考 + 逐条编号的需求 |
| 迭代模式 | 小步快跑：做一版 → 打包 APK → 真机测试 → 截图反馈 → 修正 |
| UI 来源 | 以 HyperIsland / HyperCeiler / HyperLight 等开源项目为设计参照，强调“移植而非重构” |
| 后端来源 | 以作者自己设备的原厂 `dax-default.xml` 为真实样本，逐节点映射 |
| 质量保障 | 单元测试（真实 XML 往返）、Lint、Debug/Release 双构建、签名与对齐校验 |
| 工具链 | Kotlin + Jetpack Compose + Miuix 组件库 + Gradle，AGP 9.x |

> 关于“用的哪个 AI”：作者在对话中习惯把助手称作 “kimi k3.1 pro”。为忠于原始对话，本实录保留作者当时的称呼；但文档本身描述的是**通用的人机对话式开发方法**，不依赖任何特定模型或产品。
>
> 作者：清高的泡泡（GitHub：[Reid-xy](https://github.com/Reid-xy)）

---

## 功能特性

### 三大页面

| 页面 | 内容 |
|:---|:---|
| **均衡器** | 10 段 `audio-optimizer` 图形 EQ，频率 / 左右声道增益均可编辑；左 / 右 / 双耳联动切换；外放 / 耳机独立配置 |
| **音效** | 场景（Profile）选择 + 外放 / 耳机全局统一；对白增强、人声增强、压背景、低音增强、虚拟低音（含谐波增益 / 滚降 / 混合线性增益 / 混合频段）、环绕增强、虚拟环绕、音量增强等可调参数，开关控制子项显隐 |
| **关于** | 设备状态、备份与恢复、项目 / 讨论 / 开发者 / 隐私政策入口 |

### 核心能力

- **可视化调音**：把杜比配置里几十个参数映射成开关、滑条、频率选择器，所见即所得。
- **全量配置文件适配**：目录下有多少个 `.xml` 就逐一收录、逐一修改、逐一挂载；不遗漏 spatializer / moto 听感方案等配套配置。
- **设备能力探测**：启动时扫描原厂配置，只展示设备真实存在、写了会生效的滑块，自动隐藏 XML 里没有的「假开关」；能力未知时兜底全部展示，不改归零策略。
- **全局杜比**：可把 DAP effect 挂到全部输出流，让任何场景都经过杜比处理；反查设备真实 effect 名，不写死；关闭时字节级还原原厂 `audio_effects.xml`。
- **场景（Profile）层**：自动读取设备实际存在的场景（Dynamic / Movie / Music 等，中文显示），点哪个场景下方参数就切到那套；场景级参数按场景独立保存。
- **全局统一**：外放、耳机各有一个独立开关，开启后该输出模式下所有场景共用同一套配置。
- **外放 / 耳机双套配置**：两种输出各自保存完整的音效、场景与 EQ 状态，互不干扰。
- **10 段 EQ**：原厂 20 段 `audio-optimizer-bands` 精确转换为 10 段，频率与左右增益独立可调（每段 XML 只有一个 frequency，故左右共用频率）。
- **标准模块挂载**：写入时创建标准 Root 模块，由管理器在开机时挂载调音配置到系统路径。**Magisk 系（含 Alpha / Delta）**直接创建模块即可；**KernelSU / APatch** 需先安装元模块（如 [NoMount](https://github.com/maxsteeel/nomount)），初始设置检测到缺失会提供跳转下载入口。模块挂载**重启后生效**。
- **原厂备份与恢复**：首次读取即在应用私有数据备份原厂 XML，随时一键恢复。
- **分享配置**：导入 / 导出纯参数 JSON，不含任何版本字段；设备信息与节点 ID 由用户选择是否附带，便于跨设备分享。
- **双确认彻底卸载**：删除 HyperTune 会解除挂载、清理挂载文件与全部应用数据，再卸载自身。

### 参数映射（节选）

| 界面功能 | XML 节点 |
|:---|:---|
| 对白增强 / 人声增强 / 压背景 | `dialog-enhancer-enable / amount / ducking` |
| 低音增强 / 强度 / 宽度 / 分频点 | `bass-enhancer-*`、`bass-extraction-*` |
| 虚拟低音 / 总强度 / 谐波 / 频段 | `virtual-bass-*`、`virtual-bass-mode` |
| 谐波增益（基频 / 二 / 三 / 四次）、滚降增益、混合线性增益、混合频段 | `virtual-bass-harmgains`、`virtual-bass-rolloff-gain`、`virtual-bass-blend-linear-gain`、`virtual-bass-mix-frequency` |
| 环绕增强 / 强度 | `surround-decoder-enable`、`surround-boost` |
| 虚拟环绕 / 角度 | `virtualizer-enable`、`virtualizer-*-speaker-angle` |
| 音量增强 | `volmax-boost` |
| 双耳 EQ | `audio-optimizer-enable`、`band_optimizer` |

> 设备 ID、Profile / 端点声明、版本节点、校准值与路由矩阵等结构均完整保留，避免“全置零导致无声”。虚拟低音的谐波增益等底层参数现已在 UI 中开放调节，不再被归零。外放 `virtual-bass-mode` 固定为 `3`，耳机可在 `0–3` 间可视化选择。

---

## 支持的设备与环境

- **设备**：任意内置杜比全景声配置的安卓设备（不限品牌）
- **系统**：Android 13 – 16（`minSdk 33` / `targetSdk 36`）
- **Root**：已授权 Root。Magisk 系（含 Alpha / Delta）无需额外组件；KernelSU / APatch 需安装元模块（如 [NoMount](https://github.com/maxsteeel/nomount)）以挂载模块。
- **配置文件**：任一已知目录存在即视为支持（`/vendor/etc/dolby`、`/odm/etc/dolby`、`/system/vendor/etc/dolby`、`/system/etc/dolby`、`/system/system/vendor/etc/dolby`、`/system/system/etc/dolby`、`/oppo_product/vendor_overlay`、`/etc/dolby`）；目录下全部 `.xml` 都会被收录并逐一修改。

首次打开会完成 Root、杜比配置与挂载环境检测，通过后进入调音界面，且**只在首次打开时检查**。后续每次打开都在后台静默读取，不显示任何检测首屏。

---

## 构建

```bash
git clone https://github.com/Reid-xy/HyperTune.git
cd HyperTune
./gradlew assembleRelease
```

产物位于 `app/build/outputs/apk/release/app-release.apk`。

> 当前 `release` 构建类型直接复用 `debug` 签名，**仅为方便直接安装测试**，并非正式发布签名。正式发布请自行配置签名。

测试与静态检查：

```bash
./gradlew testDebugUnitTest   # 单元测试（含真实 XML 往返、Root 脚本语法）
./gradlew lintDebug           # Android Lint
```

项目已内置 `app/src/test/resources/dax-default.xml` 作为真实样本，共 30+ 项单元测试覆盖 XML 读写、配置导入导出、更新检查与脚本安全。

---

## 安装与使用

1. 安装 APK 并授予 Root 权限。
2. 首次打开完成环境检测；进入后先在“关于 → 备份与恢复”确认原厂备份已建立。
3. 在均衡器 / 音效页调整参数；音效页可切换场景，并对当前输出模式开启「全局统一」。
4. 顶栏菜单选择“写入配置”——写入时会创建 Root 模块（File）并交由管理器在开机时挂载。
5. **重启设备后配置生效**。若听感未变化，Dolby 音频服务可能缓存了旧配置，再重启一次即可。

> 建议首次只改一项参数，确认原厂备份已建立，再写入验证听感。

---

## 目录结构

```
HyperTune/
├── app/src/main/
│   ├── kotlin/io/github/hyperisland/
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
├── docs/DEVELOPMENT_STORY.md  # 完整开发对话实录
├── LICENSE                  # AGPL-3.0
└── README.md
```

---

## 免责声明

- 本项目修改系统音频配置，**需要 Root 权限**，操作有风险。请在理解后果的前提下使用，并**务必提前备份原厂配置**。
- 本项目仅供学习、研究与技术交流。因使用本项目造成的设备故障、音频异常、数据丢失或保修失效等后果，由使用者自行承担。
- 杜比全景声（Dolby Atmos）及相关标识为 Dolby Laboratories 的商标，本项目与 Dolby 官方无任何关联。
- 本项目不提供任何音频质量或兼容性保证。

---

## 致谢

本项目在设计与实现上参考了以下开源项目，感谢它们的开发者：

- HyperIsland — 液态玻璃顶 / 底栏与组件设计参照
- [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) — 页面布局、首次设置流程与 README 结构参照
- HyperLight — 设备适配与模块思路参照
- [Miuix](https://github.com/yukonggao/miuix) — UI 组件库
- [Jetpack Compose](https://developer.android.com/jetpack/compose) — UI 框架
- 以及所有为 Android Root 与系统less 挂载生态做出贡献的开发者

---

## 许可证

本项目采用 **[AGPL-3.0](LICENSE)** 许可证开源。

<div align="center">

Made with ☕ and a lot of AI conversations by **清高的泡泡**

</div>
