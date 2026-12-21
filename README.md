# MonoKit

![Version](https://img.shields.io/badge/version-1.1.0-18181b?style=flat-square)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-2e7d32?style=flat-square)
![NeoForge](https://img.shields.io/badge/NeoForge-21.1.251-d97706?style=flat-square)
![Server](https://img.shields.io/badge/Server-Youer%20%2F%20Paper%201.21.1-2563eb?style=flat-square)
![Java](https://img.shields.io/badge/Java-21-b45309?style=flat-square)
[![License](https://img.shields.io/badge/License-GPL--3.0-1d4ed8?style=flat-square)](LICENSE)

Minecraft 1.21.1 舞台灯光控制系统。在服务器里搭建灯具和桁架，用游戏内控台多人调光，支持原版和 Iris 光影。

作者：`cloudfl4re`、`FunnierStation`

---

## 模块组成

| 模块 | 文件名 | 安装位置 | 作用 |
| --- | --- | --- | --- |
| 服务端插件（`server`） | `MonoKit-Plugin-1.1.0+mc1.21.1.jar` | 服务端 `plugins/` | 管理设备、舞台、命令权限、存档、WebSocket 控台服务和 UDP 广播 |
| 核心模组（`client` + `items` + `common`） | `MonoKit-1.1.0+mc1.21.1.jar` | 服务端和所有客户端 `mods/` | 注册灯具、桁架和工具物品，负责客户端灯光渲染与状态接收 |
| 控台模组（`console`） | `MonoKit-Console-1.1.0+mc1.21.1.jar` | 仅操作员客户端 `mods/` | 提供屏幕控台、3D 世界悬浮控台与多人共享布局 |

---

## 功能概览

### 灯具与桁架
- **Profile 聚光灯**：调节水平角 `pan`、俯仰角 `tilt`、开角和射程，光束遇方块遮挡并在接触面自然衰减。
- **Follow 跟随灯**：除手动角度外，可在控台选定 64 格内的在线玩家自动追光，目标离开范围或离线后自动熄灭。
- **Laser 激光灯**：支持分束（1–32 束，可调扇角、滚转角与线宽）和光幕两种形态，逐射线计算方块遮挡。
- **Q7 方灯 / Line 条灯**：支持立放、贴墙、吸顶以及横竖和上中下三槽位（`top` / `middle` / `bottom`）切换，带面板发光、洗墙和光晕效果。
- **Truss 桁架**：提供 1–4 格直线桁架与三角转角桁架，可任意方向拼接、整体拆除，不遮挡灯光射线。

### 渲染与光影兼容
- 灯光射线避开透明方块，并对楼梯、半砖、栅栏等复杂方块的实际碰撞盒做遮挡计算。
- 聚光灯光束按场景深度做边缘柔化，减少穿透和硬切边。
- 原版和 Iris 光影均支持发光镜面、光束、激光、光晕和人物受光。

### 多舞台与控台
- **最多 64 个独立舞台**：用 `舞台绑定器`（`monokit:stage_binder`）右键灯具加入舞台，潜行右键移出并熄灭。各舞台的参数、延迟、流动顺序、轮播和最多 128 个场景预设互不干扰。
- **屏幕与 3D 世界控台**：按 **G** 打开控台，最多同时放置 8 个 3D 世界控台，支持位置记忆、锁定防误拖和管理员间共享同步。
- **灯光效果**：支持常亮、呼吸、流动（正向、反向、中心扩散、中心汇聚）、频闪、按住频闪（关灯或轮播待机时也能立即爆闪，按操作员会话隔离）、HSV 色相渐变，以及左右扫、上下扫、转圈运动。

### 连接与安全
- **8 位控台密钥**：WebSocket 首帧校验 `websocket.secret` 或自动生成的 8 位密钥（忽略大小写和 `-`）；同 IP 60 秒内连续失败 10 次触发限流。
- **记住密钥与自动重连**：首次输入密钥连上后，客户端按服务器地址保存凭据，重启或服务器重载后自动重连；执行 `/monokit console` 也会直接下发地址和密钥。
- **认证 UDP 广播**：状态包带 HMAC-SHA256 签名与防重放校验。`udp.public-host` 留空时，客户端沿用当前游戏服务器地址。

---

## 安装

### 运行环境
- **Java**：Java 21
- **服务端**：Youer 1.21.1（NeoForge `21.1.251` + Paper/Bukkit 插件环境）
- **客户端前置 Mod**：`ArcLib`、`ArcWorld`、`ArcLib 3D`、`Shader Transformer`（开光影时安装对应版本的 `Iris`）

### 步骤
1. 停服，按「模块组成」表把对应的 Jar 放到服务端和客户端目录。
2. 启动服务端。插件会在 `plugins/MonoKit/` 下生成 `config.yml`、`messages.json` 和 `data/console-key.txt`。
3. 升级插件版本时，先删除服务端 `plugins/.paper-remapped/` 再重启。

---

## 快速上手

1. 在服务端启动日志中查看 8 位控台密钥；或者进服后以 OP 身份执行 `/monokit console`，直接把地址和密钥下发到客户端。
2. 按 **G** 打开控台，在「连接」页填写 WebSocket 地址和控台密钥。连接成功后会自动记住，下次进服自动连上。
3. 在「舞台」卡片新建舞台，领取 `舞台绑定器`；用 `/monokit give <类型>` 拿灯具放进世界，用绑定器右键灯具接入舞台。
4. 手持 `灯光扳手`（`monokit:wrench`）右键 Q7 或 Line，可原地切换横竖、贴墙/吸顶/立放和槽位。

### 上传和播放演出

1. 桌面控台连接服务器，选择工程对应的舞台，在「预编译演出」里点「上传到服务器」。收到成功提示后，演出已写入插件的 `data/shows/` 目录，重启后仍能调用。配乐文件留在桌面端。
2. 在游戏里按 **G**，选择同一个舞台，打开「演出」页，点击演出旁的「播放」。可以暂停、继续、从头播放、拖动进度条，或向前、向后调整 10 毫秒、100 毫秒、1 秒或 10 秒。画面按服务器 tick 更新。
3. 桌面端也可在「服务器播放」模式操作同一条时间轴。关闭桌面端、游戏控台或上传者离线后，插件继续播放灯光。每个舞台同时播放一场演出，切换演出会停止该舞台上的上一场。
4. 演出结束时保留最后一帧。点「停止」恢复常规灯光，然后可以更新同一工程的服务器版本，或在游戏控台里双击确认删除。编辑工程后需要重新上传才能更新服务器版本。

服务器只接收当前舞台的灯具和场景。演出库最多 128 场，每场最多 6 小时、压缩后 16 MiB，所有演出的时间轴索引共用 256 MiB 的估算容量。上传中断或校验失败时，原版本保持不变。

---

## 配置参考（`config.yml`）

| 配置项 | 默认值 | 说明与范围 | 生效方式 |
| --- | --- | --- | --- |
| `websocket.bind` | `0.0.0.0` | 本地监听的 IPv4 地址 | 需重启 |
| `websocket.port` | `2500` | WebSocket 端口（`1024–65535`），仅开放 `/ws` | 需重启 |
| `websocket.public-url` | `ws://127.0.0.1:2500/ws` | 客户端连接的地址，填 `ws://` 或 `wss://`，路径保持 `/ws` | `/monokit reload` |
| `websocket.secret` | `""` | 控台密钥（1–64 个非空白字符）；留空则自动生成并存放在 `data/console-key.txt` | `/monokit reload` |
| `udp.bind` | `0.0.0.0` | UDP 本地监听地址 | 需重启 |
| `udp.port` | `2300` | UDP 监听端口（`1024–65535`） | 需重启 |
| `udp.public-host` | `""` | 客户端连接 UDP 用的域名或 IP；留空则沿用当前游戏服务器地址 | `/monokit reload` |
| `udp.public-port` | `2300` | 客户端连接的 UDP 端口（`1–65535`），有端口映射时填公网端口 | `/monokit reload` |
| `fixtures.view-range` | `128` | 观众同步距离，单位格（`16–256`） | `/monokit reload` |
| `fixtures.limit` | `4096` | 服务端灯具与桁架记录总数上限（`256–4096`） | `/monokit reload` |

---

## 命令与权限

主命令 `/monokit`（简写 `/mk`），支持 Tab 补全：

| 命令 | 说明 |
| --- | --- |
| `/monokit give <类型> [玩家] [数量]` | 发放灯具、桁架或 `wrench`（数量 `1–64`） |
| `/monokit place <类型> <世界> <x> <y> <z> [朝向]` | 在指定坐标和朝向放置设备 |
| `/monokit console [玩家]` | 为自己或指定在线玩家打开控台，并下发连接地址和控台密钥 |
| `/mk show list` | 列出舞台、演出名称、时长及可直接使用的播放命令 |
| `/mk show play <舞台> <演出ID> [毫秒]` | 开始或继续播放，传入 `0` 从头播放。舞台可用名称或 UUID |
| `/mk show pause <舞台> <演出ID>` | 暂停并定格当前灯光 |
| `/mk show seek <舞台> <演出ID> <毫秒>` | 跳到指定时间，例如 `30000` 为第 30 秒 |
| `/mk show nudge <舞台> <演出ID> <毫秒>` | 在当前位置微调，例如 `-5000` 快退 5 秒，`1000` 快进 1 秒 |
| `/mk show stop <舞台> <演出ID>` | 停止演出并恢复常规灯光 |
| `/monokit status` | 查看已注册设备数、在线 UDP 观众数、网关和端口状态 |
| `/monokit reload` | 重载 `config.yml`、`messages.json` 和控台密钥 |

- `monokit.admin`（默认 `op`）：使用 `/monokit` 命令并领取舞台绑定器。
- `monokit.build`（默认 `op`）：放置、拆除设备，以及使用扳手和舞台绑定器。

---

## 从源码构建

构建前在 `lib/` 下准备以下本地依赖（路径见各子模块 `build.gradle`）：

- `lib/api/`：`paper-api-1.21.1.jar`、`iris-neoforge-1.8.14-beta.1+mc1.21.1.jar`
- `lib/client/`：`arclib-1.21.1-neoforge-1.0.0.jar`、`arclib-3d-1.21.1-neoforge-1.0.0.jar`、`arcworld-1.21.1-neoforge-1.0.0.jar`、`shader-transformer-1.21.1-neoforge-0.1.0-SNAPSHOT.jar`

使用 Java 21 构建三个模块：

```powershell
.\gradlew.bat :client:clean :console:clean :server:clean assemble
```

输出文件：
- `client/build/libs/MonoKit-1.1.0+mc1.21.1.jar`
- `console/build/libs/MonoKit-Console-1.1.0+mc1.21.1.jar`
- `server/build/libs/MonoKit-Plugin-1.1.0+mc1.21.1.jar`

其他脚本：
- 从 `models/` 重新导出客户端几何与贴图：`python scripts/import-models.py`
- 构建 `web/` 示例前端：`npm --prefix web run build`

---

## 相关文档

- 产品概览：[PRODUCT.md](PRODUCT.md)
- 控台设计：[DESIGN.md](DESIGN.md)
- 架构说明：[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- 通信协议：[docs/PROTOCOL.md](docs/PROTOCOL.md)
- 像素模型导出：[models/README.md](models/README.md)
- 署名与致谢：[CREDITS.md](CREDITS.md)
- 开源协议：[LICENSE（GNU GPL v3.0）](LICENSE)

---

## 开源协议

本项目基于 [GNU General Public License v3.0](LICENSE) 发布。
