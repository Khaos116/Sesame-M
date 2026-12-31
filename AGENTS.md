# Sesame-M 项目说明

开始任何任务前，先用 UTF-8 编码读取必读文档；其余按任务按需读取，不要全量通读。完整文件地图见 `docs/INDEX.md`。

- 必读：`docs/MyFix.md` —— 只放长期规则和背景资料（不记日志）。文件开头有「硬性规则」一节（GMT+8 时间处理、MyUtils JSON 创建、JSON 使用 `.opt*()` 读取及判空），是长期约束，touch 到相关代码必须遵守。
- 按需：`CHANGELOG.md` —— 所有变更日志：上半部分一行摘要（按时间倒序，标 commit hash），文末「详细记录」为改了什么、跳过了什么、为什么。文件很大，只读最近约 80 行或按关键字 grep，不要全读。每次合并/修 bug/加功能都写这里，不要写进 `docs/MyFix.md`。
- 发布版本：`docs/版本更新说明.md` —— 统一保存每个版本的用户可见更新与升级说明。每次更新版本在最上方新增该版本段落，旧版本记录保留，不另建带版本号的发布说明文件。
- 按需：`docs/使用说明.md`（用户手册）、`docs/配置项说明.md`（自动生成的配置项表）、`docs/GR-Sync.md`（移植 GR 代码时）、`docs/每日异常反馈.txt`（分析异常统计时）——何时读哪份见 `docs/INDEX.md`。

这几份文档是本项目当前状态和历史决策取舍的权威来源，比重新审查代码或凭经验猜测更准确、更省时间。

## 每次合并必查：GMT+8、JSON 创建、JSON 读取

合并 `MIUIX-api102`、移植 GR/AG/XU/VoltX-Next 或其它来源代码时，必须检查最终合并结果中的所有新增、修改文件（包括自动合并成功的文件），逐项处理以下三类问题，不能只解决冲突或仅凭编译通过就认定完成。修 bug、新增功能同样适用。

1. **GMT+8**：业务日历统一使用 `MyUtils.getInstance()`（委托 `TimeUtil.getInstanceGMT8()`）；日期格式化、跨天、签到、定时窗口显式使用 GMT+8，禁止依赖设备默认时区。服务端时间若明确带 UTC/偏移量，先按协议正确解析，再转 GMT+8 做业务判断，不能把 UTC 字符串直接当东八区解析。
2. **JSON 创建**：业务字符串转 `JSONObject` 统一通过 `MyUtils.newJSONObject(raw)`，空对象可用 `MyUtils.newJSONObject()`。不要把 Gson 与 `org.json` 混淆，也不要新增 Gson 替代现有工具。`MyUtils` 对无效输入返回空对象，调用方必须校验必要字段/成功状态，不能当作成功继续执行。已有严格解析路径若依赖解析异常中止任务，迁移时必须保留失败语义；确需保留直接构造的，在合并记录注明位置和理由。数组解析无对应 MyUtils 工厂时保留异常处理；创建空数组或用集合构造不作机械替换。
3. **JSON 读取**：`org.json.JSONObject` / `JSONArray` 一律使用 `.opt()` / `.optString()` / `.optInt()` / `.optLong()` / `.optBoolean()` / `.optJSONObject()` / `.optJSONArray()` 等安全读取，禁止裸 `.get*()`。嵌套对象和数组必须判空，必要字段缺失或类型不符应跳过/停止，不能仅替换方法名。Map、SharedPreferences、Bundle 等非 JSON API 不在此禁令范围内。

合并提交前必须复查这三项并运行相关回归；在 `CHANGELOG.md` 分别记录处理结果、例外及遗留项，不能未核对就声称“全部正常”。历史记录描述的是当时状态，当前结论以实际源码为准。

**合并时不要删 `GeminiAI`**：海外用户正在使用，上游删除它时必须保留，详见 `docs/MyFix.md` 硬性规则第 5 条。

## 提交前的回归检查

