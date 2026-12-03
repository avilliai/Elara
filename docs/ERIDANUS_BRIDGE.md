# Eridanus QQ 机器人联动桥接设计（Server Integration Guide）

`Elara` 内置了零额外依赖的 **Eridanus Bridge**（`xyz.apollodorus.elara.bridge.EridanusBridge`），当你在 Minecraft 服务器安装本模组后，只需开启 `config/elara.json` 中的 `bridge` 配置，即可与 `Eridanus`（`web/multi_platform_hub.py`）双向联动。

## 配置项（`config/elara.json`）

```json
"bridge": {
  "enabled": true,
  "oneBotWsUrl": "ws://127.0.0.1:8080/ws/onebot",
  "virtualGroupId": 333333,
  "adapterSource": "minecraft",
  "defaultQqId": 0,
  "httpEnabled": true,
  "httpHost": "127.0.0.1",
  "httpPort": 25580,
  "webhookUrl": "",
  "sharedSecret": "your-random-bridge-secret",
  "syncChatToEridanus": true,
  "syncEridanusToMc": true,
  "syncEventsToEridanus": true,
  "useEridanusBrainForChat": false
}
```

## 联动模式说明

### 模式 1：对接 Eridanus MultiPlatformHub（OneBot v11 WebSocket）
- 玩家在 Minecraft 中输入 `/elara bind <QQ号>` 将自己的 MC UUID 绑定到 QQ 账号（持久化于 `<world>/data/elara_qq_bindings.json`）。
- 玩家在游戏内聊天时，Elara 会构造与 `Eridanus/web/multi_platform_hub.py` 完全一致的标准 OneBot v11 `GroupMessageEvent`：
  - `group_id`: `333333`（Minecraft 虚拟群号，对应 WebUI `879886836` / Android `222222`）
  - `adapter_source`: `"minecraft"`
  - `user_id`: 玩家绑定的 QQ 号（用于共享 Eridanus 跨端上下文与长期记忆）
- 当 `useEridanusBrainForChat = true` 时，游戏内回复直接交由 Eridanus Hub 下发的 `send_group_msg` 驱动；否则由 Elara 本地 LLM 回复并同步事件给 Eridanus。

### 模式 2：Eridanus 插件调用 Minecraft 本地 HTTP API
开启 `httpEnabled = true` 后，Eridanus 侧插件可携带 `Authorization: Bearer <sharedSecret>` 请求以下接口：

- `GET /api/v1/health` — 健康检查与 WS 连接状态
- `GET /api/v1/status` — 在线玩家、QQ 绑定、Elara 血量/形态/坐标/好感度/当前活动
- `POST /api/v1/chat` — 从 QQ 向游戏内 Elara 发消息并同步获得她的回复：
  ```json
  { "sender": "群友昵称", "qq_user_id": 123456789, "message": "在挖矿吗？" }
  ```
- `POST /api/v1/command` — 让 QQ 指令安全触发 Elara 工具（含 `summon`、`say`、`follow_player`、`mine_ore`、`inspect_surroundings`、`unleash_astral_form` 等）：
  ```json
  { "tool": "follow_player", "args": {} }
  ```
- `GET /api/v1/memory` / `POST /api/v1/memory` — 读取或注入跨端情景记忆（`{"episode": "在QQ群里约定今晚一起打末影龙"}`）
- `GET /api/v1/bindings` / `POST /api/v1/bindings` — 查询或写入 MC UUID/玩家名 ↔ QQ 号绑定表（`{"player": "Steve", "qqId": 123456789}`）

### 模式 3：Outbound Webhook 事件推送
配置 `webhookUrl` 后，服务器关键事件（`player_join`、`player_death`、`player_chat`、`companion_reply`、`form_awakened`、`companion_downed`）会异步 POST 到 Eridanus 接收端，用于群内播报或记忆写入。
