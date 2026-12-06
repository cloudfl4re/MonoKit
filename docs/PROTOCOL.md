# 通信协议

适用于 Minecraft 1.21.1（Youer 服务端插件 + NeoForge 21.1.251 客户端）。控台使用 JSON WebSocket，观众端灯光状态使用认证 UDP，会话引导与设备目录通过 Minecraft 插件消息同步。

协议版本：JSON 管理报文 `1`，UDP 报文 `1`，Minecraft 会话报文 `3`。

## WebSocket

- **地址**：默认监听 `0.0.0.0:2500`，控台默认连接 `ws://127.0.0.1:2500/ws`。`Host` 接受合法 IP 或域名，其余 HTTP 路径返回 `404`。
- **首帧认证**：建立连接后第一帧必须发送 `{"op":"auth","token":"<8 位控台密钥>"}`。密钥来自 `websocket.secret` 或自动生成的 `plugins/MonoKit/data/console-key.txt`，比对时忽略大小写和 `-`。
- **认证结果**：通过后返回 `{"type":"authenticated","version":1,"sessionId":"..."}` 并开始推送 `state` 快照；失败或未认证发消息会返回 `{"type":"auth_failed","version":1}`，并以关闭码 `4001` 断开。
- **限流与上限**：同 IP 60 秒内连续认证失败 10 次触发限流；单条消息上限 `262144` 字节；每连接每秒最多处理 `80` 条请求。

请求格式：

```json
{
  "version": 1,
  "requestId": "调用方生成的关联 ID",
  "op": "fixture.patch",
  "data": {
    "ids": ["灯具 UUID"],
    "patch": {"enabled": true, "color": 16711680, "intensity": 0.8}
  }
}
```

常用 `op` 包括：
- 舞台：`stage.create`、`stage.rename`、`stage.delete`、`stage.giveBinder`
- 设备：`fixture.patch`、`fixture.rename`
- 分组：`group.save`、`group.delete`
- 场景：`scene.save`、`scene.rename`、`scene.delete`、`scene.apply`
- 控台布局：共享控台实例同步

### 灯光参数

| 字段 | 类型与范围 |
| --- | --- |
| `enabled` | boolean |
| `color` | 整数，`0–16777215`（`0xRRGGBB`） |
| `intensity` | `0–1` |
| `pan` | `-180–180`（度） |
| `tilt` | `-90–90`（度） |
| `angle` | `0.1–90`，光束完整开角（度） |
| `length` | `1–64`，射程（格） |
| `fanAngle` | 激光扇面开角（度） |
| `fanRoll` | 激光扇面滚转角（度） |
| `beamCount` | `1–32`，激光束数 |
| `thickness` | 激光线宽 |
| `laserSheet` | boolean，光幕开关 |
| `holdStrobe` | boolean，按住频闪开关 |

## Minecraft 插件消息

- 通道 `monokit:bridge`：客户端注册可选 `playToClient` JSON 载荷并在登录时上报支持。
- 通道 `monokit:sync`：客户端按需请求重发会话（`0`）或周围设备目录（`1`）。

会话下发示例（`udp.public-host` 留空时，客户端沿用当前游戏服务器地址）：

```json
{"type":"session","version":3,"id":"会话 UUID","key":"32 字节随机密钥的 Base64","host":"","port":2300,"ws":"ws://127.0.0.1:2500/ws","lastClientSequence":-1}
```

## UDP 报文

所有数值采用大端字节序，浮点数为 IEEE 754 float32，单包上限 `1200` 字节。

| 偏移 | 长度 | 含义 |
| --- | --- | --- |
| 0 | 4 | Magic `0x4d4b4d43`（ASCII `MKMC`） |
| 4 | 1 | 版本，固定 `1` |
| 5 | 1 | 类型：`HELLO=1`、`ACK=2`、`STATE=3`、`HELLO_EXT=4` |
| 6 | 16 | 会话 UUID（高 64 位、低 64 位） |
| 22 | 8 | 发送序号 `sequence`（int64） |
| 30 | 8 | 发送时间戳，Unix 毫秒（int64） |
| 38 | 可变 | 载荷 |
| 末尾 | 16 | HMAC-SHA256 前 16 字节校验标签 |

- 客户端每秒发送 `HELLO` 或 `HELLO_EXT` 维持心跳。
- 服务端按 64 位滑动窗口校验防重放，仅向在线观众推送附近可见灯具的 `RenderUpdate`（支持 81 字节兼容格式与 106 字节扩展格式）。