`checks/` 目录下是一套本地 JVM 回归检查（编译生产代码本身，配合隔离的模拟依赖跑真实场景，不依赖 Android 设备/模拟器，也不请求支付宝接口）。改完代码、提交前，跑一遍确认没有回归：

```text
python checks/account_lifecycle/run.py
python checks/audit_regressions/run.py
python checks/check_account_folder.py
python checks/check_account_switch.py
python checks/check_antfarm_tool_reward.py
python checks/check_antfarm_auto_feed.py
python checks/check_orchard_game_stay.py
python checks/check_orchard_draw.py
python checks/check_forest_read.py
python checks/check_config_search_state.py
python checks/check_settings_io.py
python checks/check_ui_actions_io.py
python checks/check_gr_followups.py
python checks/check_log_follow.py
python checks/check_manifest_permissions.py
python checks/check_merge_config.py
python checks/check_puzzle_matcher.py
python checks/check_puzzle_directory.py
python checks/check_puzzle_samples.py
python checks/check_reward_cooldown.py
python checks/check_rpc_guard.py
python checks/check_standalone_no_xposed_class.py
python checks/check_statistics_accounts.py
python checks/check_startup_threading.py
python checks/check_host_ui_io.py
python checks/check_upstream_merge.py
python checks/check_upstream_energy_manure.py
python checks/check_ag_features.py
python checks/check_ag_task_sync.py
python checks/check_ag_retirements.py
python checks/check_rob_expand_card.py
python checks/check_farm_npc.py
python checks/check_farm_npc_auto.py
python checks/check_farm_hire_task.py
python checks/check_zhima_pigeon.py
python checks/check_farm_daily_limit.py
python checks/check_farm_task_flow.py
python checks/check_forest_makeup.py
python checks/check_forest_task_init_sign.py
python checks/check_bill_stickers.py
python checks/check_merchant_service.py
python checks/check_ocean_friend_flow.py
python checks/check_member_exchange_schedule.py
python checks/check_member_benefit_search.py
python checks/check_animal_guess.py
python checks/check_sesame_achievements.py
python checks/check_yeb_exp_gold.py
python checks/check_forest_whitelist.py
python checks/check_sesame_grain_exchange.py
python checks/check_forest_boost.py
python checks/check_farm_reward_space.py
python checks/check_forest_find_end.py
python checks/check_forest_revived_self.py
python checks/check_insured_gold.py
python checks/check_bean_sign.py
python checks/check_bean_browse.py
python checks/check_bean_draw.py
python checks/check_bean_quiz.py
python checks/check_bean_exchange.py
python checks/check_cooperate_beckon.py
python checks/check_forest_smart_double.py
python checks/check_planting_flowers.py
python checks/check_forest_schedule.py
python checks/check_bill_world.py
python checks/check_yeb_exp_gold_tasks.py
python checks/check_webdav_backup.py
python checks/check_config_bundle.py
python checks/check_farm_mall_limit.py
python checks/check_farm_make_snack.py
python checks/check_manual_task.py
python checks/check_daily_task.py
python checks/check_daily_modules.py
python checks/check_cache_maintenance.py
python checks/check_forest_prop_support.py
python checks/check_farm_ranking.py
python checks/check_farm_family.py
python checks/check_sesame_tree.py
python checks/check_haojia_payment_coin.py
python checks/check_forest_expiring_props.py
python checks/check_farm_dynamic_food.py
python checks/check_farm_manual_actions.py
python checks/check_yeb_vouchers.py
python checks/check_legacy_card_rewards.py
python checks/check_farm_extra_reward_tools.py
python checks/check_three_hours_donate.py
python checks/check_sj_activities.py
python checks/check_friend_activities.py
python checks/check_sj_native_tasks.py
python checks/check_task_attempt_policy.py
python checks/check_blacklist_switch.py
python checks/check_forest_task_policy.py
python checks/check_forest_game_safety.py
python checks/check_goldenbeans_mall.py
python checks/check_merge_review.py
python checks/check_dodo_collect.py
python checks/check_remaining_business.py
python checks/check_forest_farm_progress.py
python checks/check_sports_ocean_audit.py
python checks/check_goldenbeans_game.py
python checks/check_member_delivery.py
python checks/check_step_sync_sources.py
python checks/check_love_reward_probe.py
python checks/check_seedum_features.py
python checks/check_upstream_oct15.py
python checks/check_upstream_oct20.py
python checks/check_upstream_oct31.py
python checks/check_upstream_nov16_forest.py
python checks/check_upstream_nov16_farm.py
python checks/check_upstream_nov16_tasks.py
python checks/check_upstream_nov16_infra.py
python checks/check_anr_main_thread.py
python checks/check_lovesky_port.py
python checks/check_upstream_dec24.py
python checks/check_upstream_dec26.py
python checks/check_upstream_dec31.py
python checks/check_captcha_window_guard.py
python checks/check_forest_friend_name.py
java -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain :app:compileNormalDebugJavaWithJavac :app:compileNormalDebugKotlin --console=plain
```

