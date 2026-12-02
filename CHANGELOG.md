# 更新日志

本项目所有重要变更都会记录在此文件中。
格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循[语义化版本](https://semver.org/lang/zh-CN/)。

## [3.2.0] - 2026-12-03

### Added
- **多 XML 全量适配**：杜比目录下有多少个 `.xml` 就读取/修改/挂载多少个，文件名不限（default 主音色 / spatializer 环绕声场 / moto_1~6 听感方案 / 地区机型专属）。每套配置独立备份、独立校验、独立写入。
- **八目录检测**：`/vendor/etc/dolby`、`/odm/etc/dolby`、`/system/vendor/etc/dolby`、`/system/etc/dolby`、`/system/system/vendor/etc/dolby`、`/system/system/etc/dolby`、`/oppo_product/vendor_overlay`、`/etc/dolby` 任一存在即判定支持杜比全景声。
- **全局杜比**（酷安 @徐大堡 方案）：反查设备真实 DAP effect，把 `audio_effects.xml` 的 `<postprocess>` 挂到全部输出流，用现有模块机制开机挂载；关闭时字节级还原。旧版 `audio_effects.conf` 明确报「暂不支持」，避免误解析。
- 新增 `AudioEffectsXmlEngine` / `AudioEffectsRepository` 及 7 个单元测试，多文件解析 2 个单元测试。

### Changed
- UI 场景列表改为**全量合并去重**：不设主配置，所有配置的同名场景按 name 合并为一条（两份文件都有「音乐」就只显示一个「音乐」），tuning 参数取首套；写回时按 name 优先匹配套用到每个文件。

## [3.1.1] - 2026-12-03

### Added
- **设备能力探测**：启动读取原厂配置时扫描真实存在的调音节点，UI 只展示设备支持的滑块，隐藏「XML 里没有、写了也不生效」的假开关。
- 覆盖低音增强、虚拟低音（含 subgains / harmgains / 滚降 / 混合线性 / 模式）、环绕增强、虚拟环绕、对白增强、音量增强与 EQ 等分组。
- 新增两个单元测试：真实样本能力识别、裁剪样本缺失能力判定。

### Changed
- 能力未知时兜底为「全部展示」，保持旧设备 / 旧安装行为不变；归零策略一个字未改。

## [3.0.6] - 2026-12-02

### Changed
- 后端全局优化：所有 Profile 的全部端点强制开启 IEQ / GEQ 开关。
- `ieq-amount` 统一为 9，`peak-value` 统一为 9999（底层固定调参，不进入 UI）。

## [3.0.4] - 2026-12-02

### Added
- 开源交付：完整源码、AGPL-3.0 许可证、贡献指南与开发实录。
- `docs/DEVELOPMENT_STORY.md`：36 轮对话式开发实录，还原从想法到交付的全过程。

### Changed
- 关于页与应用图标统一为新版蓝色频谱图标，并适配 Android 自适应图标。
- README 重写：补充项目由来、功能特性、参数映射、构建与使用说明。

## [3.0.3] - 2026-12-01

### Fixed
- 检查流程文案逐条修订，删除重复提醒与冗余说明。
- 底栏首帧只显示一个 item 的问题（固定 item 宽度 + `wrapContentWidth()`）。
- 开发者卡片跳转：优先用酷安 scheme 打开，未安装时回退浏览器。
- 首次检查改为仅首次启动时执行，后续冷启动直接进入主界面。
- 图标改为自适应图标，补齐安全区。

## [3.0.2] - 2026-12-01

### Fixed
- 重写模块挂载流程：改为脚本直接创建 `module.prop` 与 `dax-default.xml` 目标路径，
  移除 ZIP 打包 / `magisk --install-module` 分派 / 暂存目录等复杂逻辑。
- 修复写入后校验误报失败（此前拿解压后的 XML 与 ZIP 包做 `cmp`，必然不等）。

## [3.0.1] - 2026-12-01

### Fixed
- 兼容 Android 解析器：`setXIncludeAware(false)` 在部分 Android 实现上抛异常，
  已用 `runCatching` 包裹，并新增模拟异常的回归测试。

## [3.0.0] - 2026-12-01

### Added
- 首个完整版本：均衡器、音效、关于三大页面。
- 10 段图形 EQ，外放 / 耳机双套配置，频率与左右声道增益独立可调。
- Systemless 挂载（Magisk / KernelSU / KernelSU Next / APatch），原厂备份与一键恢复。
- 配置导入导出（纯参数 JSON，可选绑定设备与节点 ID）。
- 首次启动环境检查、更新检查与 30+ 项单元测试。

[3.0.4]: https://github.com/Reid-xy/HyperTune/releases/tag/v3.0.4
[3.0.3]: https://github.com/Reid-xy/HyperTune/releases/tag/v3.0.3
[3.0.2]: https://github.com/Reid-xy/HyperTune/releases/tag/v3.0.2
[3.0.1]: https://github.com/Reid-xy/HyperTune/releases/tag/v3.0.1
[3.0.0]: https://github.com/Reid-xy/HyperTune/releases/tag/v3.0.0
