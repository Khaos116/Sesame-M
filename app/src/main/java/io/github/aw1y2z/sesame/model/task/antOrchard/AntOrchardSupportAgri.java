package io.github.aw1y2z.sesame.model.task.antOrchard;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import io.github.aw1y2z.sesame.data.task.TaskLifecycle;
import io.github.aw1y2z.sesame.model.common.GameTaskAction;
import io.github.aw1y2z.sesame.rpc.intervallimit.RpcRequestGuard;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MyUtils;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 助农刮刮卡：领取已达标的累计施肥成就，再刮掉活动内施肥送的存量卡（活动结束未刮清零）。
 * 只刮已有的卡，刮出的券与购买权益留在账户里，不下单、不购买。
 */
final class AntOrchardSupportAgri {
    private static final String TAG = "AntOrchardSupportAgri";
    private static final String NAME = "助农刮刮卡";
    /** 官方一键连刮每批上限 */
    private static final int BATCH = 5;
    private static final int MAX_BATCHES = 60;

    private AntOrchardSupportAgri() {
    }

    static void run() {
        try (TaskLifecycle.Work work = TaskLifecycle.enter()) {
            if (work == null) return;
            JSONObject detail = queryDetail(currentPeriod());
            JSONObject activity = detail == null ? null : detail.optJSONObject("activity");
            String periodId = activity == null ? "" : activity.optString("periodId");
            if (periodId.isEmpty()) {
                if (detail != null) Log.record(NAME + "：跳过，当前没有进行中的活动期次");
                return;
            }
            // 服务端给的是绝对时间戳，直接比较，不涉及时区
            long claimEnd = activity.optLong("claimEndTime");
            if (claimEnd > 0 && System.currentTimeMillis() > claimEnd) {
                Log.record(NAME + "：跳过，本期已过领取截止时间");
                return;
            }
            claimStages(periodId, detail);
            scratch(periodId, activity);
        } catch (TaskCancelledException cancelled) {
            throw cancelled;
        } catch (Throwable t) {
            Log.record(NAME + "：异常中止，结果以活动页面为准（" + t.getClass().getSimpleName() + "）");
            Log.err(TAG, "run err:", t);
        }
    }

    /** 首页懒加载里带当前期次；取不到时传空，由服务端返回当前期。 */
    private static String currentPeriod() {
        JSONObject index = MyUtils.newJSONObject(AntOrchardRpcCall.orchardLazyIndex());
        JSONObject info = index.optJSONObject("supportAgriInfo");
        JSONObject activity = info == null ? null : info.optJSONObject("activity");
        return activity == null ? "" : activity.optString("periodId");
    }

    private static JSONObject queryDetail(String periodId) {
        JSONObject detail = MyUtils.newJSONObject(AntOrchardRpcCall.querySupportAgriActivity(periodId));
        return accepted(detail, "查询活动") ? detail : null;
    }

    private static boolean accepted(JSONObject response, String step) {
        if (GameTaskAction.accepted(response)) return true;
        Log.record(NAME + "：" + step + "失败#状态码=" + response.optString("resultCode", "未返回")
                + "#原因=" + RpcRequestGuard.errorMessage(response));
        return false;
    }

    private static JSONObject claimableStage(JSONObject detail, Set<String> tried) {
        JSONObject personal = detail == null ? null : detail.optJSONObject("personal");
        JSONArray stages = personal == null ? null : personal.optJSONArray("stages");
        for (int i = 0; stages != null && i < stages.length(); i++) {
            JSONObject stage = stages.optJSONObject(i);
            if (stage != null && Boolean.TRUE.equals(stage.opt("claimable"))
                    && !stage.optString("stageId").isEmpty() && !tried.contains(stage.optString("stageId"))) return stage;
        }
        return null;
    }

    /** 每档只提交一次，是否到账只看回查里 claimable 是否变为 false。 */
    private static void claimStages(String periodId, JSONObject detail) {
        Set<String> tried = new HashSet<>();
        for (JSONObject stage; (stage = claimableStage(detail, tried)) != null; ) {
            String stageId = stage.optString("stageId");
            tried.add(stageId);
            String label = NAME + "🎖️成就[" + stageName(stage) + "]";
            boolean ok = accepted(MyUtils.newJSONObject(AntOrchardRpcCall.claimSupportAgriReward(periodId, stageId)),
                    "领取成就[" + stageName(stage) + "]");
            TimeUtil.sleep(900);
            detail = queryDetail(periodId);
            if (detail == null) {
                Log.record(label + "：领取" + (ok ? "已受理" : "未受理") + "，回查失败，本轮停止领取");
                return;
            }
            if (Boolean.FALSE.equals(stageClaimable(detail, stageId))) {
                Log.farm(label + "领取成功" + stageRewards(stage));
            } else {
                Log.record(label + "：领取" + (ok ? "已受理" : "未受理") + "，回查未确认到账");
            }
        }
    }