改了哪块就重点看对应的检查（`check_farm_hire_task` 管「雇佣小鸡拿饲料」任务候选优先雇佣，`check_farm_npc_auto` 管特殊小鸡自动模式（逐个试雇、每日最多遣返一只好友、被拒记忆、在场保留），`check_farm_npc` 管普通NPC雇佣/领奖重雇及取消、`check_rob_expand_card` 管 N倍卡替换/续用及二次确认、`check_rpc_guard` 管退避暂停、`check_merge_config` 管字段合并迁移、
`check_manifest_permissions` 管权限声明、`check_standalone_no_xposed_class` 管独立进程引用、`check_antfarm_auto_feed` 管自动喂鸡重查/排期/停止条件、
`check_account_folder` 管账号名目录、`check_antfarm_tool_reward` 管庄园道具领取、`check_orchard_game_stay` 管农场游戏时长任务、`check_orchard_draw` 管抽抽乐新旧活动/游戏上报/批量抽奖、`check_forest_read` 管阅读授权/HTTP/停止条件、`check_config_search_state` 管配置搜索前后状态与字段写入、`check_puzzle_matcher`/`check_puzzle_directory`/`check_puzzle_samples` 管拼图匹配与截图；
`check_startup_threading` 管启动预检、账号复核及延迟重载的线程和代次准入，`check_host_ui_io` 管好友标记后台消费、窗口弱引用清理、状态回包及广播线程，`check_settings_io` 管配置页后台准备/导入/保存和退出顺序，`check_ui_actions_io` 管协议保存和日志操作的后台执行及过期结果保护，`check_forest_game_safety` 管森林乐园取消、配额及打地鼠关闭入口，`check_forest_task_init_sign` 管森林任务清单初始化和签到的失败、取消与字段校验，`check_webdav_backup` 管 WebDAV 单范围备份/恢复、整机推拉（不删对方多出来的账号）、测试连接与拉取前的整包预校验，`check_config_bundle` 管配置整包导出/导入（名称映射随行、共享映射合并、非法整包整体拒绝），`check_farm_mall_limit` 管小鸡乐园兑奖的加饭卡每日 5 次上限，`check_farm_make_snack` 管饲料兑换面包（开关默认关、活动开放判断、份数向上取整、投喂/雇佣饲料预留、兑换结果双重确认），`check_forest_friend_name` 管能量日志里的好友名兜底（不出现 null），`check_captcha_window_guard` 管后台弹出的风控验证窗口取消/回前台清理、连续点击时记录窗口状态、正则里未转义的 `}`，`check_upstream_dec31` 管 2026-12-31 上游移植（1V1 换对手卡每日一次与回收竞猜不猜答案、物种开奖能量、家庭请客先于特殊食品），`check_upstream_dec26` 管 2026-12-26 上游移植（海洋答题识别、能量雨额度等待、医疗健康每日一次、乐园兑奖状态刷新），`check_upstream_dec24` 管 2026-12-24 上游移植（助农刮刮卡、肥料厂收肥、游戏中心开箱与试玩、金猫矿工额外任务、新村领奖不受黑名单影响），`check_lovesky_port` 管从 Lovesky 1.5.37-1.5.39 移植的分段 sleep 与中断位清理/收能量限流冷却与非好友跳过/金豆浮动豆与求签，`check_anr_main_thread` 管宿主主线程上的阻塞/无界开销（前后台询问缓存、拼图开关迁移不在主线程、`ClassLoader.loadClass` 监听超时撤下、Intent extras 不无条件解包、视图树文字扫描先节流），`check_puzzle_passive_scan` 管被动拼图扫描的主线程开销（轮数/同页面冷却/`findWebView` 倒序命中即返回）与通知栏刷新不在主线程；各脚本头几行注释写了精确范围），提交前全量跑一遍最稳。

