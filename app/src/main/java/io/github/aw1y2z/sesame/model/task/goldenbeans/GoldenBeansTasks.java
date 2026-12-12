package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.common.GameTaskAction;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.DailyTask;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.idMap.GoldenBeansTaskListMap;

/**
 * 金豆夺宝的入口日常与任务列表处理。
 * <p>
 * 任务列表只处理 sceneCode 与本入口一致的任务；需真实付款、换豆承接类任务直接跳过；
 * 其余 TODO 任务走服务端完成契约，失败且命中不可重试错误时自动加入黑名单。
 */
public final class GoldenBeansTasks {

    /** 任务状态：已完成待领取 */
    private static final String STATUS_FINISHED = "FINISHED";
    /** 任务状态：已完成待领取（服务端另一套命名） */
    private static final String STATUS_TO_RECEIVE = "TO_RECEIVE";
    /** 任务状态：已领取 */
    private static final String STATUS_RECEIVED = "RECEIVED";
    /** 任务状态：已结束 */
    private static final String STATUS_DONE = "DONE";
    /** 任务状态：待完成 */
    private static final String STATUS_TODO = "TODO";

    private final SelectModelField blacklist;
    private final boolean autoBlacklist;

    /**
     * `doFarmTask` 已发出、但响应不足以判定成败的任务：{@code taskId -> 展示名}。
     * <p>由 {@link #verifyPendingTasks} 在本入口列表处理完后按任务列表状态核对。
     */
    private final Map<String, String> pendingVerifyTasks = new LinkedHashMap<>();

    /**
     * @param blacklist     黑名单配置字段，可为 null
     * @param autoBlacklist 是否自动维护默认黑白名单
     */
    public GoldenBeansTasks(SelectModelField blacklist, boolean autoBlacklist) {
        this.blacklist = blacklist;
        this.autoBlacklist = autoBlacklist;
    }

    /** 本次签到是否失败（失败时本入口计为未完成） */
    private boolean signFailed;

    /**
     * 处理单个入口。
     *
     * @return 该入口是否已无待推进任务
     */
    public boolean processEntry(GoldenBeansEntry entry, int interval,
                                boolean signEnabled, boolean popupEnabled, boolean taskEnabled) {
        try {
            signEnabled = signEnabled && !DailyTask.skipFlag(signFlag(entry), "金豆[" + entry.alias + "]签到");
            taskEnabled = taskEnabled && !DailyTask.skip("goldenBeansTasks::" + entry.bizType, "金豆[" + entry.alias + "]每日任务");
            // 农场的浮动金豆与求签夺宝不受这三个开关控制：只要当日标记没齐，还得查一次主页跑它们，
            // 否则「弹窗关 + 签到任务当日已完成」的后续轮次会把首轮失败的两项永久跳过。
            boolean farmDaily = entry == GoldenBeansEntry.FARM
                    && !(Status.hasFlagToday(FLOATING_BEANS_FLAG) && Status.hasFlagToday(FORTUNE_DRAW_FLAG));
            if (!signEnabled && !popupEnabled && !taskEnabled && !farmDaily) return true;
            JSONObject indexJo = GoldenBeansSupport.parse(
                    goldenbeansRpcCall.homeOf(entry.bizType, entry.source));
            if (!GoldenBeansSupport.ok(indexJo)) {
                Log.goldenBeans("金豆[" + entry.alias + "]主页⚠️查询失败["
                        + GoldenBeansSupport.describe(indexJo) + "]");
                return false;
            }

            // 签到/弹窗属于该入口的"待推进项"：失败时本入口即为未完成，否则当天不会再重试
            boolean resolved = true;

            if (signEnabled) {
                JSONObject signedSync = doSign(indexJo, entry, interval);
                if (signedSync != null) {
                    indexJo = signedSync;
                }
                if (signFailed) {
                    resolved = false;
                }
            }

            if (popupEnabled && !clickPopup(indexJo, entry, interval)) {
                resolved = false;
            }

            // 浮动金豆与求签夺宝只在农场入口存在（炼金入口没有这两个玩法）
            if (entry == GoldenBeansEntry.FARM) {
                collectFloatingBeans(interval);
                if (!fortuneDraw(indexJo, interval)) {
                    resolved = false;
                }
            }

            if (taskEnabled) {
                return runTaskList(entry, interval) && resolved;
            }
            return resolved;
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "processEntry err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
            return false;
        }
    }

