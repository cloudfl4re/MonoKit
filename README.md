# MonoKit

![Version](https://img.shields.io/badge/version-1.2.0-18181b?style=flat-square)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-2e7d32?style=flat-square)
![NeoForge](https://img.shields.io/badge/NeoForge-21.1.251-d97706?style=flat-square)
![Server](https://img.shields.io/badge/Server-Youer%20%2F%20Paper%201.21.1-2563eb?style=flat-square)
![Java](https://img.shields.io/badge/Java-21-b45309?style=flat-square)
[![License](https://img.shields.io/badge/License-GPL--3.0-1d4ed8?style=flat-square)](LICENSE)

Minecraft 1.21.1 舞台灯光、扩声与烟火控制系统，涵盖舞台灯光、空间扩声音响、麦克风、六类烟火设备、服务端预编译演出及 3D 场馆导出。核心模组、烟火设备和两个控台已合并为一套产物。

作者：`cloudfl4re`、`FunnierStation`

---

## 模块组成

| 模块 | 文件名 | 安装位置 | 作用 |
| --- | --- | --- | --- |
| 服务端插件（`server`） | `MonoKit-Plugin-1.2.0+mc1.21.1.jar` | 服务端 `plugins/` | 唯一服务端插件，管理灯具、音响、麦克风、舞台、命令权限、数据持久化、WebSocket 控台服务、UDP / `monokit:bridge` 同步、服务端演出库播放，并通过内置桥接联动合并后的烟火模组 |
| 核心模组（`client`） | `MonoKit-1.2.0+mc1.21.1.jar` | 服务端和所有客户端 `mods/` | 同一文件注册 MonoKit 灯具、桁架、音响、麦克风、工具物品和 MonoPyro 六类烟火设备，负责灯光与烟火客户端渲染、空间音频、烟火同步以及 UDP 优先 + `monokit:bridge` 自动回退 |
| 控台模组（`console`） | `MonoKit-Console-1.2.0+mc1.21.1.jar` | 仅操作员客户端 `mods/` | 同一文件提供灯光、音响、麦克风、烟火控台、多人共享 3D 世界悬浮控台和 `/mkc` 3D 场馆导出，内置 `ArcLib`、`ArcLib 3D`、`ArcWorld`、`Shader Transformer` 与 `Rhino` |

---

## 功能概览

### 灯具与桁架
- **Profile 聚光灯**：调节水平角 `pan`、俯仰角 `tilt`、开角和射程，光束遇方块遮挡并在接触面自然衰减。
- **Follow 跟随灯**：除手动角度外，可在控台选定 64 格内的在线玩家自动追光，目标离开范围或离线后自动熄灭。
- **Laser 激光灯**：支持分束（1–32 束，可调扇角、滚转角与线宽）和光幕两种形态，逐射线计算方块遮挡。
- **Q7 方灯 / Line 条灯**：支持立放、贴墙、吸顶以及横竖和上中下三槽位（`top` / `middle` / `bottom`）切换，带面板发光、洗墙和光晕效果。
- **Truss 桁架**：提供 1–4 格直线桁架与三角转角桁架，可任意方向拼接、整体拆除，不遮挡灯光射线。
- 手持 `灯光扳手`（`monokit:wrench`）右键可现场调整灯具朝向/吸附或音响声道/开关。

### 烟火设备
- **喷火机、三头喷火机、冷火花机、喷烟机、烟花机和彩带机**：保留 MonoPyro 的参数、分组、频道、指令和 GPU 烟火效果，资源 ID 继续使用 `monopyro:`。
- **烟火舞台绑定器**（`monopyro:pyro_binder`）：右键单台绑定或转移，潜行右键解绑。左键设置选区起点，再右键对角方块批量绑定已加载烟火设备，潜行左键取消。

### 舞台扩声与麦克风
- **音响（`speaker`、`short_speaker`、`long_speaker`、`stack_speaker`、`sub_speaker`）**：搭配可选模组 `VideoPlayer` 自动或手动绑定观影区屏幕音频流；客户端通过自研 OpenAL 空间音频引擎处理左/右/二合一单声道（`left` / `right` / `mono`）、增益（`0–200%`）、最大听距（`8–192` 格）与房间混响。其中 `sub_speaker` 为 `2×1×1` 双 18 寸超低音箱，内置 100 Hz 四阶 Linkwitz-Riley 自动高低分频协同（同流有低音箱时全频音响自动高切）、准全向扩散、自动过滤舞台麦克风流以及双纸盆实时冲程动画。若客户端安装 `Sound Physics Remastered`，将自动启用物理声学处理。右键音响开关、潜行右键切换声道，也可通过灯光扳手或 `/monokit speaker` 调整。
- **麦克风（`mic_stand` 落地麦克风、`handheld_mic` 无线麦克风）**：搭配可选模组 `Simple Voice Chat`，将绑定舞台的发言经由同舞台音响扩声给范围内观众。落地麦支持右键占麦/离麦（离开麦架范围自动释放）、潜行右键切换耳返；无线麦支持右键开/闭麦、潜行右键切换耳返、副手持舞台绑定器右键绑舞台。游戏内控台与 `/monokit mic` 支持开关、锁定禁用、强制断麦与拾音增益（`0–200%`）。

### 渲染与光影兼容
- 灯光射线避开透明方块，并对楼梯、半砖、栅栏等复杂方块的实际碰撞盒做遮挡计算。
- 聚光灯光束按场景深度做边缘柔化，减少穿透和硬切边。
- 原版和 Iris 光影均支持发光镜面、光束、激光、光晕和人物受光。

### 多舞台、游戏内控台与场馆导出
- **最多 64 个独立舞台**：用 `舞台绑定器`（`monokit:stage_binder`）右键单台设备加入舞台，也可以左键和右键选择两个对角批量绑定。潜行右键移出单台设备，灯具同时熄灭。各舞台的参数、延迟、流动顺序、轮播和最多 128 个场景预设互不干扰。
- **屏幕与 3D 世界控台**：按 **G** 打开控台，最多同时放置 8 个 3D 世界悬浮控台，支持位置记忆、锁定防误拖和管理员间共享同步。面板页签覆盖聚光灯、激光、Q7 方灯、Line 条灯、跟随灯、音响、麦克风与演出控制。
- **灯光效果**：支持常亮、呼吸、流动（正向、反向、中心扩散、中心汇聚）、频闪、按住频闪（关灯或轮播待机时也能立即爆闪，按操作员会话隔离）、HSV 色相渐变，以及左右扫、上下扫、转圈运动。
- **客户端 3D 场馆导出（`/mkc`）**：操作员在游戏内框选建筑区域后，可导出场馆 JSON 与贴图图集，供桌面控制台和 `MonoKit-Console` 进行 3D 预览、舞台映射与离线预演排期。

### Mono 烟火桥接联动
- 核心模组已内置 MonoPyro 设备和 `MonoPyroBridge`，插件会自动发现桥接，无需额外安装 MonoPyro 核心模组。
- 两端双向同步舞台目录（创建、重命名、删除舞台实时联动），并支持通过桌面控制台远程调节烟火参数、单次点放、按住持续喷射、操控六列通道模式与节奏、重命名/分组以及发放烟火绑定器。
- 为防误触，烟火设备的安装方式与喷射方向在远程控台侧保持锁定，仅允许在游戏内修改。
- 服务端演出播放时可按时间轴同步驱动当前舞台的灯光与烟火设备。

### 传输、连接与安全
- **WebSocket 控台通道**：首帧校验 `websocket.secret` 或自动生成的 8 位密钥（忽略大小写和 `-`）；同 IP 60 秒内连续失败 10 次触发限流。启用 `permessage-deflate` 压缩；在线玩家快照按名称排序并省略原始坐标。客户端首次连接成功后自动记住凭据，支持断线与重载后自动重连；执行 `/monokit console` 也会直接下发地址和密钥。
- **观众渲染传输（UDP 优先 + `monokit:bridge` 自动回退）**：UDP 状态包带 HMAC-SHA256 签名与防重放校验；`udp.public-host` 留空时沿用当前游戏服务器地址。当 `udp.enabled: false`、UDP 端口未放行或握手超时时，自动回退至 Minecraft 原生插件通道 `monokit:bridge` 按 revision 增量同步。

---

## 安装

### 运行环境
- **Java**：Java 21
- **服务端**：Youer 1.21.1（NeoForge `21.1.251` + Paper/Bukkit 插件环境）
- **观众客户端**：只需安装 `MonoKit-1.2.0+mc1.21.1.jar`，无强制前置 Mod。按需选装：
  - `Iris`：光影兼容
  - `VideoPlayer`：音响屏幕音频流
  - `Simple Voice Chat`：麦克风语音扩声
  - `Sound Physics Remastered`：音响物理声学混响
- **操作员客户端**：额外安装 `MonoKit-Console-1.2.0+mc1.21.1.jar` 即可。该 Jar 已通过 Jar-in-Jar 内置 `ArcLib`、`ArcLib 3D`、`ArcWorld`、`Shader Transformer` 和 `Rhino`，无需单独下载。

### 步骤
1. 停服，将 `MonoKit-Plugin` 放入服务端 `plugins/`，将 `MonoKit` 放入服务端和所有玩家客户端 `mods/`，操作员客户端另放 `MonoKit-Console`。
2. 启动服务端。插件会在 `plugins/MonoKit/` 下生成 `config.yml`、`messages.json` 和 `data/console-key.txt`。
3. 升级插件版本时，先删除服务端 `plugins/.paper-remapped/` 再重启。

---

## 快速上手

1. 在服务端启动日志中查看 8 位控台密钥；或者进服后以 OP 身份执行 `/monokit console`，直接把地址和密钥下发到客户端。
2. 按 **G** 打开控台，在「连接」页填写 WebSocket 地址和控台密钥。连接成功后会自动记住，下次进服自动连上。
3. 新建舞台并领取 `舞台绑定器`；用 `/monokit give <类型>` 拿灯具、音响或麦克风放进世界，用绑定器右键接入舞台。
4. 手持 `灯光扳手`（`monokit:wrench`）右键 Q7 或 Line 可原地切换横竖、贴墙/吸顶/立放和槽位；右键音响可切换声道，潜行右键开关静音。

### 用舞台绑定器框选设备

按 **G** 打开控台，在连接页目标舞台旁点击「绑定工具」。此前领到的绑定器可以直接使用，目标取自手上这把工具，即使控台已切换舞台也不会改变。使用工具需要 `monokit.build` 权限，无需输入命令。

1. 主手拿绑定器，左键点击一个方块设置起点。再次左键可改选起点。
2. 右键点击同一世界的对角方块，立即将两个角之间的长方体内的设备接入目标舞台，包含边界。原属其他舞台的设备会转入。聊天栏会显示新增、转入和此前已绑定的数量。
3. 提交前可以潜行左键点击方块或切换快捷栏取消。完成后恢复单点操作。没有选区时右键绑定单台设备，潜行右键解绑单台设备。无线麦克风仍按原来的双手方式绑定。

框选支持聚光灯、跟随灯、激光、Q7、Line、五种音响和落地麦架。多格设备只要有一格在范围内就计入一次。桁架、手持物品和烟火设备不参与，烟火设备请使用烟火舞台绑定器。

单次最多覆盖 1024 个区块。已登记的设备按存档位置匹配。对于复制到世界中尚未登记的设备，只有已加载区块中的设备才会被发现，框选不会加载区块。新增记录会检查 `fixtures.limit`，超限时整批取消。框选与 `/mkc` 场馆导出的选区相互独立。

WorldEdit 的 `//set air` 以及其他直接清空方块的操作会在已加载区块的下一次检查中移除对应资产和显示实体，不会在区块重载后恢复。检查不加载新区块。

### 上传和播放演出

1. 桌面控制台（`monokit-console`）连接服务器，选择工程对应的舞台，在「预编译演出」里点击「上传到服务器」。收到成功提示后，演出已写入插件的 `data/shows/` 目录，重启后仍可调用。配乐文件留在桌面端。
2. 在游戏里按 **G**，选择同一个舞台，打开「演出」页，点击演出旁的「播放」。支持暂停、继续、从头播放、拖动进度条，或向前、向后微调 10 毫秒、100 毫秒、1 秒或 10 秒。画面按服务器 tick 更新。
3. 桌面端也可在「服务器播放」模式操作同一条时间轴。关闭桌面端、游戏控台或上传者离线后，插件会继续按时间轴驱动灯光与已绑定的 MonoPyro 烟火设备。每个舞台同时播放一场演出，切换演出会停止该舞台上的上一场。
4. 演出结束时保留最后一帧。点「停止」恢复常规灯光，然后可以更新同一工程的服务器版本，或在游戏控台里双击确认删除。编辑工程后需要重新上传才能更新服务器版本。

服务器只接收当前舞台的灯具、场景快照与 MonoPyro 烟火设备。演出库最多 128 场，每场最长 6 小时、压缩后 16 MiB，所有演出的时间轴索引共用 256 MiB 的估算容量。上传中断或校验失败时，原版本保持不变。

---

## 配置参考（`config.yml`）

| 配置项 | 默认值 | 说明与范围 | 生效方式 |
| --- | --- | --- | --- |
| `websocket.bind` | `0.0.0.0` | 本地监听的 IPv4 地址 | 需重启 |
| `websocket.port` | `2500` | WebSocket 端口（`1024–65535`），仅开放 `/ws` | 需重启 |
| `websocket.public-url` | `ws://127.0.0.1:2500/ws` | 客户端连接的地址，填 `ws://` 或 `wss://`，路径保持 `/ws` | `/monokit reload` |
| `websocket.secret` | `""` | 控台密钥（1–64 个非空白字符）；留空则自动生成并存放在 `data/console-key.txt` | `/monokit reload` |
| `udp.enabled` | `true` | 是否启用 UDP 优先通道；设为 `false` 或不可达/握手超时时自动回退至 `monokit:bridge` 按 revision 增量同步 | 需重启 |
| `udp.bind` | `0.0.0.0` | UDP 本地监听地址 | 需重启 |
| `udp.port` | `2300` | UDP 监听端口（`1024–65535`） | 需重启 |
| `udp.public-host` | `""` | 客户端连接 UDP 用的域名或 IP；留空则沿用当前游戏服务器地址 | `/monokit reload` |
| `udp.public-port` | `2300` | 客户端连接的 UDP 端口（`1–65535`），有端口映射时填公网端口 | `/monokit reload` |
| `fixtures.view-range` | `128` | 观众同步距离，单位格（`16–256`） | `/monokit reload` |
| `fixtures.limit` | `4096` | 服务端灯具与桁架记录总数上限（`256–4096`） | `/monokit reload` |

---

## 命令与权限

### 服务端命令 `/monokit`（简写 `/mk`，支持 Tab 补全）

| 命令 | 说明 |
| --- | --- |
| `/monokit give <类型> [玩家] [数量]` | 发放灯具、桁架、音响、麦架或 `wrench`（数量 `1–64`） |
| `/monokit place <类型> <世界> <x> <y> <z> [朝向]` | 在指定坐标和朝向放置设备 |
| `/monokit console [玩家]` | 为自己或指定在线玩家打开控台，并下发连接地址和控台密钥 |
| `/monokit speaker <info \| channel [left\|right\|mono] \| toggle \| bind <auto\|区域/屏幕> \| gain <0-200> \| range <8-192>>` | 对准音响方块查看信息、切换声道、静音开关、绑定屏幕、调整增益与最大听距 |
| `/monokit mic <give <舞台> [玩家] [名称] \| bind <舞台\|clear> \| toggle \| monitor \| lock \| kick \| gain <0-200>>` | 发放无线麦克风，或对准麦架 / 手持无线麦绑定舞台、开关、切换耳返、锁定禁用、强制断麦与设置增益 |
| `/mk show list` | 列出舞台、演出名称、时长及可直接使用的播放命令 |
| `/mk show play <舞台> <演出ID> [毫秒]` | 开始或继续播放，传入 `0` 从头播放。舞台可用名称或 UUID |
| `/mk show pause <舞台> <演出ID>` | 暂停并定格当前演出 |
| `/mk show seek <舞台> <演出ID> <毫秒>` | 跳到指定时间，例如 `30000` 为第 30 秒 |
| `/mk show nudge <舞台> <演出ID> <毫秒>` | 在当前位置微调，例如 `-5000` 快退 5 秒，`1000` 快进 1 秒 |
| `/mk show stop <舞台> <演出ID>` | 停止演出并恢复常规灯光 |
| `/monokit status` | 查看已注册设备数、在线 UDP 观众数、网关和端口状态 |
| `/monokit reload` | 重载 `config.yml`、`messages.json` 和控台密钥 |

### 客户端场馆导出命令 `/mkc`（仅操作员客户端 `MonoKit-Console`）

| 命令 | 说明 |
| --- | --- |
| `/mkc tool` | 开关圈地模式（空手或手持木棍，左键设 `Pos1` 作为原点，右键设 `Pos2`） |
| `/mkc pos1` / `/mkc pos2` | 以准星所指方块（或脚下位置）设为选区端点 |
| `/mkc info` | 查看当前选区尺寸、体素数与导出目录 |
| `/mkc clear` | 清空选区并关闭圈地模式 |
| `/mkc export [名称]` | 异步导出选区场馆 JSON 与贴图图集至桌面端 `scenes/` 目录 |
| `/mkc exportdir [路径\|auto]` | 查看、手动指定或恢复自动识别的导出目录 |

### 权限
- `monokit.admin`（默认 `op`）：使用 `/monokit` 命令并领取舞台绑定器。
- `monokit.build`（默认 `op`）：放置、拆除设备，以及使用扳手和舞台绑定器。
- `monokit.mic`（默认 `true`）：使用 MonoKit 舞台麦克风与手持无线麦。

---

## 从源码构建

构建前在 `lib/` 下准备以下本地依赖（路径见各子模块 `build.gradle`）：

- `lib/api/`：
  - `paper-api-1.21.1.jar`
  - `iris-neoforge-1.8.14-beta.1+mc1.21.1.jar`
  - `VideoPlayer-NeoForge-1.21.1-2.0.4.jar`
  - `voicechat-api-2.5.36.jar`
  - `sound-physics-remastered-neoforge-1.21.1-1.5.1.jar`
- `lib/client/`（构建 `console` 并打包 Jar-in-Jar 时使用）：
  - `arclib-1.21.1-neoforge-1.0.0.jar`
  - `arclib-3d-1.21.1-neoforge-1.0.0.jar`
  - `arcworld-1.21.1-neoforge-1.0.0.jar`
  - `shader-transformer-1.21.1-neoforge-0.1.0-SNAPSHOT.jar`

使用 Java 21 构建并检查三个模块：

```powershell
# Windows
.\gradlew.bat :client:clean :console:clean :server:clean assemble
# 完整验证（含 check，与 GitHub Actions CI 一致）
.\gradlew.bat :client:clean :console:clean :server:clean assemble check --no-daemon
```

```bash
# Linux / macOS
./gradlew :client:clean :console:clean :server:clean assemble check --no-daemon
```

输出文件：
- `client/build/libs/MonoKit-1.2.0+mc1.21.1.jar`
- `console/build/libs/MonoKit-Console-1.2.0+mc1.21.1.jar`
- `server/build/libs/MonoKit-Plugin-1.2.0+mc1.21.1.jar`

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