涉及打包/签名相关改动（`build.gradle`、`proguard-rules.pro`、签名配置）额外跑一遍 `:app:assembleNormalRelease` 确认 R8 混淆和签名没问题。

## 项目是什么

Sesame-M：支付宝自动化脚本的 Xposed 模块（`libxposed` API 102），仅供学习交流。是"芝麻粒"这个同源生态的一个分支，跟以下几个本地路径的 fork 是同源关系；新增功能、修复及代码对照主要参考 AG、XU 和 VoltX-Next，对照前先 `git fetch` 并快进到最新，避免参考旧代码：

- `E:\Work\Sesame-AG`（AG，主要参考）
- `E:\Work\Xu`（XU，主要参考）
- `E:\Work\VoltX-Next`（VoltX-Next，主要参考；包名 `voltx.next`，派生自 Lovesky）
- `E:\Work\Gr\Sesame-GR2026`（GR2026，旧版本、基本不再更新，仅按需作历史对照）

品牌名固定写 **芝麻粒-M**（带 `-M` 后缀）；但代码里大量出现的裸"芝麻粒"字样多数指的是支付宝自己的游戏内货币/资产（会员积分、换金豆用的那个），跟品牌名是两回事，改品牌名字符串前先确认语境，别改错。

## 分支与仓库

- `origin` 指向自己的 fork 仓库（`Khaos116/Sesame-M`），不是上游。
- `MIUIX-api102` 是主线分支（原分支，PR 走这条线），`my_dev` 是日常开发分支。`my_dev` 落后 `MIUIX-api102` 时按 `git merge origin/MIUIX-api102` 处理，不要 rebase（历史上一直用 merge，保留双方提交）。
- 合并冲突的处理经验：先用 `git show <merge-base>:<file>` 查双方在分叉点各自的状态再决定，不要直接二选一。多数冲突要么是"my_dev 在分叉后新加的功能，upstream 那侧其实没变"（纯粹因为改动位置相邻产生的假冲突，取 my_dev 侧），要么是"upstream 做了真清理"（先 grep 确认 my_dev 这边也确实没人用了再跟着删）。详见 `CHANGELOG.md` 详细记录里"2026-09-15"那条的具体案例。

## 关键架构点

- `TaskLifecycle`（`data/task/TaskLifecycle.java`）：全局账号切换并发准入机制。任何会长时间运行、跨越账号切换窗口的代码（新起的线程、`postDelayed` 延迟回调）都要用 `TaskLifecycle.enter()`/`enter(generation)` 包起来，否则可能在账号切一半的时候继续用旧账号的状态跑，这类 bug 已经踩过好几次（见 CHANGELOG.md）。
- `RpcRequestGuard`（`rpc/intervallimit/RpcRequestGuard.java`）：所有 RPC 请求（新旧两套 `RpcBridge`）统一收口的失败退避层，按账号隔离。新增业务代码走 RPC 不需要自己再实现限流/退避，两套 Bridge 已经接好了。
- `AppConfig` vs `BaseModel`（ModelField）两套配置系统不是一回事：`AppConfig` 是跟 App 独立进程共享的全局配置（存 `appConfig.json`，App 和被注入的支付宝进程都能读），`BaseModel`/各任务模块的 `ModelField` 是按账号存的业务配置（存 `config_v2.json`，只有注入进程里能看到）。哪个字段该放哪边要想清楚，之前把 `batteryPerm` 同时留在两边过，处理迁移花了不少功夫。
- 日志文件按账号分目录（`log/<账号名>/`，账号名依次取配置页账号列表括号前面的名字（如 `C176`）、括号里面的账号、userId，用第一个能用的；见 `util/AccountFolderName.java`），当前账号通过 `FileUtil.publishCurrentLogUser()` 原子发布到 `current_log_user.txt`，独立 App 进程靠读这个文件名来判断"现在是哪个账号"（App 进程本身不知道支付宝那边登录的是谁）。