    /**
     * 只查主页并处理浮动金豆与求签夺宝的轻量入口日常。
     * <p>签到/弹窗/任务三个开关全关、但乐园或矿工等玩法开着时由 {@code goldenbeans.run()} 调用，
     * 否则这两项「主页日常」会被整轮跳过。失败静默，下一轮再试。
     */
    public void processDailyEntry(GoldenBeansEntry entry, int interval) {
        try {
            if (entry != GoldenBeansEntry.FARM) {
                return;
            }
            if (Status.hasFlagToday(FLOATING_BEANS_FLAG) && Status.hasFlagToday(FORTUNE_DRAW_FLAG)) {
                return;
            }
            JSONObject indexJo = GoldenBeansSupport.parse(
                    goldenbeansRpcCall.homeOf(entry.bizType, entry.source));
            if (!GoldenBeansSupport.ok(indexJo)) {
                return;
            }
            collectFloatingBeans(interval);
            fortuneDraw(indexJo, interval);
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "processDailyEntry err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
        }
    }

    /** 浮动金豆当日标记：整批领完（无失败）才打，之后当日不再拉取；列表为空时不打，豆子白天随时会出现 */
    private static final String FLOATING_BEANS_FLAG = "goldenBeans::floatingBeans";
    /** 求签夺宝当日标记 */
    private static final String FORTUNE_DRAW_FLAG = "goldenBeans::fortuneDraw";

