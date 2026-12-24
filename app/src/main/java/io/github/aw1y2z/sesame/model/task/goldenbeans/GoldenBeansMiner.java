package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.aw1y2z.sesame.model.common.GameTaskAction;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MyUtils;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;

/**
 * 金猫矿工：按服务端下发的可抓取次数逐次抓取金豆。
 * <p>
 * 每轮抓取后都以响应里的 taskProgress 为准推进剩余次数；一旦服务端未推进次数、
 * 或要求观看广告，就立刻停止，避免无效重复请求。
 */
public final class GoldenBeansMiner {

    private GoldenBeansMiner() {
    }

    /**
     * 「玩 N 秒得挖矿次数」任务：按任务写明的秒数等满再结项，是否到账以首页回查为准。
     * 每个任务当天只提交一次；要看广告、没写明秒数或在黑名单里的不做。
     *
     * @return 是否有任务确认完成
     */
    private static boolean runExtraTasks(JSONObject minerInfo, int interval, Set<String> blacklist) throws Exception {
        boolean confirmed = false;
        JSONArray tasks = minerInfo.optJSONArray("chanceExtraTasks");
        for (int i = 0; tasks != null && i < tasks.length(); i++) {
            JSONObject task = tasks.optJSONObject(i);
            String taskId = task == null ? "" : task.optString("taskId", "").trim();
            if (taskId.isEmpty() || !isExtraTodo(task) || task.optBoolean("requiresAdComplete", false)) {
                continue;
            }
            String flag = "goldenBeans::minerExtra::" + taskId;
            if (Status.hasFlagToday(flag)) {
                continue;
            }
            JSONObject biz = task.optJSONObject("bizInfo");
            if (biz == null) biz = MyUtils.newJSONObject(task.optString("bizInfo", ""));
            String title = biz.optString("title", taskId), desc = biz.optString("desc", "");
            if (blacklist != null && (blacklist.contains(taskId) || blacklist.contains(title))) {
                continue;
            }
            int seconds = GameTaskAction.secondsInText(desc, title, taskId);
            String label = "金猫矿工额外任务[" + title + "]";
            if (seconds <= 0) {
                Log.record(label + "：跳过，任务未写明时长");
                continue;
            }
            if (!GameTaskAction.waitCountdown("miner:" + taskId, seconds, label)) {
                Log.record(label + "：计时未完成，未提交");
                continue;
            }
            Status.flagToday(flag);
            JSONObject finish = GoldenBeansSupport.parse(goldenbeansRpcCall.finishMinerExtraTask(
                    taskId, task.optString("sceneCode", "GOLDEN_BEAN_MINER")));
            GoldenBeansSupport.pause(interval);
            JSONObject after = GoldenBeansSupport.parse(goldenbeansRpcCall.minerHome());
            JSONObject afterMiner = GoldenBeansSupport.ok(after) ? after.optJSONObject("minerInfo") : null;
            if (GoldenBeansSupport.ok(finish) && afterMiner != null && !hasExtraTodo(afterMiner, taskId)) {
                confirmed = true;
                JSONObject award = finish.optJSONObject("finishAwardResultVO");
                int gained = award == null ? 0 : award.optInt("deltaAwardCount", 0);
                Log.goldenBeans("金猫矿工⛏️完成额外任务[" + title + "]" + (gained > 0 ? "#获得挖矿次数[" + gained + "]" : ""));
            } else {
                Log.record(label + "：提交" + (GoldenBeansSupport.ok(finish) ? "已受理" : "未受理["
                        + GoldenBeansSupport.describe(finish) + "]") + "，"
                        + (afterMiner == null ? "回查失败" : "回查未确认完成") + "，今日不再提交");
            }
        }
        return confirmed;
    }

    private static boolean isExtraTodo(JSONObject task) {
        JSONObject spm = task.optJSONObject("spmExtend");
        return spm != null && spm.optString("iepTaskTracer", "").contains("taskStatus:TODO");
    }

    private static boolean hasExtraTodo(JSONObject minerInfo, String taskId) {
        JSONArray tasks = minerInfo.optJSONArray("chanceExtraTasks");
        for (int i = 0; tasks != null && i < tasks.length(); i++) {
            JSONObject task = tasks.optJSONObject(i);
            if (task != null && taskId.equals(task.optString("taskId", "").trim()) && isExtraTodo(task)) return true;
        }
        return false;
    }