## 代码与数据地图（改 bug 用）

- 任务模块：`model/task/` 下 31 个业务目录，每个模块是 `data/task/ModelTask.java` 的子类（入口 `run()`；
  `prepare()`/`boot()` 在 `data/Model.java`），配置字段用 `ModelField` 声明。增删字段后跑
  `docs/tools/gen_fields.ps1` 重生成 `docs/配置项说明.md`（`AppConfig` 的普通字段脚本扫不到，需手工维护）。
- 发 RPC：走 `rpc/bridge/`（`RpcBridge` 接口，新旧两套实现），失败退避收口在
  `rpc/intervallimit/RpcRequestGuard.java`，业务侧不要自己写限流/退避。文案类规则（风控、未开通）与
  自动黑名单逻辑见 `docs/使用说明.md` §六。
- 总入口：`hook/ApplicationHook.java`（被注入支付宝进程后）；验证码链路 `hook/CaptchaHook`、
  `H5RiskTrigger`、`PuzzleCaptchaSolver`；账号切换 `hook/AccountSwitchController.java`。
- 数据文件都在手机 `sesame-M/`（全览见使用说明 §三）：`config/<uid>/` 仍用 uid；`log/<账号名>/`、
  `.nomedia/puzzle/<账号名>/`、导出文件名用账号名（规则在 `util/AccountFolderName.java`）；独立 App 进程靠
  `current_log_user.txt` 知道当前账号。当日状态 `Status` 按账号存、次日清；风控暂停 `RuntimeInfo`；题库 `TokenConfig`。
- 日志入口：运行 `runtime.日期.账号名.log`、各分类、`error`、`captcha.日期.log`（验证记录）；
  异常统计 `rpc-failures.日期.账号.json`（分析流程见 `docs/每日异常反馈.txt`）；拼图截图 `.nomedia/puzzle/<账号名>/`。
- UI 是 Compose+Miuix（`ui/miuix/`），只做展示，不要在这里放业务状态。

常见坑（都踩过，动手前先对一下）：

- 新起线程、`postDelayed` 等会跨切号窗口的代码用 `TaskLifecycle.enter()` 包住，否则切号中途还在用旧账号状态跑。
- 独立 App 进程（`ui/` 及直调的 `util` 方法）禁引 `ApplicationHook`/任何 Xposed 类，`check_standalone_no_xposed_class.py` 会拦。
- 改配置后用返回键退出落盘，重启支付宝最稳（跨进程靠广播重载）。
- 全新账号首次运行日志目录仍是 uid，下次启动才用账号名；昵称/备注改了会建新目录，旧目录不自动合并。

## 合并步骤速览

1. `my_dev` 上 `git merge origin/MIUIX-api102`（不要 rebase；PR 走 `MIUIX-api102`）。
2. 冲突先 `git show <merge-base>:<file>` 看分叉点状态：假冲突（位置相邻）取 my_dev，真清理先 grep 确认无人用再跟。
3. 最终所有新增/修改文件过三项必查（GMT+8、JSON 创建、JSON 读取），`GeminiAI` 必须保留。
4. 全量回归 + Debug 编译（碰打包/签名再加 Release）。
5. `CHANGELOG.md` 记一行（`类型 commit：一句话`，约一行，推理过程不写）。
