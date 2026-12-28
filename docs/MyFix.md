# MyFix：合并 fork 代码到本地的规则与背景

本页只放长期规则和背景资料，**不记录变更日志**；每次合并/修复/新增的记录一律写进 [CHANGELOG.md](../CHANGELOG.md)。新增功能、修复及代码对照主要参考 AG（`E:\Work\Sesame-AG`）、XU（`E:\Work\Xu`）和 VoltX-Next（`E:\Work\VoltX-Next`）；GR2026（`E:\Work\Gr\Sesame-GR2026`）是旧版本，基本不再更新，仅按需作历史对照。背景资料（GR2026 `MyUtils.java` 的完整拆解）放在文末「附录」，供历史合并对照。

本机日志目录约定：用户所说的“TG目录”固定指 `C:\Users\USER\Downloads\Telegram Desktop`，运行日志和抓包日志默认到这里按文件名查找。

## 硬性规则：每次改代码、合并代码、写新代码都要检查

以下规则是长期约束，合并上游代码、修 bug 或新增功能时都必须执行。每次合并必查 GMT+8、JSON 创建、JSON 读取三项，覆盖自动合并成功的新增/修改文件，逐项处理并记录结果；具体检查要求见 [AGENTS.md](../AGENTS.md) 的「每次合并必查」章节。

1. **时间必须按 GMT+8，不能用裸 `Calendar.getInstance()` / 系统默认时区**。用 `MyUtils.getInstance()` 替代 `Calendar.getInstance()`。背景：GR 自己的代码里也反复出现这个 bug（用户不在 GMT+8 时区跑设备时，跨天判断、定时任务会全部错位），Sesame-M 这边已经排查修过好几处（`FriendWatch.needUpdateAll()`、`ApplicationHook` 的 `dayCalendar`/`setWakenAtTimeAlarm`/`updateDay` 等，见 CHANGELOG.md 2026-09-12 记录）。当前 `TimeUtil` 的日历已显式使用 GMT+8；历史记录中的未统一描述不代表当前状态。仍需检查调用链中的日期格式化、解析与跨天判断，服务端 UTC/带偏移时间须按协议解析，不能机械改成 GMT+8。
2. **JSON 读取禁止裸 `.get*()`（`getString`/`getInt`/`getLong`/`getDouble`/`getBoolean`/`getJSONObject`/`getJSONArray`/不带类型后缀的 `get`），一律用对应的 `.opt*()` + 空指针防护**。背景：全仓库约 1986 处调用点的转换任务已在 2026-09-14 完成（见 CHANGELOG.md 记录），裸 `get*()` 在字段缺失/服务端返回结构变化时会直接抛异常导致任务崩掉，`opt*()` 返回 null/默认值后自己判空更稳。新写的代码、从 GR/AG/Xu 合并进来的代码，只要有 `org.json.JSONObject`/`JSONArray` 取值，一律按这个规范来，不要重新引入裸 `get*()`。
3. **JSON 创建统一按 MyUtils 处理**。业务字符串转对象使用 `MyUtils.newJSONObject(raw)`，并验证必要字段和成功状态；无效输入返回空对象不能视为成功。严格解析路径迁移时必须保留失败语义，确需直接构造时记录位置和理由。数组解析保留异常防护，不机械替换集合/空数组构造。此处指 `org.json`，不是 Gson。

5. **`GeminiAI` 不能删除**（`model/normal/answerAI/GeminiAI.java` 及其 `AnswerAIInterface`）。海外用户正在使用；上游 MIUIX-api102 重构 AI 答题为 `CustomAI` 时删掉了它，合并时如再遇到“上游删除 GeminiAI/TongyiAI”的冲突，必须保留 GeminiAI 并让 `AnswerAI` 继续提供 GEMINI 选项（配置 id `useGeminiAI`=1、`useGeminiAIToken` 不能改，否则用户已选的类型和令牌丢失）。通义千问已随上游移除，不必恢复。

4. **独立 App 进程（`MiuixMainActivity`/`MiuixSettingsActivity` 等 `ui/` 包下的代码，以及它们能直接调用到的 `util/` 工具方法）绝对不能引用 `ApplicationHook`（或任何继承 `io.github.libxposed.api.XposedModule` 的类）**。背景：`XposedModule` 是 `compileOnly` 依赖，运行时类只有真被 LSPosed 注入进支付宝进程后宿主框架才提供；独立 App 自己的进程里这个类根本不存在，一碰就在类校验阶段抛 `NoClassDefFoundError`——这是 `Error` 不是 `Exception`，`catch(Exception e)` 包不住，直接崩溃闪退（见 CHANGELOG.md 2026-09-15 `PermissionUtil.checkBatteryPermissions()` 那次踩坑记录）。独立 App 需要的任何数据/状态，走 `AppConfig`（跨进程共享配置）、直接读账号目录下的文件，或者广播/`Handler`，不要图省事直接调 `ApplicationHook.getXxx()`。

