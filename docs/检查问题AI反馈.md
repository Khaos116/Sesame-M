# WebDAV 恢复与配置整包导入/导出全面审查反馈（复查版）

> 审查范围：`WebDavBackup.java`、`ConfigBundle.java`、`MiuixWebDavActivity.kt`、`MiuixSettingsActivity.kt`、`MiuixMainActivity.kt`、`ApplicationHook.java`、`AntFarm.java` 及相关实体/映射类（静态代码审查，未修改代码、未执行编译）。

---

## 一、实锤 Bug（需修复）

### 1. 【中高】WebDAV 恢复 / `pullAll` 后发送的重载广播已废弃，支付宝侧收不到

- **位置**：
  - `app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixWebDavActivity.kt`（L63-L68、L96-L99）
  - `app/src/main/java/io/github/aw1y2z/sesame/hook/ApplicationHook.java`（L1650-L1664、L2094-L2100）
- **原因**：
  1. `MiuixWebDavActivity` 仍在发送裸广播 `Intent("com.eg.android.AlipayGphone.sesame.restart")`，但宿主侧 `ApplicationHook` 已将控制命令合并到带令牌的受控通道 `ACTION_CONTROL`（通过 `HostBridge.send` 发送 `"restart"` / `"reloadConfig"`），不再注册旧 `...sesame.restart` 广播接收器，发送该广播属于死代码。
  2. 同步或恢复包含 `"app"`（`appConfig.json`）时，仅在模块 App 进程调用了 `AppConfig.load()`，未通过 `HostBridge.send(context, "reloadConfig", null, null, false)` 通知支付宝侧重载 `AppConfig`。
- **后果**：
  从 WebDAV 拉取覆盖或单范围恢复后，若用户不手动杀掉重启支付宝，运行中的支付宝进程不会重载新配置。
- **修复注意（频控限制）**：
  `ApplicationHook.controlRateLimited()` 对 `"restart"` 设有 10 秒最小间隔，因此在 `pullAll` 覆盖多个账号时**不能在循环内连发多次 `"restart"`**（第 2 次起会被限流丢弃），只需在业务配置有更新时调用一次 `HostBridge.send(this, "restart", null, null, false)`；若包含 `"app"`，再调用一次 `HostBridge.send(this, "reloadConfig", null, null, false)`（两者独立计时，互不冲突）。

---

## 二、轻度边界与注意项（按需处理）

### 2. 【轻度】`pullAll` 下载阶段只校验了 Zip 魔数，未预解包校验条目内容
- **位置**：`app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java`（L199-L200）
- **原因与后果**：`pullAll()` 在下载循环中对非 `app` 范围只校验了 `ConfigBundle.isBundle(bytes)`（前 4 字节 `PK`），未预校验 Zip 内部 JSON 合法性。若云端某个账号的 `.zip` 内部损坏，会在后续统一落盘循环时才抛异常，导致排在前面的 `"app"` 或其他账号已被覆盖，且 `MiuixWebDavActivity.sync()` 进入 `catch` 分支不会触发重载通知。

### 3. 【轻度】`MiuixWebDavActivity` 界面仍保留单账号选择入口
- **位置**：`app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixWebDavActivity.kt`（L189-L208）
- **说明**：页面下方仍保留「选择备份 / 恢复范围」单账号操作区；若明确只做全账号整机同步，可按需精简该区域。

---

## 三、全量配置与庄园「加饭卡 / 篱笆卡」还原能力确认

1. **业务配置与全量名称映射**：
   - `config_v2.json`（含 `modelFieldsMap` 内所有开关、数值、文本、`Select*` / `SelectAndCount*` 等配置）以及共享目录 31 个任务清单/映射、账号目录 9 个 `StringMapStore` 映射 + 好友表 `friend.json`（`UserIdMap`）均可正常进包与还原。
   - 运行期状态（`status.json`、`statistics.json`、`runtimeInfo.json`、`friendWatch.json`、`AutoBlackList.json`、`accountIndex.json`、`self.json`、`token_config.json`）已正确排除；首页账号列表直接扫描 `config/` 目录，新设备 `pullAll` 后可直接显示新增账号。
2. **庄园「小鸡乐园 | 兑奖（加饭卡、篱笆卡自动兑换）」**：
   - 配置项 `gameCenterBuyMallItem`、`gameCenterBuyMallItemList` 位于 `config_v2.json`，名称映射位于 `sesame-M/config/<uid>/gameCenterMallItem.json`（默认配置在根目录）。
   - **本地整包导入**：写入后立即执行 `Model.initAllModel()` + `ConfigPreload.prepare(uid)`（含 `GameCenterMallItemMap.load(userId)`），配置页无需跑任务即可直接显示加饭卡、篱笆卡名称与已勾选次数。
   - **WebDAV 拉取覆盖**：会同步写回 `config_v2.json` 与 `gameCenterMallItem.json`；`AntFarm` 执行时按配置次数兑换，且加饭卡受 `BIG_EATER_DAILY_LIMIT = 5` 上限保护。
   - **使用注意**：
     1. 源设备上的该账号必须至少成功运行过一次「乐园集市」查询（`getAllSkuInfo()`），磁盘才会生成 `gameCenterMallItem.json`；否则原目录本就没有名称映射文件。
     2. 在第 1 项旧广播问题修复前，通过 WebDAV 拉取覆盖后须**手动重启支付宝**才会让宿主进程按新配置执行兑换。

---

## 四、上一轮指出的 6 个问题复查状态（均已确认修复）

1. `WebDavBackup.validate("app")` 误杀 `agreementVersion` / `agreementAcceptedAt`：已放行整型数值，修复完成。
2. `friend.json`（`UserIdMap`）非扁平字符串被跳过：已支持一层扁平标量对象（`UserEntity` 全部字段为标量）并排除 `self.json`，修复完成。
3. 本地整包导入跳过 `ModelFields` 反序列化校验及失败提示不准确：已通过 `ConfigBundle.configOf()` 补齐校验并增加 `touched` 状态区分，修复完成。
4. `pullAll` 边下载边写盘：已改为先全部下载存入 `payloads` 再统一落盘，修复完成。
5. 空配置导出产出 0 条目空 Zip：已在 `ConfigBundle.write()` 拦截并报错，修复完成。
6. `pullAll` 拉取新账号后页面列表不刷新：已将 `accounts` 改为 `remember(activity.message)`，修复完成。
