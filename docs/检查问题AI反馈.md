# WebDAV 服务器同步与恢复问题反馈

检查范围：`app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java`、`app/src/main/java/io/github/aw1y2z/sesame/util/ConfigBundle.java`、`app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixWebDavActivity.kt` 的「保存到服务器（`pushAll`/`upload`）」与「服务器拉取覆盖本地（`pullAll`/`restore`）」。

## 1. 中等：WebDAV 拉取/恢复未做 `config_v2.json` 字段反序列化校验

- **位置**：
  - `app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java` 第 204–209 行（`pullAll`）、第 333–339 行（`restore`）
  - `app/src/main/java/io/github/aw1y2z/sesame/util/ConfigBundle.java` 第 252–262 行（`requireConfigV2`）
- **原因**：设置页本地导入（`MiuixSettingsActivity.kt` 第 135–142 行）会通过 `ConfigBundle.configOf(bytes)` 取出 `config_v2.json` 并用 `JsonUtil.copyMapper().readValue(..., Map<String, ModelFields>)` 校验字段能否反序列化；但 WebDAV 的 `pullAll` 和 `restore` 只调用了 `ConfigBundle.validate` / `ConfigBundle.read`，而 `ConfigBundle.requireConfigV2` 仅检查 `modelFieldsMap` 是否为 JSON 对象。
- **后果**：若云端整包（或旧版单文件）里的某个字段值类型损坏，WebDAV 会在未拦截的情况下直接覆盖本地 `config_v2.json`（虽有 `.prev.json` 快照），随后 `ConfigV2.load()` 解析失败时会触发重置兜底。

## 2. 中等：整包大小上限被 `WebDavBackup` 卡在 2 MiB，与 `ConfigBundle` 的 16 MiB 不一致

- **位置**：
  - `app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java` 第 37 行、第 203 行、第 253 行
  - `app/src/main/java/io/github/aw1y2z/sesame/util/ConfigBundle.java` 第 48–49 行
- **原因**：`ConfigBundle` 允许单条目 2 MiB、整包 16 MiB，但 `WebDavBackup` 的上传（`pack`）和下载（`pullAll` / `restore`）仍沿用单文件时期的 `MAX_CONFIG_BYTES = 2 * 1024 * 1024`。
- **后果**：当某账号的好友表 `friend.json` 等名称映射较多、打包后的 zip 超过 2 MiB 时，`pushAll` 会在中途抛 `"配置整包超过 2 MiB"` 并中断后续账号的上传。

## 3. 中等：`pullAll` 写盘阶段被「取消」时未提示哪些范围已被覆盖

- **位置**：`app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java` 第 213–230 行
- **原因**：写盘循环第 215 行调用 `checkCancelled()`。若已经写完前几个范围（例如 `app`、`default`）后用户点击取消，`checkCancelled()` 抛出 `"操作已取消"`，虽然 `MiuixWebDavActivity.sync` 会执行 `reloadLocal()` 通知宿主，但没有像第 227 行 `IOException` 那样在提示中附上 `"已覆盖本地：..."`。

## 4. 轻微：WebDAV 目录文件数超 1000 时整机拉取与测试连接都会报错

- **位置**：`app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java` 第 306 行
- **原因**：`listAll()` 硬限制目录内 `<d:response>` 超过 1000 个直接抛 `"WebDAV 文件过多"`。如果同一 WebDAV 目录长期使用「上传备份」（带时间戳增量文件）或存放了其它文件导致总数超 1000，`pullAll`、`probe`、`list` 都会无法使用。
- **补充**：`MiuixWebDavActivity.kt` 第 342 行确认弹窗文案只写了“覆盖本机同名账号的配置”，未提及云端若有 `app` 范围也会一并覆盖本机的 `appConfig.json`（含全局开关与协议同意记录）。