6. **WebDAV 功能已按用户要求恢复并扩成整机同步**（2026-12-04 解除原先的「明确排除」）：设置 TAB「功能设置」下保留「WebDAV 备份恢复」入口、`MiuixWebDavActivity` 的 Manifest 注册和 `util/WebDavBackup.java` 客户端。上传/恢复的内容是**配置整包**（`config_v2.json` + 选项名称映射，见 `util/ConfigBundle.java`），不再是单个 JSON；旧的单文件备份仍要能列出与恢复。硬性约束：**任何方向的同步都只新增或覆盖同名文件，永远不发 DELETE，也不碰对方多出来的账号**——用户多台设备各管不同账号（A/C 在一台、B 在另一台），本地覆盖云端时 B 必须原封不动。推送要覆盖 `config/` 下的**每一个账号目录**，哪怕该目录还没有 `config_v2.json`（新账号首轮只有名称映射），否则这个账号在云端永远是空的；完全空的目录跳过。共享名称映射按「磁盘已有键优先」合并，不能用远端的名字改写本机的。覆盖本地前仍对每个 `config_v2.json` 留 `.prev.json` 快照，快照写失败必须中止恢复。覆盖本地是**先把所有范围下载并校验完再统一落盘**，不能边拉边覆盖；预校验要连整包内容一起验（`ConfigBundle.validate`），只看 PK 魔数不算。写盘阶段仍可能失败，此时异常消息带上已覆盖的范围，界面对本机所有范围补发一次重载。`appConfig.json` 的校验按形态（布尔 / 整数 / null）判，不列字段白名单——`agreementVersion`、`agreementAcceptedAt` 这类数值字段曾因白名单只放过 `toastOffsetY` 而让全部上传恢复报错。整包收录的形态是「顶层对象，值是字符串或一层扁平对象」：一层对象是为了带上好友表 `friend.json`（值是 `UserEntity`），否则换设备后好友类 `SELECT*` 还是查不到名字；`self.json` 属于本机登录身份，明确排除。整包里的 `config_v2.json` 要和旧版单文件导入走同一套字段反序列化校验（`ConfigBundle.configOf` 取出后在设置页校验），否则坏配置落盘后被 `ConfigV2.load()` 的重置兜底冲掉。导出时一个条目都没有就当场失败，不产出自己都导不回来的空 Zip。恢复/同步后通知宿主重载只能走 `HostBridge.send`（带令牌的 `sesame.control`）——裸广播 `...sesame.restart` 宿主已不注册，是死代码；`restart` 有 10 秒频控，整机拉取只发一次不带 userId 的 `restart`，含全局设置时另发一次 `reloadConfig`，不能按账号循环发。WebDAV 是模块 App 进程里唯一发网络请求的功能：清单必须有 `INTERNET`，「允许 HTTP」开关还要 `usesCleartextTraffic="true"` 才生效（2a7aeab1 曾以「界面进程不联网」为由删掉两者，`check_manifest_permissions.py` 现在守着）。账号目录名的正则必须与 `AccountFolderName.isValidUid` 一致，收窄会让长 uid 的账号静默不同步。地址、用户名、密码和「允许 HTTP」按用户 2026-12-05 的要求存本应用私有的 SharedPreferences（`webdav`），页面上另留「清除已保存的密码」；凭据不得进 `config_v2.json`、配置整包或任何上传内容，`WebDavBackup`/`ConfigBundle` 自己不碰 SharedPreferences。页面已拆成无状态的 `WebDavBody` + `WebDavActions`（默认空实现）以支持 `@Preview`，动作一律走 actions，不要在 body 里直接调 Activity 或读磁盘。回归看 `checks/check_webdav_backup.py`（正向检查）与 `checks/check_config_bundle.py`。

7. **日志必须支持凭运行日志定位问题**：新增或修改任务时，记录未执行原因、操作阶段、接口/业务状态和结果回查；明确区分未进入RPC与进入RPC后结果未确认，不能只输出“失败”“跳过”或异常类型。用户要求的例外：本地已知不支持RPC而未发送请求的判断不写运行日志，实际服务器返回不支持仍记录。日志精简只针对运行日志：已确认当日完成的自动调度静默跳过，成功回执与最终结果不重复打印，同一原因批量跳过保留首条及汇总，失败和结果不明的阶段仍保留。错误日志保留原有请求参数、回执及异常堆栈输出，不依赖抓包开关；不得为运行日志精简额外解析、重序列化或按键名改写错误/抓包内容，`sign`等可能是业务对象，不能整块删除。运行日志不复制大段请求/响应；新增业务日志及异常消息应隐藏授权码、Token、签名等凭据。用户明确保留的既有RPC错误/抓包协议记录沿用原有`RpcLog.requestData/responseData`处理，作为上述凭据规则的既有协议排查例外，不扩大到新增业务日志。

