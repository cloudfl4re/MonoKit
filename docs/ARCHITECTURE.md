# 架构说明

## 模块分层

- `src/common`：纯 Java 共享模型，包含灯光状态（含激光分束 / 光幕与按住频闪参数）、效果求值（常亮、频闪、呼吸、流动、HSV 渐变、摇头扫动与旋转、彩虹色）、UDP 编解码与光学几何数据。
- `src/server`：Bukkit 插件入口（`MonoKit`）、命令与补全（`MonoCommand` / `MonoCompletion`）、配置、事件监听（含灯光扳手与舞台绑定器）、舞台与设备管理、存档、WebSocket 与 UDP 服务。
- `src/client`：NeoForge 网络注册、像素模型、体素 DDA 遮挡（`BeamOcclusion`）、深度柔化聚光灯光束（`BeamRenderer`）、分束与光幕激光（`LaserRenderer`）、动态缓存地面光斑（`SurfaceLightMeshes` / `SurfaceLightRenderer`）、面板洗墙与光晕、镜头炫光及人物受光。
- `src/items`：双端共享的灯具 / 桁架方块与物品、`monokit:wrench`（灯光扳手）与 `monokit:stage_binder`（舞台绑定器）。
- `src/console`：控台模组 `MonoKit Console`（`dev.cloudfl4re.monokit.console`），通过 `ClientBridgeHook` 接入核心模组会话，在 ArcLib 中渲染控台 UI 并同步多开布局。

## 部署与包隔离

- 核心模组（`client` + `items` + `common`）装在服务端和全部玩家客户端，渲染与客户端网络仅在物理客户端运行。
- 服务端核心逻辑由 `plugins/MonoKit-Plugin` 运行；`MonoKit-Console` 仅操作员客户端按需安装。
- 服务端打包时由 Shadow 将业务和共享协议类重定位至 `dev.cloudfl4re.monokit.bukkit`（入口 `dev.cloudfl4re.monokit.bukkit.MonoKit`），避免与核心模组同名类冲突；Netty 和 Adventure 运行库随插件解压至 `lib/monokit/`。

## 线程与数据流

- WebSocket 网络线程只解析文本帧并写入容量 `256` 的指令队列。
- 插件主循环每 tick 最多消费 `32` 条指令，在主线程更新灯具、舞台、实体和存档；状态变化时生成不可变快照 JSON 推回网络线程。
- 玩家登录并注册 `monokit:bridge` 后，下一 tick 收到会话信息；客户端可通过 `monokit:sync` 按需请求重发会话、设备目录或切换回退通道。
- 观众端灯光状态采用 **UDP 优先 + `monokit:bridge` 自动回退**：UDP 可达时由 UDP 发送线程按固定周期推送可见灯具的 `RenderUpdate` 并维持独立时钟；服务端未开 UDP 端口、绑定失败或客户端握手超时时，自动切回 `monokit:bridge` 按 `revision` 增量同步并在本地按校准时钟平滑插值计算动画，UDP 恢复后自动切回。

## 实体映射与渲染通道

- 每个设备由 `ItemDisplay` 负责绘制、`Interaction` 负责点击交互，通过 PDC 写入的 `monokit:fixture_id` 等键在服务端、展示实体与客户端 UDP 动画之间建立映射。
- 客户端对粒子与模型启用 3 级 LOD 和硬件背面剔除。
- 原版模式走静态 `VertexBuffer` 直绘；Iris 光影模式由 `IrisFixturePass` 在场景深度合成后统一叠加发光镜面、光晕与光学效果，并对面板灯具附加稳定深度斜率偏移以减少 TAA 深度抖动。