    private static Boolean stageClaimable(JSONObject detail, String stageId) {
        JSONObject personal = detail.optJSONObject("personal");
        JSONArray stages = personal == null ? null : personal.optJSONArray("stages");
        for (int i = 0; stages != null && i < stages.length(); i++) {
            JSONObject stage = stages.optJSONObject(i);
            if (stage != null && stageId.equals(stage.optString("stageId"))) return stage.optBoolean("claimable");
        }
        return null;
    }

    private static String stageName(JSONObject stage) {
        JSONObject badge = stage.optJSONObject("badge");
        JSONObject display = badge == null ? null : badge.optJSONObject("badgeDisplayInfo");
        String name = display == null ? "" : display.optString("medalName");
        return name.isEmpty() ? "累计施肥" : name;
    }

    private static String stageRewards(JSONObject stage) {
        StringBuilder text = new StringBuilder();
        JSONArray prizes = stage.optJSONArray("prizes");
        for (int i = 0; prizes != null && i < prizes.length(); i++) {
            JSONObject prize = prizes.optJSONObject(i);
            if (prize == null) continue;
            JSONObject display = prize.optJSONObject("prizeDisplayInfo");
            String name = display == null ? "" : display.optString("name");
            if (name.isEmpty() && prize.optInt("amount") > 0) name = prize.optInt("amount") + "g肥料";
            if (!name.isEmpty()) text.append(text.length() == 0 ? "" : "、").append(name);
        }
        return text.length() == 0 ? "" : "#获得[" + text + "]";
    }

    private static int available(JSONObject detail) {
        JSONObject personal = detail == null ? null : detail.optJSONObject("personal");
        return personal == null ? -1 : personal.optInt("availableDrawTimes", -1);
    }

    /** 服务端字段名就是 blance（原文拼写） */
    private static int balance(JSONObject response) {
        JSONObject asset = response.optJSONObject("drawAsset");
        return asset == null ? -1 : asset.optInt("blance", -1);
    }

    private static void scratch(String periodId, JSONObject activity) {
        int remain = available(queryDetail(periodId));
        if (remain <= 0) {
            Log.record(NAME + (remain == 0 ? "：没有可刮的卡" : "：未取到剩余张数，本轮不刮"));
            return;
        }
        String status = activity.optString("status");
        String activityId = activity.optString("drawActivityId"), scene = activity.optString("drawScene");
        if (!"COUNTING".equals(status) && !"ENDING".equals(status) || activityId.isEmpty() || scene.isEmpty()) {
            Log.record(NAME + "：当前阶段[" + status + "]不可刮或缺少抽奖标识，保留" + remain + "张");
            return;
        }
        int synced = balance(MyUtils.newJSONObject(AntOrchardRpcCall.enterSupportAgriDraw(activityId, scene)));
        if (synced >= 0) remain = synced;
        final int start = remain;
        long manure = 0;
        int others = 0;
        for (int batch = 0; remain > 0 && batch < MAX_BATCHES; batch++) {
            JSONObject response = MyUtils.newJSONObject(
                    AntOrchardRpcCall.batchDrawSupportAgri(activityId, scene, Math.min(remain, BATCH)));
            boolean ok = accepted(response, "刮卡");
            JSONArray results = ok ? response.optJSONArray("drawResultList") : null;
            for (int i = 0; results != null && i < results.length(); i++) {
                JSONObject result = results.optJSONObject(i);
                JSONObject prize = result == null ? null : result.optJSONObject("prizeVO");
                if (prize == null) continue;
                int grams = manureGrams(prize);
                if (grams > 0) manure += grams;
                else others++;
            }
            TimeUtil.sleep(900);
            // 余额没有下降就收手：回执不明时重发会多刮，宁可留到下轮
            int after = ok ? balance(response) : -1;
            if (after < 0) after = available(queryDetail(periodId));
            if (after < 0 || after >= remain) {
                Log.record(NAME + "：刮卡后剩余张数未确认下降（" + remain + "→" + (after < 0 ? "未知" : after) + "），本轮停止");
                if (after >= 0) remain = after;
                break;
            }
            remain = after;
        }
        if (remain < start) {
            Log.farm(NAME + "🎰刮开[" + (start - remain) + "张]" + (manure > 0 ? "#获得[" + manure + "g肥料]" : "")
                    + (others > 0 ? "#另得[卡券/权益*" + others + "]" : "") + (remain > 0 ? "#剩余[" + remain + "张]" : ""));
        }
    }

    /** 直接入账的肥料返回克数；券类和未知奖品返回 0。 */
    private static int manureGrams(JSONObject prize) {
        String name = prize.optString("prizeName", prize.optString("prizePopDesc"));
        String id = prize.optString("prizeId").toLowerCase(Locale.ROOT);
        if (name.contains("券") || name.contains("折")
                || !(name.contains("肥") || id.contains("feiliao") || id.contains("manure"))) return 0;
        return Math.max(0, prize.optInt("decideAwardCount"));
    }
}
