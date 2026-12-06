# 署名与致谢

MonoKit 由 `cloudfl4re` 与 `FunnierStation` 共同开发，基于 [GNU General Public License v3.0](LICENSE) 发布。

## 开源组件与前置依赖

- **NeoForge**：Minecraft 1.21.1 模组加载与渲染事件框架。
- **Paper API**：Youer / Paper 服务端插件接口（`lib/api/`）。
- **Gradle & Shadow**：多模块构建与服务端命名空间重定位打包。
- **Iris Shaders**：按 Iris `1.8.14-beta.1` 公开 API 适配光影渲染通道（[Iris 项目](https://github.com/IrisShaders/Iris)）。
- **ArcLib / ArcWorld / ArcLib 3D / Shader Transformer**：客户端 UI 与 3D 世界面板前置（`lib/client/`）。
- **Netty & Kyori Adventure**：随插件分发的 WebSocket 网关与 MiniMessage 文本依赖，启动时解压至 `lib/monokit/`（清单见 `monokit-libraries.json`）。