8. **用户确认的功能范围**：种花大作战、动物竞猜、天天赚现金、开门红理财节现金已移除源码和入口，后续合并不得自动恢复。保留红包、抵扣金和优惠券；余额宝体验金券、黄金票、农场摇钱树由用户明确要求保留，不能以现金功能清理为由删除。
9. **特殊小鸡优先保留**：黄金鸡、农场小鸡、大表鸽等特殊NPC不可仅因满产或配置切换遣返。用户允许“该账号当天首次有效检查NPC状态且有效期不足1天”直接遣返并重新雇佣；按账号/GMT+8日期持久防重，写盘失败、时间缺失或续雇条件无法确认时保留。查询失败不消耗当天首次机会；大表鸽须在遣返前完成炼金续雇授权。好友雇佣小鸡（WORK）不在此范围。不得只遣返领奖而不继续重雇。

10. **旧版保护地及步数同步的协议时区必须保留**：页面singlequery、同步前后运动步数回查和保护地六个RPC沿用经实机验证的宿主SDK计步时区（`AntSports.nativeStepTimezone()`），仅宿主时区缺失或无效时回退`Asia/Shanghai`。不得为“统一GMT+8”改成固定上海、设备默认时区或写死另一时区；非东八区宿主可能因此读到0步，无法兑换巡护。业务日期、定时窗口、跨天和日完成判断仍用GMT+8，两者不可混用。调整行走捐或其他运动接口时必须单独处理，不得连带改动已验证的巡护/同步协议合同。
11. **宿主主线程上不许放重活**（2026-12-05，起因是「后台不杀支付宝、回前台在庄园卡死」）：
   被动拼图扫描（`PuzzleCaptchaSolver.armPassive`，由 XRiver/Nebula/H5 页 resume 触发，庄园就是 XRiver 小程序页）
   每轮都在主线程整树找 WebView + 全窗口 `PixelCopy` + 整张位图分析，所以轮数要留在 3 以内、同一页面 30 秒内不重复扫，
   但**不能只扫弹窗**——页内嵌的拼图不在 Dialog 里。`findWebView` 必须倒序遍历并命中即返回：验证码在最上层，
   正序会命中底下那张页面。通知栏刷新一律走 `ApplicationHook.postNotification()` 投到控制线程：
   `NotificationUtil.sendText()` 要读 `Statistics`，而 `getData/save/load` 共用 `Statistics.class` 监视器，
   `save()` 在持锁期间往外部存储写盘。回归看 `checks/check_puzzle_passive_scan.py`。
12. **不要加 Kotlin Lombok 编译器插件**（2026-12-05）：Android Studio 会在 Kotlin 文件上提示「Add Kotlin Lombok compiler plugin」，点了它会写进三样东西，全都让构建失败——
   `apply plugin: 'kotlin.lombok'`（这个 id 不存在，报 `Plugin with id 'kotlin.lombok' not found`）、
   `app/build.gradle` 末尾的 `testImplementation "org.jetbrains.kotlin:kotlin-test:$kotlin_version"`（项目没有这个变量）
   和一个多出来的 `}` 加 `repositories { mavenCentral() }`。按正确 id `org.jetbrains.kotlin.plugin.lombok`
   接上也不行：插件照着注解把 Lombok 的 `@Getter` 在 Kotlin 侧再合成一遍，和 `ModelGroup` 等类里手写的
   `getName()` 撞成 `Overload resolution ambiguity`（`MiuixSettingsActivity.kt:331`、`MiuixGroupFieldsActivity.kt:198/206`）。
   javac 侧 Lombok 遇到已存在的方法会跳过，所以不装插件本来就没有缺失，Kotlin 读的是 Java 源码里真实存在的方法。
   提示用 IDE 的 Suppress 关掉，不要改生产注解去迁就它。`app/build.gradle` 顶部留了同样的注释。
   Compose 预览的 `ui-tooling-preview`（正式包）/`ui-tooling`（仅 debug）是另一回事，与此无关，正常保留。



## 附录：GR2026 MyUtils.java 逐项说明（背景参考，非本次改动记录）

