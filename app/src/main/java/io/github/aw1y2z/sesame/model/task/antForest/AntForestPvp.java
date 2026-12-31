package io.github.aw1y2z.sesame.model.task.antForest;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.MyUtils;
import io.github.aw1y2z.sesame.util.Statistics;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;
import static io.github.aw1y2z.sesame.model.task.antForest.AntForestV2.*;

final class AntForestPvp {

    private static final String TAG = AntForestPvp.class.getSimpleName();
    private static final Pattern ENERGY_PRIZE = Pattern.compile("(\\d+)g能量");
    private final AntForestV2 host;

    AntForestPvp(AntForestV2 host) {
        this.host = host;
    }

    static boolean updateUserConfigEnergyPvp() {
        try {
            String Str = AntForestRpcCall.queryUserTag();
            JSONObject Jo = MyUtils.newJSONObject(Str);
            if (!MessageUtil.checkResultCode(TAG, Jo)) {
                Log.record("queryUserTag 查询1V1状态返回异常");
                return false;
            }
            JSONObject tagMap = Jo.optJSONObject("tagMap");
            if (tagMap != null) {
                if (!tagMap.has("energyPvp")) {
                    Log.record("查询1V1无状态返回[无法参加]若出现标识立马为大人开启");
                    return false;
                }
                String energyPvp = tagMap.optString("energyPvp");
                if (energyPvp.equals("Y")) {
                    return true;
                }
            }
            //自动开启挑战
            String updateStr = AntForestRpcCall.updateUserConfigEnergyPvp(true);
            JSONObject updateJo = MyUtils.newJSONObject(updateStr);
            if (!MessageUtil.checkResultCode(TAG, updateJo)) {
                Log.record("updateUserConfigEnergyPvp 返回异常");
            } else {
                Log.forest("比赛情况🆚1V1能量挑战成功开启");
                return true;
            }
            return false;
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable th) {
            Log.err(TAG, "updateUserConfigEnergyPvp err:", th);
        }
        return false;
    }

