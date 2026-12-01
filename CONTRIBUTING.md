# 贡献指南

感谢你愿意为 HyperTune 做点什么。由于本项目是一个需要 Root 权限、直接改变用户设备音频配置的工具，我们对贡献有一点点额外的要求。

## 开始前

- 请先阅读 [README.md](README.md)，理解项目目标：**把调音权交还给用户**，仅限支持杜比全景声的小米 / Redmi / POCO 设备。
- 建议先读 [开发实录](docs/DEVELOPMENT_STORY.md)，理解项目是怎么被“聊”出来的，以及作者反复强调的约束——**移植优先、不要自作主张重构、有歧义就问**。

## 提交 Issue

- 报 Bug 请尽量附上：设备型号（`marketName`）、Android / HyperOS 版本、Root 管理器及版本、复现步骤、相关截图或日志。
- 反馈听感问题请说明具体是哪一项参数、什么输出（外放 / 耳机）、调整到什么值。
- 提交前先搜一下是否已有相同 Issue，避免重复。

## 提交代码

1. Fork 本仓库并新建分支。
2. 保持改动聚焦：一次 PR 只解决一个问题。
3. 如果改到 XML 引擎 / 参数映射，请同步更新对应的单元测试，尤其是 `app/src/test/resources/dax-default.xml` 相关的往返测试。
4. 提交前确保通过：

   ```bash
   ./gradlew testDebugUnitTest
   ./gradlew lintDebug
   ./gradlew assembleDebug
   ```

5. 不要提交签名文件（`*.jks` / `*.keystore`）、`local.properties` 或任何包含敏感信息的配置。

## 设计约定

- UI 以 Miuix / Haze / Capsule 组件为主，尽量不自己造轮子。
- 顶栏 / 底栏与卡片交互参照 HyperIsland / HyperCeiler 等开源项目，**以移植和一致为先**。
- 修改后端时务必保留设备 ID、版本节点、校准值、峰值与路由矩阵等结构——把它们全置零会导致设备无声。

## 行为准则

请友善交流。这是一个由新手开发者借助 AI 完成的项目，我们欢迎建设性的批评，但拒绝人身攻击与无意义争吵。

## 许可证

贡献即表示你同意你的代码以本项目的 [AGPL-3.0](LICENSE) 许可证开源。