`MyUtils.java` 混合三类内容：① GMT+8 日历、null 安全 JSON 构造、版本隔离的异常标记存储等通用工具；② 作者账号上观察到的"已知会失败/已知会触发风控"硬编码开关（`_关闭XX` 系列、`_访问被拒绝*`/`_系统出错正在排查*` key、`_不是有效的入参` 任务 ID 黑名单）；③ GR 品牌相关（`getAppTitleExt`）。GR2026 内 44 个文件引用 `MyUtils.*`，覆盖 `hook/ApplicationHook.java`、几乎所有 `model/task/*` 模块等——任何整段照搬 GR 的 task/model 代码都会连带引入这个依赖。

| 成员 | GR2026 中的实际作用（示例调用点） | 合并到 M 时的处理建议 |
|---|---|---|
| `getInstance()` | 统一 GMT+8 日历入口，`entity/FriendWatch.java:121-123`、`hook/ApplicationHook.java:427,635` 等广泛使用 | 已移植（见上）。M 现有 `TimeUtil` 其余方法仍是系统默认时区，后续合并依赖 GMT+8 的具体业务逻辑时要显式改用 `getInstanceGMT8()`，不要假设默认时区已经是东八区 |
| `newJSONObject(String)` / `newJSONObject()` | 空/非 `{` 开头输入返回空 JSONObject，解析异常吞掉返回空对象；`data/RuntimeInfo.java:41-54` 用于状态文件读取容错 | 已移植，语义原样保留（含吞异常这一点） |
| `getSp功能异常` / `setSp功能异常` | 按 `errorMessage` 是否包含"访问被拒绝"/"系统出错"做一次性熔断，key 按 App 版本隔离；调用点如 `AntMember.java:1521-1525`、`MerchantService.java:20-67`、`ConsumeGold.java:177-182` | 机制已移植（`getSpFunctionError`/`setSpFunctionError`），具体 key 常量未移植——合并对应模块时再按需添加 |
| `closeVerification()` / `closeErrorFunction()` / `closeUnRpc()` | 恒返回 `true`，分别用于跳过拼手速/派遣动物等触发验证码的操作（`AntForestV2.java:633,645,1638`、`AntMember.java:159`）、跳过已知会报错的功能（`AntFarm.java:2495`、`AntMember.java:679`）、跳过不支持 RPC 完成的任务（`AntForestV2.java:2468`） | 已移植但改为读 `AppConfig`（默认 true）而非硬编码——函数名读起来像"可配置开关"，GR 里实际是硬编码，容易被当成已验证的安全跳过直接复制；M 版本是真的可配置 |
| `_不是有效的入参`（任务 ID 黑名单） | 硬编码若干活动任务 ID，`AntMember.java:1290` 命中则跳过 | 未移植，强版本/账号特定，会过期 |
| `getAppTitleExt()` | 按包名前缀 `"kt"` 返回 `"GR"` 品牌后缀，`data/ViewAppInfo.java:34` | 未移植，GR 品牌相关 |
| `recordUserName()` / `mUidMap` | 日志里把 UID 替换成可读昵称，`ApplicationHook.java:346,357,739` | 已移植，SharedPreferences 命名改为 M 自己的 |
| `encryptData()` / `decryptData()` | 在 `MyUtils` 里是直通（no-op）；GR2026 同时存在 `util/AESUtil.java` 里 `//CHANGE BY KT` 标记的同名真实加解密实现（`AESUtil.java:93,107`） | 未移植（无调用对象）。以后合并涉及这两个名字的代码，必须先确认源头是哪个版本，不能等价替换 |

### 每次合并 GR 代码的检查清单

1. `grep -n "MyUtils\." <待合并文件>`：命中的先查上表落在哪一类，已移植的直接接到本项目 `MyUtils.xxx`；未移植的按建议处理，不要囫囵抄。
2. `closeVerification()`/`closeErrorFunction()`/`closeUnRpc()` 在本项目已经是真开关（读 `AppConfig`），合并时确认默认值（`true`）符合预期，不需要额外处理；如果 GR 新增了同类恒真函数（新方法名），要按同样思路加成可配置项，而不是原样抄硬编码。
3. 不要迁移新出现的 `_访问被拒绝*`/`_系统出错正在排查*`/黑名单类硬编码字符串或 ID 常量本身，只迁移使用 `getSpFunctionError`/`setSpFunctionError` 机制的调用方式。
4. 涉及"加密/解密"命名的调用，先确认源头是 GR 的 `MyUtils`（直通）还是 `AESUtil`（真实实现）。
5. 合并后跑一次 `./gradlew compileNormalDebugJavaWithJavac` 确认编译通过，再在 CHANGELOG.md 补一条记录（改了什么、跳过了什么、为什么）。