    /** 收取浮动金豆：sync 拉 FLOATING_BEANS 列表，逐个 collect（限时豆，过期作废） */
    private void collectFloatingBeans(int interval) {
        if (Status.hasFlagToday(FLOATING_BEANS_FLAG)) {
            return;
        }
        try {
            JSONObject syncJo = GoldenBeansSupport.parse(
                    goldenbeansRpcCall.pullOf(GoldenBeansEntry.FARM.bizType, GoldenBeansEntry.FARM.source,
                            "FLOATING_BEANS"));
            if (!GoldenBeansSupport.ok(syncJo)) {
                return;
            }
            JSONArray beans = syncJo.optJSONArray("floatingBeans");
            if (beans == null) {
                JSONObject data = syncJo.optJSONObject("data");
                if (data != null) {
                    beans = data.optJSONArray("floatingBeans");
                }
            }
            if (beans == null || beans.length() == 0) {
                return;
            }
            int collected = 0;
            int failed = 0;
            long totalBeans = 0;
            for (int i = 0; i < beans.length(); i++) {
                JSONObject bean = beans.optJSONObject(i);
                if (bean == null) {
                    continue;
                }
                String assetId = bean.optString("assetId");
                if (assetId.isEmpty()) {
                    continue;
                }
                String source = bean.optString("outBizTypeDesc", "浮动金豆");
                int beanCount = bean.optInt("beanCount", 0);
                GoldenBeansSupport.pause(interval);
                JSONObject collectJo = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.collectFloatingBean(assetId));
                if (GoldenBeansSupport.ok(collectJo)) {
                    collected++;
                    totalBeans += beanCount;
                    Log.goldenBeans("金豆[农场]浮动金豆🫘[" + source + "]#获得[" + beanCount + "金豆]");
                } else {
                    failed++;
                    Log.goldenBeans("金豆[农场]浮动金豆🫘[" + source + "]⚠️领取失败["
                            + GoldenBeansSupport.describe(collectJo) + "]");
                }
            }
            if (collected > 0) {
                Log.goldenBeans("金豆[农场]浮动金豆🫘本轮收取[" + collected + "]笔共[" + totalBeans + "金豆]");
            }
            if (failed == 0) {
                // 有领取失败就不打标记：网络/RPC 临时失败后当天还要再试（限时豆过期作废）
                Status.flagToday(FLOATING_BEANS_FLAG);
            }
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "collectFloatingBeans err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
        }
    }

    /** 每日求签夺宝：主页 fortuneDrawInfo 显示未抽过才调用；服务端确认或回「已抽」才打当日标记 */
    private boolean fortuneDraw(JSONObject indexJo, int interval) {
        if (Status.hasFlagToday(FORTUNE_DRAW_FLAG)) {
            return true;
        }
        try {
            JSONObject fortuneInfo = indexJo == null ? null : indexJo.optJSONObject("fortuneDrawInfo");
            if (fortuneInfo != null && fortuneInfo.optBoolean("todayDrawn", false)) {
                Status.flagToday(FORTUNE_DRAW_FLAG);
                return true;
            }
            GoldenBeansSupport.pause(interval);
            JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.fortuneDraw());
            if (!GoldenBeansSupport.ok(jo)) {
                String desc = GoldenBeansSupport.describe(jo);
                if (desc.contains("已抽") || desc.contains("已完成") || desc.contains("已领")) {
                    Status.flagToday(FORTUNE_DRAW_FLAG);
                    return true;
                }
                Log.goldenBeans("金豆[农场]求签夺宝⚠️失败[" + desc + "]");
                return false;
            }
            Status.flagToday(FORTUNE_DRAW_FLAG);
            int beanDelta = jo.optInt("beanDelta", 0);
            JSONObject fortuneType = jo.optJSONObject("fortuneType");
            String typeName = fortuneType == null ? "" : fortuneType.optString("typeName");
            Log.goldenBeans("金豆[农场]求签夺宝🔮" + (typeName.isEmpty() ? "" : "[" + typeName + "]")
                    + "#获得[" + beanDelta + "金豆]");
            return true;
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "fortuneDraw err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
            return false;
        }
    }

    /**
     * 每日签到：从主页 signInfo 中找出今日未签到的 signKey 并提交。
     *
     * @return 签到后的同步响应，供后续弹窗与任务使用
     */
    /** 金豆签到当日完成标记：按入口区分（农场 / 炼金各自的签到列表互不相通） */
    private static String signFlag(GoldenBeansEntry entry) {
        return "goldenBeans::sign::" + entry.bizType;
    }

    private JSONObject doSign(JSONObject indexJo, GoldenBeansEntry entry, int interval) {
        signFailed = false;
        if (Status.hasFlagToday(signFlag(entry))) {
            return null;
        }
        try {
            JSONObject signInfo = indexJo.optJSONObject("signInfo");
            if (signInfo == null) {
                Log.goldenBeans("金豆[" + entry.alias + "]签到⚠️未返回签到信息");
                return null;
            }
            JSONArray signList = signInfo.optJSONArray("signList");
            if (signList == null) {
                Log.goldenBeans("金豆[" + entry.alias + "]签到⚠️签到列表为空");
                return null;
            }
            for (int i = 0; i < signList.length(); i++) {
                JSONObject sign = signList.optJSONObject(i);
                if (sign == null || !sign.optBoolean("today", false) || sign.optBoolean("signed", false)) {
                    continue;
                }
                String signKey = sign.optString("signKey", "").trim();
                if (signKey.isEmpty()) {
                    signFailed = true;
                    Log.goldenBeans("金豆[" + entry.alias + "]签到⚠️缺少服务端密钥");
                    return null;
                }
                JSONObject signResponse = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.checkInOf(entry.bizType, entry.source, signKey));
                if (!GoldenBeansSupport.ok(signResponse)) {
                    signFailed = true;
                    Log.goldenBeans("金豆[" + entry.alias + "]签到⚠️失败["
                            + GoldenBeansSupport.describe(signResponse) + "]");
                    return null;
                }
                GoldenBeansSupport.pause(interval);
                JSONObject syncResponse = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.pullOf(entry.bizType, entry.source,
                                "JAR_INFO", "SIGN", "MARKETING_POPUP", "TASK_LIST"));
                if (GoldenBeansSupport.todaySigned(syncResponse)) {
                    int awardCount = GoldenBeansSupport.awardCount(signResponse);
                    if (awardCount <= 0) {
                        awardCount = sign.optInt("awardCount", 0);
                    }
                    int continuousDays = sign.optInt("currentContinuousCount",
                            sign.optInt("continuousCount", 0));
                    String dayInfo = continuousDays > 0 ? "[第" + continuousDays + "天]" : "";
                    String awardText = awardCount > 0 ? "#获得[" + awardCount + "豆]" : "";
                    // 服务端回读已确认今日签到：落当日标记，后续运行不再查询/提交该入口签到
                    Status.flagToday(signFlag(entry));
                    Log.goldenBeans("金豆[" + entry.alias + "]签到📅" + dayInfo + awardText);
                } else {
                    // 已提交签到但服务端未确认：视为未完成，下轮重试（重试只会得到"已签到"，无副作用）
                    signFailed = true;
                    Log.goldenBeans("金豆[" + entry.alias + "]签到⚠️未通过服务端状态确认");
                }
                return syncResponse;
            }
            for (int i = 0; i < signList.length(); i++) {
                JSONObject sign = signList.optJSONObject(i);
                if (sign != null && sign.optBoolean("today", false) && sign.optBoolean("signed", false)) {
                    // 本轮主页 signInfo 里今日项已 signed=true：服务端回读确认，落当日标记
                    Status.flagToday(signFlag(entry));
                    break;
                }
            }
            Log.i("金豆[" + entry.alias + "]签到📅今日已签到");
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            signFailed = true;
            Log.i(GoldenBeansSupport.TAG, "doSign err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
        }
        return null;
    }

    /** 营销弹窗触发（浏览类动作）
     *
     * @return 触发是否成功；失败时该入口不计入"已完成"，下轮还会重试
     */
    private boolean clickPopup(JSONObject indexJo, GoldenBeansEntry entry, int interval) {
        try {
            JSONObject marketingTask = indexJo.optJSONObject("marketingPopupTask");
            if (marketingTask == null) {
                return true;
            }
            String taskId = marketingTask.optString("taskId", "").trim();
            String triggerType = marketingTask.optString("triggerType", "").trim();
            if (triggerType.isEmpty()) {
                triggerType = goldenbeansRpcCall.TRIGGER_MARKETING_POPUP;
            }
            if (taskId.isEmpty()) {
                Log.goldenBeans("金豆[" + entry.alias + "]弹窗⚠️缺少服务端任务标识");
                return true;
            }
            JSONObject triggerResponse = GoldenBeansSupport.parse(goldenbeansRpcCall.fireOf(
                    entry.bizType, entry.source, taskId, triggerType));
            if (!GoldenBeansSupport.ok(triggerResponse)) {
                Log.goldenBeans("金豆[" + entry.alias + "]弹窗⚠️触发失败[" + taskId + "]"
                        + GoldenBeansSupport.describe(triggerResponse));
                return false;
            }
            GoldenBeansSupport.pause(interval);
            JSONObject syncResponse = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    entry.bizType, entry.source, "MARKETING_POPUP"));
            if (GoldenBeansSupport.ok(syncResponse)) {
                Log.goldenBeans("金豆[" + entry.alias + "]弹窗🖱️点击[" + taskId + "]");
            } else {
                // 触发请求已发出，仅回查失败：不再重试，避免重复触发
                Log.goldenBeans("金豆[" + entry.alias + "]弹窗⚠️回查失败[" + taskId + "]");
            }
            return true;
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "clickPopup err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
            return false;
        }
    }

    /**
     * 任务列表处理：领取已完成任务奖励、完成服务端允许直接完成的任务。
     *
     * @return 该入口是否已无待推进任务
     */
    private boolean runTaskList(GoldenBeansEntry entry, int interval) {
        boolean unresolved = false;
        boolean allReceived = true;
        try {
            JSONObject syncJo = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    entry.bizType, entry.source, "FARM_TASK", "TASK_LIST"));
            if (!GoldenBeansSupport.ok(syncJo)) {
                Log.goldenBeans("金豆[" + entry.alias + "]任务⚠️列表查询失败["
                        + GoldenBeansSupport.describe(syncJo) + "]");
                return false;
            }
            JSONArray taskList = syncJo.optJSONArray("taskList");
            if (taskList == null) {
                Log.goldenBeans("金豆[" + entry.alias + "]任务⚠️未返回任务列表");
                return false;
            }

            int total = 0;
            int handled = 0;
            boolean changed = false;
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    unresolved = true;
                    allReceived = false;
                    continue;
                }
                // 两个入口的任务场景不同，只处理属于当前入口的任务
                if (task.optString("sceneCode", "").trim().isEmpty()) { unresolved = true; continue; }
                if (!entry.taskSceneCode.equals(task.optString("sceneCode", "").trim())) {
                    continue;
                }
                total++;
                String taskId = task.optString("taskId", "").trim();
                if (taskId.isEmpty()) { unresolved = true; continue; }
                String taskStatus = task.optString("taskStatus", "").trim().toUpperCase(java.util.Locale.ROOT);
                if (!STATUS_RECEIVED.equals(taskStatus) && !STATUS_DONE.equals(taskStatus)) allReceived = false;
                String actionType = task.optString("actionType", "").trim();
                String blacklistKey = blacklistKey(task);
                String taskName = displayName(task);

                // 黑名单任务跳过；已完成待领取的仍执行领奖，兼容以标题为键的旧黑名单项
                if (isBlacklisted(blacklistKey, taskName)) {
                    if (STATUS_FINISHED.equals(taskStatus) || STATUS_TO_RECEIVE.equals(taskStatus)) {
                        GoldenBeansSupport.pause(interval);
                        // 领奖失败要计入未完成，下轮还会重试（与下面非黑名单分支保持一致）
                        if (claimAward(entry, taskId, taskName)) {
                            changed = true;
                        } else {
                            unresolved = true;
                        }
                    }
                    // 黑名单跳过静默：条目由用户在配置页维护，内容恒定，不打日志
                    continue;
                }

                if (STATUS_RECEIVED.equals(taskStatus) || STATUS_DONE.equals(taskStatus)) {
                    handled++;
                    continue;
                }

                if (STATUS_FINISHED.equals(taskStatus) || STATUS_TO_RECEIVE.equals(taskStatus)) {
                    GoldenBeansSupport.pause(interval);
                    if (claimAward(entry, taskId, taskName)) {
                        handled++;
                        changed = true;
                    } else {
                        unresolved = true;
                    }
                    continue;
                }

                if (STATUS_TODO.equals(taskStatus)) {
                    if (isPayTask(taskId) || TaskAlternative.isTransactionTask(taskId)) {

                        String skipFlag = "transactionSkip::goldenBeans::" + entry.alias + "::" + taskId;
                        if (!Status.hasFlagToday(skipFlag)) {
                            Status.flagToday(skipFlag);
                            Log.goldenBeans("金豆[" + entry.alias + "]任务⏭️[" + taskName
                                    + "]交易/支付类#不申报，不修改黑名单");
                        }
                        continue;
                    }
                    if (goldenbeansRpcCall.TASK_TYPE_EXCHANGE.equals(taskId)) {
                        Log.i(GoldenBeansSupport.TAG, "金豆[" + entry.alias + "]任务⏭️[" + taskName + "]"
                                + (entry == GoldenBeansEntry.ALCHEMY ? "芝麻粒换豆处理" : "肥料换豆处理"));
                        continue;
                    }
                    GoldenBeansSupport.pause(interval);
                    // 多次任务（rightsTimesLimit>1）一次补齐：逐档取不同的策略键，否则第一档落下
                    // 当日标记后后续档位全被挡下、任务停在第一档
                    int rightsTimes = task.optInt("rightsTimes", 0);
                    int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);
                    int remain = rightsTimesLimit > 0 ? Math.min(60, Math.max(0, rightsTimesLimit - rightsTimes)) : 1;
                    boolean anyDone = false;
                    for (int cnt = 0; cnt < remain; cnt++) {
                        // 待领奖、已领取或状态不明时交回外层处理，不继续上报。
                        if (cnt > 0 && probeGoldenBeansStatus(entry, taskId, -1) != TaskAttemptPolicy.ProbeResult.TODO) break;
                        GameTaskAction game = GameTaskAction.parse(task);
                        boolean done = game.kind == GameTaskAction.Kind.NONE
                                ? finishTask(entry, taskId, taskName, rightsTimes + cnt)
                                : finishGameTask(entry, taskId, taskName, rightsTimes + cnt, game);
                        if (!done) {
                            break; // 做不了就收手，不再空转剩余次数
                        }
                        anyDone = true;
                        GoldenBeansSupport.pause(interval);
                    }
                    if (anyDone) {
                        changed = true;
                        GoldenBeansSupport.pause(interval);
                        if (claimAward(entry, taskId, taskName)) {
                            handled++;
                        } else {
                            unresolved = true;
                        }
                    } else {
                        Log.goldenBeans("金豆[" + entry.alias + "]任务⚠️[" + taskName + "]完成失败["
                                + (actionType.isEmpty() ? "UNKNOWN" : actionType) + "]");
                        unresolved = true;
                    }
                    continue;
                }

                Log.record("金豆[" + entry.alias + "]任务⚠️[" + taskName + "]未知状态[" + taskStatus + "]");
                unresolved = true;
            }

            // 核对本轮 doFarmTask 的结果（响应不可信，以任务列表为准）
            if (verifyPendingTasks(entry)) {
                changed = true;
            }

            // 仅在**本轮有新动作**时打统计并重拉列表：total/handled 是列表快照（已领数跨轮恒定），
            // 每轮照打等于重复播报同一组数字；本轮无动作时静默
            if (changed) {
                Log.goldenBeans("金豆[" + entry.alias + "]任务🗂️共[" + total + "个]#完成[" + handled + "个]");
                GoldenBeansSupport.pause(interval);
                goldenbeansRpcCall.pullOf(entry.bizType, entry.source, "FARM_TASK", "TASK_LIST");
            }
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "runTaskList err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
            return false;
        }
        if (!unresolved && allReceived) DailyTask.done("goldenBeansTasks::" + entry.bizType);
        return !unresolved;
    }

    private boolean isBlacklisted(String blacklistKey, String taskName) {
        if (blacklist == null || blacklist.getValue() == null) {
            return false;
        }
        return blacklist.getValue().contains(blacklistKey) || blacklist.getValue().contains(taskName);
    }

    /**
     * 黑名单键：使用服务端稳定标识 taskId（缺失回退 groupId），
     * 避免展示标题变化导致黑名单匹配失效。
     */
    private String blacklistKey(JSONObject task) {
        String taskId = task.optString("taskId", "").trim();
        if (!taskId.isEmpty()) {
            return taskId;
        }
        String groupId = task.optString("groupId", "").trim();
        if (!groupId.isEmpty()) {
            return groupId;
        }
        return displayName(task);
    }

    /** 任务展示名：优先服务端标题（含 taskDisplayConfig.title） */
    private String displayName(JSONObject task) {
        String title = task.optString("title", "").trim();
        if (title.isEmpty()) {
            JSONObject displayConfig = task.optJSONObject("taskDisplayConfig");
            if (displayConfig != null) {
                title = displayConfig.optString("title", "").trim();
            }
        }
        if (title.isEmpty()) {
            title = task.optString("taskId", "").trim();
        }
        return title;
    }

    /** 支付类任务需要用户真实付款，无法自动完成 */
    private boolean isPayTask(String taskId) {
        if (taskId == null || taskId.isEmpty()) {
            return false;
        }
        String upper = taskId.toUpperCase();
        return upper.contains("ZHIFU") || upper.contains("_PAY");
    }

    private boolean finishTask(GoldenBeansEntry entry, String taskId, String taskName, int stage) {
        if (taskId == null || taskId.isEmpty()) {
            Log.i("金豆[" + entry.alias + "]任务⚠️[" + taskName + "]缺少taskId#跳过");
            return false;
        }
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
        // 完成与否一律以任务列表为准（探针 probeGoldenBeansStatus 复核），响应不可信；
        // 兜底后的核对仍交给本模块的 verifyPendingTasks，故 listField 传 null（黑名单由 verify 管）
        // key 带档位：多次任务每推进一档都是新的尝试，否则后续档位会被当日标记挡下
        Outcome outcome = TaskAttemptPolicy.handle(
                "goldenbeans::" + entry.alias + "/" + taskId + "#" + stage, taskName, null,
                () -> attemptFinishTask(entry, taskId, taskName), msg -> Log.goldenBeans(msg),
                new TaskAttemptPolicy.Site(null, "金豆[" + entry.alias + "]任务", null, entry.taskSceneCode,
                        (k) -> probeGoldenBeansStatus(entry, taskId, stage)).withScene(entry.taskSceneCode).withSource(entry.source));
        return outcome == Outcome.DONE;
    }

    private boolean finishGameTask(GoldenBeansEntry entry, String taskId, String title, int stage, GameTaskAction game) throws Exception {
        String label = "金豆[" + entry.alias + "]游戏[" + title + "]";
        if (game.kind != GameTaskAction.Kind.DURATION && game.kind != GameTaskAction.Kind.LEGACY) {
            return false;
        }
        String key = "goldenbeans:" + entry.alias + ":" + taskId + ":" + stage;
        boolean accepted = game.perform(key, label, "goldenbean");
        TaskAttemptPolicy.ProbeResult result = probeGoldenBeansStatus(entry, taskId, stage);
        if (result == TaskAttemptPolicy.ProbeResult.FINISHED || result == TaskAttemptPolicy.ProbeResult.RECEIVED
                || result == TaskAttemptPolicy.ProbeResult.GONE) return true;
        Log.record(label + "：" + (accepted ? "动作已受理" : "动作未确认") + "，任务回查=" + result + "，后续轮次继续回查");
        return false;
    }

    /** 任务提交：做不了的不拉黑、交给兜底方案；其它错误码才算真做不了（仍计入自动拉黑） */
    private Outcome attemptFinishTask(GoldenBeansEntry entry, String taskId, String taskName) {
        try {
            JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.submitTaskOf(
                    entry.bizType, entry.source, entry.taskSceneCode, taskId));
            if (GoldenBeansSupport.ok(jo)) {
                Log.goldenBeans("金豆[" + entry.alias + "]任务🧾上报已受理[" + taskName + "]");
                return Outcome.DONE;
            }
            String failMessage = GoldenBeansSupport.describe(jo);
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 另一种实现方案（见 TaskAlternative）；乐园游戏类任务会被 finishTaskantorchard 以 400000040 拒绝。
            // 本模块自行伪申报并登记同轮核对（verifyPendingTasks），故返回 FORGED 而不是交给通用类。
            // 场景码/来源用本入口自己的（各入口不同），不能用兜底默认的庄园
            if (TaskAlternative.hit(jo, entry.taskSceneCode)) {
                JSONObject triggered = TaskAlternative.trigger(pendingVerifyTasks, taskId, taskName, taskId, entry.taskSceneCode,
                        goldenbeansRpcCall.VERSION, entry.taskSceneCode, entry.source, "金豆[" + entry.alias + "]任务", msg -> Log.goldenBeans(msg));
                return triggered == null ? Outcome.RETRY : Outcome.FORGED;
            }
            // 其它错误码（支付/配置类）= 真做不了，仍计入自动拉黑
            MessageUtil.checkResultCodeAndMarkTaskBlackList("GoldenBeansTaskList", taskId, jo);
            Log.goldenBeans("金豆[" + entry.alias + "]任务⚠️[" + taskName + "]完成失败[" + failMessage + "]");
            return Outcome.UNABLE;
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "finishTask err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
        }
        return Outcome.RETRY;
    }

    /**
     * 核对「已触发但响应不可信」的任务：等几秒后重拉本入口任务列表，**仍未完成**的才计入自动拉黑。
     * 以列表为准的原因：{@code doFarmTask} 会回 102 但任务其实已生效，服务端异步推进状态。
     *
     * @return 是否有任务确认完成（用于决定是否再同步一次列表）
     */
    private boolean verifyPendingTasks(GoldenBeansEntry entry) {
        // 日志前缀含入口别名，故每入口现构一份
        TaskAlternative.VerifyConfig cfg = new TaskAlternative.VerifyConfig(
                "goldenbeans", "GoldenBeansTaskList", "金豆夺宝任务",
                "金豆[" + entry.alias + "]任务", "🧾完成", false, msg -> Log.goldenBeans(msg));
        return TaskAlternative.verify(pendingVerifyTasks, cfg, unknown -> {
            JSONObject syncJo = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    entry.bizType, entry.source, "FARM_TASK", "TASK_LIST"));
            if (!GoldenBeansSupport.ok(syncJo)) {
                return null;
            }
            JSONArray taskList = syncJo.optJSONArray("taskList");
            if (taskList == null) {
                return null;
            }
            Set<String> stillTodo = new LinkedHashSet<>();
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null || !(task.opt("taskId") instanceof String)) return null;
                String taskId = task.optString("taskId", "").trim();
                if (taskId.isEmpty()) return null;
                String status = task.optString("taskStatus").trim().toUpperCase(java.util.Locale.ROOT);
                if (STATUS_TODO.equals(status)) {
                    stillTodo.add(taskId);
                } else if (!(STATUS_FINISHED.equals(status) || STATUS_TO_RECEIVE.equals(status)
                        || STATUS_RECEIVED.equals(status) || STATUS_DONE.equals(status) || "HAS_RECEIVED".equals(status))) unknown.put(taskId, task.optString("taskStatus").trim());
            }
            return stillTodo;
        });
    }

    /** 列表状态探针：重拉本入口任务列表，按 taskId 匹配；仅待办视为未完成（消失即已完成）。 */
    private TaskAttemptPolicy.ProbeResult probeGoldenBeansStatus(GoldenBeansEntry entry, String taskId, int previousRights) {
        try {
            JSONObject syncJo = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                    entry.bizType, entry.source, "FARM_TASK", "TASK_LIST"));
            if (!GoldenBeansSupport.ok(syncJo)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONArray taskList = syncJo.optJSONArray("taskList");
            if (taskList == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null || !(task.opt("taskId") instanceof String) || !(task.opt("taskStatus") instanceof String)
                        || task.optString("taskId").trim().isEmpty()) return TaskAttemptPolicy.ProbeResult.UNKNOWN;
                if (!taskId.equals(task.optString("taskId", "").trim())) {
                    continue;
                }
                String status = task.optString("taskStatus", "").trim().toUpperCase(java.util.Locale.ROOT);
                if ("TODO".equals(status) && previousRights >= 0 && task != null && task.optInt("rightsTimes", -1) > previousRights)
                    return TaskAttemptPolicy.ProbeResult.FINISHED;
                if (STATUS_TODO.equals(status)) {
                    return TaskAttemptPolicy.ProbeResult.TODO;
                }
                // DONE 与 RECEIVED 同义（本文件状态分派处：两者都算"已领取"），FINISHED / TO_RECEIVE 才是"待领"
                if (STATUS_RECEIVED.equals(status) || STATUS_DONE.equals(status) || "HAS_RECEIVED".equals(status)) {
                    return TaskAttemptPolicy.ProbeResult.RECEIVED;
                }
                return "FINISHED".equals(status) || "TO_RECEIVE".equals(status) ? TaskAttemptPolicy.ProbeResult.FINISHED : TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            // 任务已从列表消失：视为已完成且已领
            return TaskAttemptPolicy.ProbeResult.GONE;
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "probeGoldenBeansStatus err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    private boolean claimAward(GoldenBeansEntry entry, String taskId, String taskName) {
        if (taskId == null || taskId.isEmpty()) {
            Log.i("金豆[" + entry.alias + "]任务⚠️[" + taskName + "]缺少taskId#跳过领奖");
            return false;
        }
        try {
            JSONObject jo = GoldenBeansSupport.parse(goldenbeansRpcCall.claimAwardOf(
                    entry.bizType, entry.source, entry.taskSceneCode, taskId));
            if (GoldenBeansSupport.ok(jo)) {
                Log.goldenBeans("金豆[" + entry.alias + "]任务🎖️领取[" + taskName + "]"
                        + GoldenBeansSupport.awardText(jo));
                return true;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
            if (TaskAward.confirmReceivedOrBlackList("金豆[" + entry.alias + "]任务🎖️领取",
                    k -> probeGoldenBeansStatus(entry, taskId, -1), taskId, taskName,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("GoldenBeansTaskList", taskId, jo),
                    msg -> Log.goldenBeans(msg))) {
                return true;
            }
            Log.goldenBeans("金豆[" + entry.alias + "]任务⚠️领取[" + taskName + "]失败["
                    + GoldenBeansSupport.describe(jo) + "]");
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "claimAward err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
        }
        return false;
    }

    /** 把两个入口的任务列表同步到本地 idMap（供配置界面选择），并写入默认黑名单 */
    public void initTaskListMap() {
        try {
            GoldenBeansTaskListMap.load();
            // 默认黑名单：重试也不会有不同结果的任务（键=服务端taskId，值=展示名）
            // 1) 需要真实付款 / 真实业务动作
            // 2) 需要用户亲自确认
            // 3) 芝麻炼金游戏任务：暂时从黑名单移除，让 finishTask() 尝试完成
            Map<String, String> defaultBlackList = new LinkedHashMap<>();
            defaultBlackList.put("GOLDEN_BEAN_TASK_XIANSHANGZHIFU", "线上支付");
            defaultBlackList.put("GOLDEN_BEAN_TASK_YUEBAO", "余额宝真实业务动作");
            defaultBlackList.put("TEST_PUSH_SUBSCRIBE", "订阅消息需真实确认");
            // 芝麻炼金游戏任务已移除黑名单，将通过 finishTask() API 尝试自动完成
            // 预置黑名单以 MessageUtil 登记为准（单一真相，配置页据此标注"默认"）；
            // 上面的 defaultBlackList 仅剩"展示名"用途（下面灌本地 idMap 用）
            Set<String> defaultKeys = MessageUtil.presetBlackList("goldenbeans", "GoldenBeansTaskList");

            for (Map.Entry<String, String> item : defaultBlackList.entrySet()) {
                GoldenBeansTaskListMap.add(item.getKey(), item.getValue());
            }

            // 两个入口的任务场景不同，需要分别同步各自的列表
            for (GoldenBeansEntry entry : GoldenBeansEntry.ALL) {
                JSONObject syncJo = GoldenBeansSupport.parse(goldenbeansRpcCall.pullOf(
                        entry.bizType, entry.source, "FARM_TASK", "TASK_LIST"));
                if (!GoldenBeansSupport.ok(syncJo)) {
                    continue;
                }
                JSONArray taskList = syncJo.optJSONArray("taskList");
                if (taskList == null) {
                    continue;
                }
                for (int i = 0; i < taskList.length(); i++) {
                    JSONObject task = taskList.optJSONObject(i);
                    if (task == null || !entry.taskSceneCode.equals(task.optString("sceneCode", "").trim())) {
                        continue;
                    }
                    String key = blacklistKey(task);
                    if (!key.isEmpty()) {
                        GoldenBeansTaskListMap.add(key, displayName(task));
                    }
                }
            }
            GoldenBeansTaskListMap.save();
            Log.record("同步任务🉑金豆夺宝任务列表");

            if (!autoBlacklist) {
                return;
            }
            ConfigV2 config = ConfigV2.INSTANCE;
            ModelFields modelFields = config.getModelFieldsMap().get("goldenbeans");
            if (modelFields == null) {
                return;
            }
            SelectModelField taskListField = (SelectModelField) modelFields.get("GoldenBeansTaskList");
            if (taskListField == null) {
                return;
            }

            // 2~4. 批量写回黑/白名单并保存（与其它模块统一走同一执行器；本模块没有预置白名单）
            Set<String> whiteList = new LinkedHashSet<>();
            MessageUtil.syncTaskBlackList("金豆夺宝任务", "GoldenBeansTaskList", defaultKeys, whiteList, taskListField);
        } catch (Throwable th) {
            if (th instanceof TaskCancelledException) throw (TaskCancelledException) th;
            Log.i(GoldenBeansSupport.TAG, "initTaskListMap err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
        }
    }
}