    public static void run(int interval, Set<String> blacklist) {
        try {
            JSONObject indexJo = GoldenBeansSupport.parse(goldenbeansRpcCall.minerHome());
            if (!GoldenBeansSupport.ok(indexJo)) {
                Log.goldenBeans("金猫矿工⚠️首页查询失败[" + GoldenBeansSupport.describe(indexJo) + "]");
                return;
            }
            if (!indexJo.has("enabled")) {
                Log.goldenBeans("金猫矿工⚠️响应缺少enabled");
                return;
            }
            if (!indexJo.optBoolean("enabled", false)) {
                Log.goldenBeans("金猫矿工⏸️服务端未启用");
                return;
            }
            JSONObject minerInfo = indexJo.optJSONObject("minerInfo");
            if (minerInfo == null) {
                Log.goldenBeans("金猫矿工⚠️响应缺少矿工信息");
                return;
            }
            if (runExtraTasks(minerInfo, interval, blacklist)) {
                indexJo = GoldenBeansSupport.parse(goldenbeansRpcCall.minerHome());
                minerInfo = GoldenBeansSupport.ok(indexJo) ? indexJo.optJSONObject("minerInfo") : null;
                if (minerInfo == null) {
                    Log.goldenBeans("金猫矿工⚠️额外任务后首页查询失败，本轮不抓取");
                    return;
                }
            }
            JSONObject taskProgress = minerInfo.optJSONObject("taskProgress");
            if (taskProgress == null || !taskProgress.has("canGrab") || !taskProgress.has("remainingTimes")) {
                Log.goldenBeans("金猫矿工⚠️响应缺少可抓取状态");
                return;
            }
            if (!taskProgress.optBoolean("canGrab", false)) {
                Log.i("金猫矿工⏸️今日无可抓取次数");
                return;
            }

            // 已经抓取过的格子不再重复抓取
            Set<String> grabbedItemIds = new HashSet<>();
            JSONObject progress = minerInfo.optJSONObject("progress");
            JSONArray alreadyGrabbed = progress != null ? progress.optJSONArray("grabbedItemIds") : null;
            if (alreadyGrabbed != null) {
                for (int i = 0; i < alreadyGrabbed.length(); i++) {
                    String itemId = alreadyGrabbed.optString(i, "").trim();
                    if (!itemId.isEmpty()) {
                        grabbedItemIds.add(itemId);
                    }
                }
            }

            JSONObject currentLevel = minerInfo.optJSONObject("currentLevel");
            JSONArray items = currentLevel != null ? currentLevel.optJSONArray("items") : null;
            if (items == null) {
                Log.goldenBeans("金猫矿工⚠️首页缺少items");
                return;
            }
            List<String> beanItemIds = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String itemId = item.optString("itemId", "").trim();
                if ("BEAN".equals(item.optString("type", "")) && !itemId.isEmpty()
                        && !grabbedItemIds.contains(itemId)) {
                    beanItemIds.add(itemId);
                }
            }

            int candidateIndex = 0;
            int remainingTimes = taskProgress.optInt("remainingTimes", 0);
            boolean canGrab = taskProgress.optBoolean("canGrab", false);
            int grabbedTimes = 0;
            while (canGrab && remainingTimes > 0) {
                String itemId = candidateIndex < beanItemIds.size() ? beanItemIds.get(candidateIndex) : "";
                String expectedResult = itemId.isEmpty() ? "EMPTY" : "BEAN";
                GoldenBeansSupport.pause(interval);
                JSONObject grabResponse = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.grabBean(expectedResult, itemId));
                if (!GoldenBeansSupport.ok(grabResponse)) {
                    Log.goldenBeans("金猫矿工⚠️抓取失败[" + GoldenBeansSupport.describe(grabResponse) + "]");
                    return;
                }
                goldenbeansRpcCall.pullBySource(goldenbeansRpcCall.MINER_PAGE_SOURCE, "JAR_INFO");
                if (grabResponse.optBoolean("needAd", false)) {
                    Log.i("金猫矿工⚠️需观看广告#待人工处理");
                    return;
                }
                if ("BEAN".equals(expectedResult)) {
                    candidateIndex++;
                }
                JSONObject updated = grabResponse.optJSONObject("taskProgress");
                if (updated == null || !updated.has("canGrab") || !updated.has("remainingTimes")) {
                    Log.goldenBeans("金猫矿工⚠️响应缺少可抓取状态");
                    return;
                }
                int updatedRemaining = updated.optInt("remainingTimes", remainingTimes);
                if (updatedRemaining >= remainingTimes) {
                    Log.goldenBeans("金猫矿工⚠️次数未推进[" + remainingTimes + "→" + updatedRemaining + "]");
                    return;
                }
                remainingTimes = updatedRemaining;
                canGrab = updated.optBoolean("canGrab", false);
                grabbedTimes++;
                Log.goldenBeans("金猫矿工⛏️抓取[第" + grabbedTimes + "次]"
                        + GoldenBeansSupport.awardText(grabResponse));
            }
            Log.goldenBeans("金猫矿工⛏️完成#共抓取[" + grabbedTimes + "]次");
        } catch (TaskCancelledException cancelled) {
            throw cancelled;
        } catch (Throwable th) {
            Log.i(GoldenBeansSupport.TAG, "runMiner err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
        }
    }
}