    static void queryPvpHomeInfo(boolean recycleQuiz) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntForestRpcCall.queryPvpHomeInfo());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            if (recycleQuiz) {
                answerRecycleQuiz(jo.optJSONObject("quizAdSlotInfo"));
            }
            JSONObject currentEnergyPvpBattleRecord = jo.optJSONObject("currentEnergyPvpBattleRecord");
            if (currentEnergyPvpBattleRecord != null) {
                //获取1v1比赛情况
                String attackerDisplayName = currentEnergyPvpBattleRecord.optString("attackerDisplayName");
                int attackerEnergy = currentEnergyPvpBattleRecord.optInt("attackerEnergy");
                int attackerWinCount = currentEnergyPvpBattleRecord.optInt("attackerWinCount");
                String battleType = currentEnergyPvpBattleRecord.optString("battleType");
                String defenderDisplayName = currentEnergyPvpBattleRecord.optString("defenderDisplayName");
                int defenderEnergy = currentEnergyPvpBattleRecord.optInt("defenderEnergy");
                int defenderWinCount = currentEnergyPvpBattleRecord.optInt("defenderWinCount");
                String battleStatus = currentEnergyPvpBattleRecord.optString("battleStatus");
                Log.record("比赛情况🆚" + battleType + "赛" + battleStatus + "[" + attackerDisplayName + "]" + attackerWinCount + "胜(" + attackerEnergy + "g)VS[" + defenderDisplayName + "]" + defenderWinCount + "胜(" + defenderEnergy + "g)");
                //领取奖励
                if (currentEnergyPvpBattleRecord.optBoolean("hasReward")) {
                    jo = MyUtils.newJSONObject(AntForestRpcCall.receivePvpRewards());
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        return;
                    }
                    JSONArray receivedRewards = jo.optJSONArray("receivedRewards");
                    for (int i = 0; receivedRewards != null && i < receivedRewards.length(); i++) {
                        JSONObject reward = receivedRewards.optJSONObject(i);
                        if (reward == null) {
                            continue;
                        }
                        String rewardName = reward.optString("rewardName");
                        String rewardType = reward.optString("rewardType");
                        if ("energy".equals(rewardType)) {
                            int energy = reward.optInt("energy");
                            Log.forest("领取奖励🎖️1V1[" + rewardName + "]");
                            Statistics.addData(Statistics.DataType.COLLECTED, energy);
                        } else {
                            Log.forest("领取奖励🎖️1V1[" + rewardName + "]");
                        }
                    }

                }
            }
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable th) {
            Log.err(TAG, "queryPvpHomeInfo err:", th);
        }

    }

    /** Android 的 optString 遇到 JSON null 会返回字符串 "null"，标识类字段按缺失处理。 */
    private static String text(JSONObject object, String key) {
        return object.isNull(key) ? "" : object.optString(key);
    }

    /** 回收竞猜：没有 AI 或 AI 没给出有效答案就不提交，不猜。 */
    private static void answerRecycleQuiz(JSONObject slot) {
        if (slot == null) {
            return;
        }
        if (!AnswerAI.isAvailable()) {
            Log.record("1V1竞猜：AI答题未启用或未配置，跳过");
            return;
        }
        try {
            String slotId = text(slot, "adSlotId");
            String adId = text(slot, "defaultAdId");
            JSONArray adIds = slot.optJSONArray("adIdList");
            if (adId.isEmpty() && adIds != null && !adIds.isNull(0)) {
                adId = adIds.optString(0);
            }
            String flag = "Forest::pvpRecycleQuiz::" + adId;
            int attempts = Status.getIntFlagToday(flag);
            if (slotId.isEmpty() || adId.isEmpty() || Status.hasFlagToday(flag) || attempts >= 3) {
                return;
            }
            JSONObject jo = MyUtils.newJSONObject(AntForestRpcCall.queryPvpQuizContent(adId, slotId));
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            JSONObject content = jo.optJSONObject("content");
            if (content == null) {
                return;
            }
            if (content.optBoolean("answered")) {
                Status.flagToday(flag);
                return;
            }
            String questionId = text(content, "questionId");
            JSONArray answers = content.optJSONArray("answers");
            List<String> ids = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            for (int i = 0; answers != null && i < answers.length(); i++) {
                JSONObject answer = answers.optJSONObject(i);
                if (answer == null || text(answer, "answerId").isEmpty() || text(answer, "text").isEmpty()) {
                    continue;
                }
                ids.add(answer.optString("answerId"));
                texts.add(answer.optString("text"));
            }
            if (questionId.isEmpty() || ids.isEmpty()) {
                Log.record("1V1竞猜：缺少题目或选项，跳过");
                return;
            }
            Status.setIntFlagToday(flag, attempts + 1); // 每题每天最多问 3 次 AI，没答案或提交失败都算
            int index = AnswerAI.getAiAnswerIndex(content.optString("questionText"), texts);
            if (index < 0) {
                Log.record("1V1竞猜：AI未返回有效答案，未提交（今日第" + (attempts + 1) + "/3次）");
                return;
            }
            TimeUtil.sleep(500);
            String submitAdId = text(content, "adId");
            JSONObject result = MyUtils.newJSONObject(AntForestRpcCall.submitPvpQuizAnswer(submitAdId.isEmpty() ? adId : submitAdId, questionId, ids.get(index)));
            if (!MessageUtil.checkSuccess(TAG, result)) {
                return;
            }
            Status.flagToday(flag);
            JSONObject correct = result.optJSONObject("correctAnswer");
            Log.forest("1V1竞猜📝回答" + (result.optBoolean("correct") ? "正确[" : "错误[") + texts.get(index) + "]"
                    + (result.optBoolean("correct") || correct == null ? "" : "，正确答案[" + correct.optString("text") + "]"));
            String bizNo = text(result, "outBizNo");
            if (!bizNo.isEmpty()) {
                TimeUtil.sleep(500);
                recordQuizReward(bizNo);
            }
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable th) {
            Log.err(TAG, "answerRecycleQuiz err:", th);
        }
    }

    /** 提交后服务端直接抽奖发放，这里只查询记录。 */
    private static void recordQuizReward(String bizNo) {
        JSONObject jo = MyUtils.newJSONObject(AntForestRpcCall.queryPvpQuizLotteryResult(bizNo));
        if (!MessageUtil.checkResultCode(TAG, jo)) {
            return;
        }
        JSONObject handler = jo.optJSONObject("combineHandlerVOMap");
        JSONObject lottery = handler == null ? null : handler.optJSONObject("queryWelfareLotteryResult");
        JSONArray prizes = lottery == null ? null : lottery.optJSONArray("drawInfoList");
        for (int i = 0; prizes != null && i < prizes.length(); i++) {
            JSONObject prize = prizes.optJSONObject(i);
            if (prize == null || prize.optString("prizeName").isEmpty() || prize.optInt("prizeNum") <= 0
                    || "NONE".equals(prize.optString("prizeType"))) {
                continue;
            }
            Log.forest("1V1竞猜🎁获得[" + prize.optString("prizeName") + "*" + prize.optInt("prizeNum") + "]");
            Matcher energy = ENERGY_PRIZE.matcher(prize.optString("prizeName"));
            if (energy.find()) {
                Statistics.addData(Statistics.DataType.COLLECTED, Integer.parseInt(energy.group(1)) * prize.optInt("prizeNum"));
            }
        }
    }

    /** 到点后我方能量仍少于对手时用一张换对手卡，每天最多一次。 */
    static void changeDefenderIfNeeded(int hour) {
        String flag = "Forest::pvpChangeDefender";
        try {
            if (MyUtils.getInstance().get(Calendar.HOUR_OF_DAY) < hour || Status.hasFlagToday(flag)) {
                return;
            }
            JSONObject home = MyUtils.newJSONObject(AntForestRpcCall.queryPvpHomeInfo());
            if (!MessageUtil.checkResultCode(TAG, home) || !home.optBoolean("hasSwitchDefenderEntry")) {
                return;
            }
            JSONObject battle = home.optJSONObject("currentEnergyPvpBattleRecord");
            // 卡用掉就没了：能量字段缺失、不能确认自己是 attacker 时都不动
            if (battle == null || !"PROGRESSING".equals(battle.optString("battleStatus")) || text(battle, "defenderId").isEmpty()
                    || !(battle.opt("attackerEnergy") instanceof Number) || !(battle.opt("defenderEnergy") instanceof Number)
                    || text(battle, "attackerId").isEmpty() || !text(battle, "attackerId").equals(UserIdMap.getCurrentUid())
                    || battle.optInt("attackerEnergy") >= battle.optInt("defenderEnergy")) {
                return;
            }
            String propId = findChangeDefenderPropId();
            if (propId.isEmpty()) {
                Log.record("1V1换对手：能量落后，但没有换对手卡");
                return;
            }
            TimeUtil.sleep(0);
            Status.flagToday(flag); // 先记再发：结果不明时当天不再用第二张
            JSONObject used = MyUtils.newJSONObject(AntForestRpcCall.consumePvpChangeDefenderProp(propId));
            if ("RPC_SKIPPED".equals(used.optString("error"))) {
                Status.clearFlag(flag);
                return;
            }
            if (!MessageUtil.checkResultCode(TAG, used)) {
                Log.record("1V1换对手：使用结果未确认，今日不再使用");
                return;
            }
            Log.forest("1V1换对手🔄我方[" + battle.optInt("attackerEnergy") + "g]少于对手[" + battle.optInt("defenderEnergy") + "g]，已使用换对手卡");
            TimeUtil.sleep(3000);
            JSONObject after = MyUtils.newJSONObject(AntForestRpcCall.queryPvpHomeInfo());
            JSONObject next = MessageUtil.checkResultCode(TAG, after) ? after.optJSONObject("currentEnergyPvpBattleRecord") : null;
            if (next != null && !text(next, "defenderId").isEmpty() && !next.optString("defenderId").equals(battle.optString("defenderId"))) {
                Log.forest("1V1换对手🔄新对手[" + next.optString("defenderDisplayName") + "]" + next.optInt("defenderEnergy") + "g");
            } else {
                Log.record("1V1换对手：道具已受理，回查尚未看到新对手");
            }
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable th) {
            Log.err(TAG, "changeDefenderIfNeeded err:", th);
        }
    }

    private static String findChangeDefenderPropId() {
        JSONObject jo = MyUtils.newJSONObject(AntForestRpcCall.queryPvpChangeDefenderPropList());
        JSONArray props = MessageUtil.checkResultCode(TAG, jo) ? jo.optJSONArray("forestPropVOList") : null;
        for (int i = 0; props != null && i < props.length(); i++) {
            JSONObject prop = props.optJSONObject(i);
            JSONArray ids = prop == null ? null : prop.optJSONArray("propIdList");
            if (ids != null && "pvpChangeDefenderCard".equals(prop.optString("propGroup")) && prop.optInt("holdsNum") > 0
                    && !ids.isNull(0) && !ids.optString(0).isEmpty()) {
                return ids.optString(0);
            }
        }
        return "";
    }

    static void receivePvpRewards() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntForestRpcCall.checkRewardqueryMiscInfo());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject combineHandlerVOMap = jo.optJSONObject("combineHandlerVOMap");
            if (combineHandlerVOMap != null) {
                JSONObject energyPvpInfo = combineHandlerVOMap.optJSONObject("energyPvpInfo");
                if (energyPvpInfo != null) {
                    //领取奖励
                    if (energyPvpInfo.optBoolean("hasReward")) {
                        jo = MyUtils.newJSONObject(AntForestRpcCall.receivePvpRewards());
                        if (!MessageUtil.checkResultCode(TAG, jo)) {
                            return;
                        }
                        JSONArray receivedRewards = jo.optJSONArray("receivedRewards");
                        if (receivedRewards != null) {
                            for (int i = 0; i < receivedRewards.length(); i++) {
                                JSONObject reward = receivedRewards.optJSONObject(i);
                                if (reward == null) {
                                    continue;
                                }
                                String rewardName = reward.optString("rewardName");
                                String rewardType = reward.optString("rewardType");
                                if ("energy".equals(rewardType)) {
                                    int energy = reward.optInt("energy");
                                    Log.forest("领取奖励🎖️1V1[" + rewardName + "]");
                                    Statistics.addData(Statistics.DataType.COLLECTED, energy);
                                } else {
                                    Log.forest("领取奖励🎖️1V1[" + rewardName + "]");
                                }
                            }
                        }
                    }
                }
            }
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable th) {
            Log.err(TAG, "receivePvpRewards err:", th);
        }
    }
}
