package io.github.aw1y2z.sesame.model.task.antOcean;

import io.github.aw1y2z.sesame.util.DailyTask;
import io.github.aw1y2z.sesame.util.MyUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskLifecycle;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.entity.AlipayAntOceanAntiepTaskList;
import io.github.aw1y2z.sesame.entity.AlipayAntOceanFishBlackList;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI;
import io.github.aw1y2z.sesame.model.task.antFarm.AntFarm.TaskStatus;
import io.github.aw1y2z.sesame.model.task.antForest.AntForestRpcCall;
import io.github.aw1y2z.sesame.util.JsonUtil;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Statistics;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.rpc.intervallimit.RpcRequestGuard;
import io.github.aw1y2z.sesame.util.idMap.AntOceanAntiepTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.AntOceanFishBlackListMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * @author Constanline
 * @since 2023/08/01
 */
public class AntOcean extends ModelTask {
    private static final String TAG = AntOcean.class.getSimpleName();

    /**
     * 获取任务名称
     *
     * @return 海洋任务名称
     */
    @Override
    public String getName() {
        return "海洋";
    }

    /**
     * 获取任务分组
     *
     * @return 森林分组
     */
    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OCEAN;
    }

    private BooleanModelField queryTaskList;
    private BooleanModelField AutoAntOceanAntiepTaskList;
    private SelectModelField AntOceanAntiepTaskList;
    private BooleanModelField AutoAntOceanFishBlackList;  // 自动添加摸鱼黑名单
    private SelectModelField AntOceanFishBlackList;  // 摸鱼黑名单列表
    private ChoiceModelField cleanOceanType;
    private SelectModelField cleanOceanList;
    private BooleanModelField recommendedSailing;
    private BooleanModelField giveFriendPiece;
    private BooleanModelField exchangeUniversalPiece;
    private BooleanModelField useUniversalPiece;
    private BooleanModelField replica;
    private BooleanModelField antfishEnable;  // 开启摸鱼功能
    private BooleanModelField antfishAppraise;  // 摸鱼点赞得能量
    private BooleanModelField antfishAutoTask;  // 自动完成任务获得次数
    private BooleanModelField antfishScientificRelease;


    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(queryTaskList = new BooleanModelField("queryTaskList", "海洋任务", false));
        modelFields.addField(AutoAntOceanAntiepTaskList = new BooleanModelField("AutoAntOceanAntiepTaskList", "海洋任务 | 自动黑名单", true).setDependsOn("queryTaskList"));
        modelFields.addField(AntOceanAntiepTaskList = new SelectModelField("AntOceanAntiepTaskList", "海洋任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntOceanAntiepTaskList::getList).setDependsOn("AutoAntOceanAntiepTaskList"));
        modelFields.addField(cleanOceanType = new ChoiceModelField("cleanOceanType", "清理海域 | 动作", CleanOceanType.NONE, CleanOceanType.nickNames));
        modelFields.addField(cleanOceanList = new SelectModelField("cleanOceanList", "清理海域 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("cleanOceanType"));
        modelFields.addField(recommendedSailing = new BooleanModelField("recommendedSailing", "好友清理任务 | 推荐航行", false).setDependsOn("queryTaskList").setDescription("遵守清理海域动作/好友列表，每日最多查询20次推荐；任务清理一位即止"));
        modelFields.addField(giveFriendPiece = new BooleanModelField("giveFriendPiece", "清理好友后 | 赠送碎片", false).setDescription("清理成功后尝试赠送，每位好友每天最多一次、总计最多20次，不补兑碎片"));
        modelFields.addField(exchangeUniversalPiece = new BooleanModelField("exchangeUniversalPiece", "万能拼图 | 制作", false));
        modelFields.addField(useUniversalPiece = new BooleanModelField("useUniversalPiece", "万能拼图 | 使用", false));
        modelFields.addField(replica = new BooleanModelField("replica", "潘多拉海域", false));
        modelFields.addField(antfishEnable = new BooleanModelField("antfishEnable", "海洋摸鱼 | 开启摸鱼", false));
        modelFields.addField(antfishAppraise = new BooleanModelField("antfishAppraise", "海洋摸鱼|点赞30次", false).setDependsOn("antfishEnable"));
        modelFields.addField(antfishAutoTask = new BooleanModelField("antfishAutoTask", "海洋摸鱼 | 摸鱼任务", false).setDependsOn("antfishEnable"));
        modelFields.addField(antfishScientificRelease = new BooleanModelField("antfishScientificRelease", "海洋摸鱼 | 科学放生", false).setDependsOn("antfishEnable").setDescription("按服务端项目规则兑换科学放生证书，仅处理服务端标记可兑换的阶段"));
        modelFields.addField(AutoAntOceanFishBlackList = new BooleanModelField("AutoAntOceanFishBlackList", "海洋摸鱼 | 自动黑名单", true).setDependsOn("antfishAutoTask"));
        modelFields.addField(AntOceanFishBlackList = new SelectModelField("AntOceanFishBlackList", "摸鱼任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntOceanFishBlackList::getList).setDependsOn("AutoAntOceanFishBlackList"));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️神奇海洋:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            if (!queryOceanStatus()) {
                return;
            }

            //初始任务列表
            if (!Status.hasFlagToday("BlackList::initAntOceanAntiep")) {
                initAntOceanAntiepTaskListMap(AutoAntOceanAntiepTaskList.getValue(), queryTaskList.getValue(),AutoAntOceanFishBlackList.getValue(),antfishAutoTask.getValue());
                Status.flagToday("BlackList::initAntOceanAntiep");
            }

            queryHomePage();

            if (queryTaskList.getValue()) {
                queryTaskList();
            }
            if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                queryUserRanking();
            }
            if (exchangeUniversalPiece.getValue()) {
                exchangeUniversalPiece();
            }
            if (useUniversalPiece.getValue()) {
                useUniversalPiece();
            }

            //开启新海域修复
            openWAIT_FOR_UNLOCK();

            if (replica.getValue()) {
                queryReplicaHome();
            }

            //添加蹲点清理自己海洋
            autocleanOcean(UserIdMap.getCurrentUid());

            // 神秘海洋（摸鱼）功能
            if (antfishEnable.getValue()) {
                antfishRun();
            }

        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "AntOcean.start.run err:", t);
        }
    }

    private Boolean queryOceanStatus() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryOceanStatus());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                if (!jo.optBoolean("opened")) {
                    getEnableField().setValue(false);
                    Log.record("请先开启神奇海洋，并完成引导教程");
                    return false;
                }
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryOceanStatus err:", t);
        }
        return false;
    }

    public static void initAntOceanAntiepTaskListMap(boolean AutoAntOceanAntiepTaskList, boolean queryTaskList,boolean AutoAntOceanFishBlackList,boolean antfishAutoTask) {
        try {
            //初始化AntOceanAntiepTaskListMap
            AntOceanAntiepTaskListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 注：battleTile 类实验任务（如"随机任务：玩一玩得拼图"）不再预置拉黑，
            // 交由自动拉黑机制判定（释放清单见 MessageUtil.sweepReleasedDefaults）
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntOcean", "AntOceanAntiepTaskList");
            // 可继续添加更多黑名单任务

            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntOceanAntiepTaskListMap.add(task, task);
            }

            if (queryTaskList) {
                JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryTaskList());
                if (MessageUtil.checkResultCode(TAG, jo)) {

                    JSONArray ja = jo.optJSONArray("antOceanTaskVOList");
                    for (int i = 0; ja != null && i < ja.length(); i++) {
                        jo = ja.optJSONObject(i);
                        if (jo == null) {
                            continue;
                        }
                        JSONObject bizInfo = MyUtils.newJSONObject(jo.optString("bizInfo"));
                        String taskTitle = bizInfo.optString("taskTitle");
                        if (!taskTitle.isEmpty()) AntOceanAntiepTaskListMap.add(taskTitle, taskTitle);
                    }
                }
                //保存任务到配置文件
                AntOceanAntiepTaskListMap.save();
                Log.record("同步任务🉑海洋普通任务列表");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntOceanAntiepTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntOcean = config.getModelFieldsMap().get("AntOcean");
                    SelectModelField AntOceanAntiepTaskList = (SelectModelField) AntOcean.get("AntOceanAntiepTaskList");
                    if (AntOceanAntiepTaskList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("海洋普通任务", "AntOceanAntiepTaskList", blackList, whiteList, AntOceanAntiepTaskList);
                }
            }

            //初始化AntOceanFishBlackListMap
            AntOceanFishBlackListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 注：小游戏类任务（如"玩一玩向僵尸开炮"）不再预置拉黑，交由自动拉黑机制判定
            blackList = MessageUtil.presetBlackList("AntOcean", "AntOceanFishBlackList");
            // 可继续添加更多黑名单任务
            whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntOceanFishBlackListMap.add(task, task);
            }

            //初始化AntOceanFishBlackListMap
            if (antfishAutoTask) {
                JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.antfishListTask());
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        return;
                    }
                    JSONArray taskInfoList = jo.optJSONArray("taskInfoList");
                    if (taskInfoList == null || taskInfoList.length() == 0) {
                        return;
                    }
                    for (int i = 0; i < taskInfoList.length(); i++) {
                        JSONObject taskInfo = taskInfoList.optJSONObject(i);
                        if (taskInfo == null) continue;
                        JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                        if (taskBaseInfo == null) continue;
                        JSONObject bizInfo = MyUtils.newJSONObject(taskBaseInfo.optString("bizInfo", "{}"));
                        String taskTitle = bizInfo.optString("taskTitle");
                        AntOceanFishBlackListMap.add(taskTitle, taskTitle);
                    }

                AntOceanFishBlackListMap.save();
                Log.record("同步任务🉑海洋去摸鱼任务列表");
                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntOceanFishBlackList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntForestV2 = config.getModelFieldsMap().get("AntOcean");
                    SelectModelField AntOceanFishBlackList = (SelectModelField) AntForestV2.get("AntOceanFishBlackList");
                    if (AntOceanFishBlackList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("海洋去摸鱼任务", "AntOceanFishBlackList", blackList, whiteList, AntOceanFishBlackList);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initAntOceanAntiepTaskListMap err:", t);
        }
    }

    private void queryHomePage() {
        try {
            String homePage = AntOceanRpcCall.queryHomePage();
            if (homePage == null || homePage.trim().isEmpty()) {
                Log.record("神奇海洋：首页响应为空，停止本轮清理与领奖");
                return;
            }
            JSONObject joHomePage = MyUtils.newJSONObject(homePage);
            if (!MessageUtil.checkResultCode(TAG, joHomePage)) {
                return;
            }

            JSONArray bubbleVOList = joHomePage.optJSONArray("bubbleVOList");
            if (bubbleVOList != null) {
                collectEnergy(bubbleVOList);
            }

            JSONObject userInfoVO = joHomePage.optJSONObject("userInfoVO");
            if (userInfoVO == null) {
                return;
            }
            int rubbishNumber = userInfoVO.optInt("rubbishNumber", 0);
            String userId = userInfoVO.optString("userId");
            cleanOcean(userId, rubbishNumber);

            JSONObject ipVO = userInfoVO.optJSONObject("ipVO");
            if (ipVO != null) {
                int surprisePieceNum = ipVO.optInt("surprisePieceNum", 0);
                if (surprisePieceNum > 0) {
                    ipOpenSurprise();
                }
            }

            queryMiscInfo();
        } catch (Throwable t) {
            Log.err(TAG, "queryHomePage err:", t);
        }
    }

    private static void collectEnergy(JSONArray bubbleVOList) {
        try {
            for (int i = 0; i < bubbleVOList.length(); i++) {
                JSONObject bubble = bubbleVOList.optJSONObject(i);
                if (bubble == null || !"ocean".equals(bubble.optString("channel"))) {
                    continue;
                }
                if ("AVAILABLE".equals(bubble.optString("collectStatus"))) {
                    long bubbleId = bubble.optLong("id");
                    String userId = bubble.optString("userId");
                    JSONObject jo = MyUtils.newJSONObject(AntForestRpcCall.collectEnergy(null, userId, bubbleId));
                    if (MessageUtil.checkResultCode(TAG, jo)) {
                        JSONArray retBubbles = jo.optJSONArray("bubbles");
                        if (retBubbles != null) {
                            for (int j = 0; j < retBubbles.length(); j++) {
                                JSONObject retBubble = retBubbles.optJSONObject(j);
                                if (retBubble != null) {
                                    int collectedEnergy = retBubble.optInt("collectedEnergy");
                                    Log.other("神奇海洋🐳收取[" + UserIdMap.getMaskName(userId) + "]的海洋能量#" + collectedEnergy + "g");
                                    Statistics.addData(Statistics.DataType.COLLECTED, collectedEnergy);
                                }
                            }
                            Statistics.save();
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectEnergy err:", t);
        }
    }

    private static void cleanOcean(String userId, int rubbishNumber) {
        try {
            for (int i = 0; i < rubbishNumber; i++) {
                JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.cleanOcean(userId));
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    JSONArray cleanRewardVOS = jo.optJSONArray("cleanRewardVOS");
                    if (cleanRewardVOS != null) {
                        checkReward(cleanRewardVOS);
                    }
                    Log.other("神奇海洋🐳清理[" + UserIdMap.getMaskName(userId) + "]海域");
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "cleanOcean err:", t);
        }
    }

    private void autocleanOcean(String UserId) {
        try {
            String homePage = AntOceanRpcCall.queryHomePage();
            if (homePage == null || homePage.trim().isEmpty()) {
                Log.record("神奇海洋：清理回查响应为空，未添加延迟清理任务");
                return;
            }
            JSONObject joHomePage = MyUtils.newJSONObject(homePage);
            if (!MessageUtil.checkResultCode(TAG, joHomePage)) {
                return;
            }
            JSONObject userInfoVO = joHomePage.optJSONObject("userInfoVO");
            if (userInfoVO == null) {
                return;
            }
            Long canCleanLaterTime = userInfoVO.optLong("canCleanLaterTime");
            long updateTime = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
            addChildTask(new ChildModelTask(UserId, "Ocean", this::queryHomePage, updateTime));
            String taskId = "Ocean|" + UserId;
            if (!hasChildTask(taskId)) {
                addChildTask(new ChildModelTask(taskId, "Ocean", this::queryHomePage, canCleanLaterTime));
                Log.i(TAG + "神奇海洋🐳蹲添加蹲点在[" + TimeUtil.getCommonDate(canCleanLaterTime) + "]执行清理海洋");
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryHomePage err:", t);
        }
    }

    private static void ipOpenSurprise() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.ipOpenSurprise());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONArray rewardVOS = jo.optJSONArray("surpriseRewardVOS");
                if (rewardVOS != null) {
                    checkReward(rewardVOS);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "ipOpenSurprise err:", t);
        }
    }

    private static void combineFish(String fishId) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.combineFish(fishId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject fishDetailVO = jo.optJSONObject("fishDetailVO");
                String name = fishDetailVO != null ? fishDetailVO.optString("name") : "";
                Log.other("神奇海洋🐳迎回[" + name + "]");
            }
            //检测是否能开启限时挑战
            createSeaAreaExtraCollect();
        } catch (Throwable t) {
            Log.err(TAG, "combineFish err:", t);
        }
    }

    private static void checkReward(JSONArray rewards) {
        try {
            for (int i = 0; i < rewards.length(); i++) {
                JSONObject reward = rewards.optJSONObject(i);
                if (reward == null) {
                    continue;
                }
                String name = reward.optString("name");
                JSONArray attachReward = reward.optJSONArray("attachRewardBOList");
                if (attachReward != null && attachReward.length() > 0) {
                    Log.other("神奇海洋🐳获得[" + name + "]拼图");
                    boolean canCombine = true;
                    for (int j = 0; j < attachReward.length(); j++) {
                        JSONObject detail = attachReward.optJSONObject(j);
                        if (detail == null || detail.optInt("count", 0) == 0) {
                            canCombine = false;
                            break;
                        }
                    }
                    if (canCombine && reward.optBoolean("unlock", false)) {
                        String fishId = reward.optString("id");
                        combineFish(fishId);
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "checkReward err:", t);
        }
    }

    private static void queryReplicaHome() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryReplicaHome());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }

            JSONObject userReplicaAssetVO = jo.optJSONObject("userReplicaAssetVO");
            if (userReplicaAssetVO != null) {
                int canCollectAssetNum = userReplicaAssetVO.optInt("canCollectAssetNum");
                collectReplicaAsset(canCollectAssetNum);
            }

            JSONObject userCurrentPhaseVO = jo.optJSONObject("userCurrentPhaseVO");
            JSONObject userReplicaInfoVO = jo.optJSONObject("userReplicaInfoVO");
            if (userCurrentPhaseVO != null && userReplicaInfoVO != null) {
                String phaseCode = userCurrentPhaseVO.optString("phaseCode");
                String code = userReplicaInfoVO.optString("code");
                if ("COMPLETED".equals(userCurrentPhaseVO.optString("phaseStatus"))) {
                    unLockReplicaPhase(code, phaseCode);
                }
            }

            queryReplicaTaskList();
        } catch (Throwable t) {
            Log.err(TAG, "queryReplicaHome err:", t);
        }
    }

    private static void collectReplicaAsset(int canCollectAssetNum) {
        try {
            for (int i = 0; i < canCollectAssetNum; i++) {
                JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.collectReplicaAsset());
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    Log.other("神奇海洋🐳[学习海洋科普知识]#获得[潘多拉能量*1]");
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectReplicaAsset err:", t);
        }
    }

    private static void unLockReplicaPhase(String replicaCode, String replicaPhaseCode) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.unLockReplicaPhase(replicaCode, replicaPhaseCode));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject currentPhaseInfo = jo.optJSONObject("currentPhaseInfo");
                JSONObject extInfo = currentPhaseInfo != null ? currentPhaseInfo.optJSONObject("extInfo") : null;
                String name = extInfo != null ? extInfo.optString("name") : "";
                Log.other("神奇海洋🐳迎回[" + name + "]");
            }
        } catch (Throwable t) {
            Log.err(TAG, "unLockReplicaPhase err:", t);
        }
    }

    private static void queryReplicaTaskList() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryReplicaTaskList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONArray ja = jo.optJSONArray("antOceanTaskVOList");
            for (int i = 0; ja != null && i < ja.length(); i++) {
                jo = ja.optJSONObject(i);
                if (jo == null) {
                    continue;
                }
                String taskStatus = jo.optString("taskStatus");
                if (!TaskStatus.FINISHED.name().equals(taskStatus)) {
                    continue;
                }
                String taskType = jo.optString("taskType");
                JSONObject bizInfo = MyUtils.newJSONObject(jo.optString("bizInfo"));
                String taskTitle = bizInfo.optString("taskTitle");
                receiveReplicaTaskAward(taskType, taskTitle);
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryReplicaTaskList err:", t);
        }
    }

    private static void receiveReplicaTaskAward(String taskType, String taskTitle) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.receiveReplicaTaskAward(taskType));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                int incAwardCount = jo.optInt("incAwardCount");
                Log.other("神奇海洋🐳领取[" + taskTitle + "]奖励#获得[潘多拉能量*" + incAwardCount + "]");
            }
        } catch (Throwable t) {
            Log.err(TAG, "receiveReplicaTaskAward err:", t);
        }
    }

    private static void queryMiscInfo() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryMiscInfo());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject miscHandlerVOMap = jo.optJSONObject("miscHandlerVOMap");
            JSONObject homeTipsRefresh = miscHandlerVOMap != null ? miscHandlerVOMap.optJSONObject("HOME_TIPS_REFRESH") : null;
            if (homeTipsRefresh != null && (homeTipsRefresh.optBoolean("fishCanBeCombined") || homeTipsRefresh.optBoolean("canBeRepaired"))) {
                querySeaAreaDetailList();
            }
            switchOceanChapter();
        } catch (Throwable t) {
            Log.err(TAG, "queryMiscInfo err:", t);
        }
    }

    private static void createSeaAreaExtraCollect() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.querySeaAreaDetailList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            //判断神秘海域
            boolean awardSeaAreaCanCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false);
            if (awardSeaAreaCanCreateExtraCollect) {
                JSONObject Extrajo = MyUtils.newJSONObject(AntOceanRpcCall.createSeaAreaExtraCollect());
                if (MessageUtil.checkResultCode(TAG, Extrajo)) {
                    if (Extrajo.has("seaAreaExtraCollectVO")) {
                        Log.other("神奇海洋🐳开启了神秘海域");
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "createSeaAreaExtraCollect err:", t);
        }
    }

    private static void querySeaAreaDetailList() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.querySeaAreaDetailList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            //判断神秘海域
            boolean awardSeaAreaCanCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false);
            if (awardSeaAreaCanCreateExtraCollect) {
                JSONObject Extrajo = MyUtils.newJSONObject(AntOceanRpcCall.createSeaAreaExtraCollect());
                if (MessageUtil.checkResultCode(TAG, Extrajo)) {
                    if (Extrajo.has("seaAreaExtraCollectVO")) {
                        Log.other("神奇海洋🐳开启了神秘海域");
                    }
                }
            }
            int seaAreaNum = jo.optInt("seaAreaNum");
            int fixSeaAreaNum = jo.optInt("fixSeaAreaNum");
            int currentSeaAreaIndex = jo.optInt("currentSeaAreaIndex");
            if (currentSeaAreaIndex < fixSeaAreaNum && seaAreaNum > fixSeaAreaNum) {
                queryOceanPropList();
            }
            JSONArray seaAreaVOs = jo.optJSONArray("seaAreaVOs");
            if (seaAreaVOs == null || seaAreaVOs.length() == 0) {
                return;
            }
            for (int i = 0; i < seaAreaVOs.length(); i++) {
                JSONObject seaAreaVO = seaAreaVOs.optJSONObject(i);
                if (seaAreaVO == null) {
                    continue;
                }
                JSONArray fishVOs = seaAreaVO.optJSONArray("fishVO");
                if (fishVOs != null) for (int j = 0; j < fishVOs.length(); j++) {
                    JSONObject fishVO = fishVOs.optJSONObject(j);
                    if (fishVO != null && !fishVO.optBoolean("unlock") && "COMPLETED".equals(fishVO.optString("status"))) {
                        String fishId = fishVO.optString("id");
                        combineFish(fishId);
                    }
                }
                if (seaAreaVO.has("seaAreaExtraCollectVO")) {
                    JSONObject seaAreaExtraCollectVO = seaAreaVO.optJSONObject("seaAreaExtraCollectVO");
                    String ExtraStatus = seaAreaExtraCollectVO != null ? seaAreaExtraCollectVO.optString("status") : "";
                    if (seaAreaExtraCollectVO != null && !ExtraStatus.equals("FINISHED")) {
                        JSONArray ExtrafishVOs = seaAreaExtraCollectVO.optJSONArray("fishVO");
                        if (ExtrafishVOs != null) for (int j = 0; j < ExtrafishVOs.length(); j++) {
                            JSONObject ExtrafishVO = ExtrafishVOs.optJSONObject(j);
                            if (ExtrafishVO != null && !ExtrafishVO.optBoolean("unlock") && "COMPLETED".equals(ExtrafishVO.optString("status"))) {
                                String ExtrafishId = ExtrafishVO.optString("id");
                                combineFish(ExtrafishId);
                            }
                        }
                    }
                }
            }
            // 「最后一个海域待解锁」是整份响应级别的判断，放在循环外，避免逐海域重复触发修复
            if (seaAreaVOs.length() > 0) {
                JSONObject lastSeaAreaVO = seaAreaVOs.optJSONObject(seaAreaVOs.length() - 1);
                if (lastSeaAreaVO != null && "WAIT_FOR_UNLOCK".equals(lastSeaAreaVO.optString("status"))) {
                    AntOceanRpcCall.repairSeaArea();
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "querySeaAreaDetailList err:", t);
        }
    }

    private static void openWAIT_FOR_UNLOCK() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.querySeaAreaDetailList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            //判断神秘海域
            boolean awardSeaAreaCanCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false);
            if (awardSeaAreaCanCreateExtraCollect) {

                String args = "[{\"source\":\"chInfo_ch_appcenter__chsub_9patch\",\"uniqueId\":\"" + AntOceanRpcCall.getUniqueId() + "\"}]";
                String Extrastr = ApplicationHook.requestString("alipay.antocean.ocean.h5.createSeaAreaExtraCollect", args);
                JSONObject Extrajo = MyUtils.newJSONObject(Extrastr == null ? "{}" : Extrastr);
                if (MessageUtil.checkResultCode(TAG, Extrajo)) {
                    if (Extrajo.has("seaAreaExtraCollectVO")) {
                        Log.other("神奇海洋🐳开启了神秘海域");
                    }
                }
            }
            JSONArray seaAreaVOs = jo.optJSONArray("seaAreaVOs");
            JSONObject seaAreaVO = seaAreaVOs != null && seaAreaVOs.length() > 0 ? seaAreaVOs.optJSONObject(seaAreaVOs.length() - 1) : null;
            String LastseaAreaStatus = seaAreaVO != null ? seaAreaVO.optString("status") : "";
            if (LastseaAreaStatus.equals("WAIT_FOR_UNLOCK")) {
                AntOceanRpcCall.repairSeaArea();
            }
        } catch (Throwable t) {
            Log.err(TAG, "querySeaAreaDetailList err:", t);
        }
    }

    private static void queryOceanPropList() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryOceanPropList());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                AntOceanRpcCall.repairSeaArea();
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryOceanPropList err:", t);
        }
    }

    private static void switchOceanChapter() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryOceanChapterList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            String currentChapterCode = jo.optString("currentChapterCode");
            JSONArray chapterVOs = jo.optJSONArray("userChapterDetailVOList");
            boolean isFinish = false;
            String dstChapterCode = "";
            String dstChapterName = "";
            for (int i = 0; chapterVOs != null && i < chapterVOs.length(); i++) {
                JSONObject chapterVO = chapterVOs.optJSONObject(i);
                if (chapterVO == null) {
                    continue;
                }
                int repairedSeaAreaNum = chapterVO.optInt("repairedSeaAreaNum");
                int seaAreaNum = chapterVO.optInt("seaAreaNum");
                if (chapterVO.optString("chapterCode").equals(currentChapterCode)) {
                    isFinish = repairedSeaAreaNum >= seaAreaNum;
                } else {
                    if (repairedSeaAreaNum >= seaAreaNum || !chapterVO.optBoolean("chapterOpen")) {
                        continue;
                    }
                    dstChapterName = chapterVO.optString("chapterName");
                    dstChapterCode = chapterVO.optString("chapterCode");
                }
            }
            if (isFinish && !StringUtil.isEmpty(dstChapterCode)) {
                jo = MyUtils.newJSONObject(AntOceanRpcCall.switchOceanChapter(dstChapterCode));
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    Log.i("神奇海洋🐳切换到[" + dstChapterName + "]系列");
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "switchOceanChapter err:", t);
        }
    }

    private void queryUserRanking() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryUserRanking());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            if (Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                return;
            }
            JSONArray fillFlagVOList = jo.optJSONArray("fillFlagVOList");
            for (int i = 0; fillFlagVOList != null && i < fillFlagVOList.length(); i++) {
                JSONObject fillFlag = fillFlagVOList.optJSONObject(i);
                if (fillFlag == null) {
                    continue;
                }
                if (cleanOceanType.getValue() != CleanOceanType.NONE) {
                    cleanFriendOcean(fillFlag);
                }
            }
            int pos = 20;
            List<String> idList = new ArrayList<>();
            JSONArray allRankingList = jo.optJSONArray("allRankingList");
            while (allRankingList != null && pos < allRankingList.length()) {
                JSONObject friend = allRankingList.optJSONObject(pos);
                String userId = friend != null ? friend.optString("userId", "") : "";
                if (userId.equals(UserIdMap.getCurrentUid()) || userId.isEmpty()) {
                    pos++;
                    continue;
                }
                idList.add(userId);
                pos++;
                if (pos % 20 == 0) {
                    jo = MyUtils.newJSONObject(AntOceanRpcCall.fillUserFlag(new JSONArray(idList).toString()));
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        return;
                    }
                    fillFlagVOList = jo.optJSONArray("fillFlagVOList");
                    for (int i = 0; fillFlagVOList != null && i < fillFlagVOList.length(); i++) {
                        JSONObject fillFlag = fillFlagVOList.optJSONObject(i);
                        if (fillFlag != null && cleanOceanType.getValue() != CleanOceanType.NONE) {
                            cleanFriendOcean(fillFlag);
                            if (Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                                return;
                            }
                        }
                    }
                    idList.clear();
                }
            }
            if (!idList.isEmpty()) {
                jo = MyUtils.newJSONObject(AntOceanRpcCall.fillUserFlag(new JSONArray(idList).toString()));
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    return;
                }
                fillFlagVOList = jo.optJSONArray("fillFlagVOList");
                for (int i = 0; fillFlagVOList != null && i < fillFlagVOList.length(); i++) {
                    JSONObject fillFlag = fillFlagVOList.optJSONObject(i);
                    if (fillFlag != null && cleanOceanType.getValue() != CleanOceanType.NONE) {
                        cleanFriendOcean(fillFlag);
                        if (Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                            return;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "queryUserRanking err:", t);
        }
    }

    private void cleanFriendOcean(JSONObject fillFlag) {
        if (!fillFlag.optBoolean("canClean")) {
            return;
        }
        try {
            String userId = fillFlag.optString("userId");
            boolean isCleanOcean = cleanOceanList.getValue().contains(userId);
            if (cleanOceanType.getValue() != CleanOceanType.CLEAN) {
                isCleanOcean = !isCleanOcean;
            }
            if (!isCleanOcean) {
                return;
            }
            if (cleanFriendOcean(userId)) {
                TimeUtil.sleep(1000);
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "cleanFriendOcean err:", t);
        }
    }

    private Boolean cleanFriendOcean(String userId) {
        return cleanFriendOcean(userId, false);
    }

    private Boolean cleanFriendOcean(String userId, boolean recommended) {
        try {
            TimeUtil.sleep(0);
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryFriendPage(userId, recommended));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            if (Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                return false;
            }
            jo = MyUtils.newJSONObject(AntOceanRpcCall.cleanFriendOcean(userId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                String resultDesc = jo.optString("resultDesc");
                if (resultDesc.contains("上限")) {
                    Log.other("神奇海洋🐳" + resultDesc);
                    Status.flagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT");
                }
                return false;
            }
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.other("神奇海洋🐳帮助[" + UserIdMap.getMaskName(userId) + "]清理海域");
                JSONArray cleanRewardVOS = jo.optJSONArray("cleanRewardVOS");
                if (cleanRewardVOS != null) {
                    checkReward(cleanRewardVOS);
                }
                if (giveFriendPiece.getValue()) giveOceanFriendPiece(userId);
                return true;
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "cleanFriendOcean err:", t);
        }
        return false;
    }

    /**
     * 帮**一位**好友清理海洋，用于完成「每日任务：帮好友清理垃圾」。
     * <p>与 {@link #queryUserRanking()} 的批量清理不同：不受「清理海域|动作」「清理海域|好友列表」开关约束，
     * 只为完成该日常任务清理一个 canClean=true 的好友即止（官方动作实测 = queryFriendPage + cleanFriendOcean）。
     *
     * @return 是否真的清理成功
     */
    private boolean helpCleanOneFriend() {
        try {
            if (recommendedSailing.getValue()) return helpCleanRecommendedFriend();
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryUserRanking());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            if (cleanOneFromFillFlagList(jo.optJSONArray("fillFlagVOList"))) {
                return true;
            }
            // 排行榜中较后位置的好友可能没带 canClean 标记，向服务端补问一批（最多 20 个）
            JSONArray allRankingList = jo.optJSONArray("allRankingList");
            if (allRankingList == null) {
                return false;
            }
            List<String> idList = new ArrayList<>();
            for (int i = 20; i < allRankingList.length() && idList.size() < 20; i++) {
                JSONObject rankItem = allRankingList.optJSONObject(i);
                String userId = rankItem == null ? "" : rankItem.optString("userId", "");
                if (userId.isEmpty() || userId.equals(UserIdMap.getCurrentUid())) {
                    continue;
                }
                idList.add(userId);
            }
            if (idList.isEmpty()) {
                return false;
            }
            jo = MyUtils.newJSONObject(AntOceanRpcCall.fillUserFlag(new JSONArray(idList).toString()));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            return cleanOneFromFillFlagList(jo.optJSONArray("fillFlagVOList"));
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "helpCleanOneFriend err:", t);
        }
        return false;
    }

    private boolean helpCleanRecommendedFriend() {
        if (!recommendedSailing.getValue() || cleanOceanType.getValue() == CleanOceanType.NONE) return false;
        try {
            JSONObject skipped = MyUtils.newJSONObject();
            String budget = "Ocean::recommendedSailingCount";
            while (Status.getIntFlagToday(budget) < 20 && !Status.hasFlagToday("Ocean::HELP_CLEAN_ALL_FRIEND_LIMIT")) {
                TimeUtil.sleep(0);
                Status.setIntFlagToday(budget, Status.getIntFlagToday(budget) + 1);
                JSONObject root = MyUtils.newJSONObject(AntOceanRpcCall.sailingAway(skipped));
                if (!MessageUtil.checkResultCode(TAG, root) || RpcRequestGuard.isFailure(root)) return false;
                JSONObject data = root.optJSONObject("resData");
                if (data == null) data = root;
                Object raw = data.opt("friendId");
                if (!(raw instanceof String) || ((String) raw).isEmpty()) return false;
                String id = (String) raw;
                if (skipped.has(id)) return false;
                skipped.put(id, "clean");
                if (id.equals(UserIdMap.getCurrentUid())) continue;
                boolean selected = cleanOceanList.getValue().contains(id);
                if (cleanOceanType.getValue() == CleanOceanType.NOT_CLEAN) selected = !selected;
                if (!selected) continue;
                String flag = "Ocean::recommendedCleanAttempt::" + id;
                if (Status.hasFlagToday(flag)) continue;
                Status.flagToday(flag);
                if (cleanFriendOcean(id, true)) return true;
            }
        } catch (TaskCancelledException e) { throw e;
        } catch (Throwable t) { Log.err(TAG, "helpCleanRecommendedFriend", t); }
        return false;
    }

    private void giveOceanFriendPiece(String userId) {
        String flag = "Ocean::giveFriendPiece::" + userId, budget = "Ocean::giveFriendPieceCount";
        if (!giveFriendPiece.getValue() || userId == null || userId.isEmpty() || userId.equals(UserIdMap.getCurrentUid())
                || Status.hasFlagToday(flag) || Status.getIntFlagToday(budget) >= 20) return;
        try {
            TimeUtil.sleep(0);
            Status.flagToday(flag);
            Status.setIntFlagToday(budget, Status.getIntFlagToday(budget) + 1);
            JSONObject root = MyUtils.newJSONObject(AntOceanRpcCall.giveFriendPiece(userId));
            if (!MessageUtil.checkResultCode(TAG, root) || RpcRequestGuard.isFailure(root)) {
                Log.record("海洋赠送碎片：未确认或已赠/好友达上限，当天不重复[" + UserIdMap.getMaskName(userId) + "]"); return;
            }
            JSONObject data = root.optJSONObject("resData");
            if (data == null) data = root;
            JSONArray rewards = data.optJSONArray("normalRewardVOS");
            if (rewards != null && rewards.length() > 0) checkReward(rewards);
            else Log.record("海洋赠送碎片：接口已接受，未返回可确认的奖励");
        } catch (TaskCancelledException e) { throw e;
        } catch (Throwable t) { Log.err(TAG, "giveOceanFriendPiece", t); }
    }

    /**
     * 从 fillFlagVOList 里挑一个好友清理，最多试 3 个，成功即止。
     * <p>只做"能不能清"的筛选，不看「好友列表」配置——配置为空时也要能完成日常任务。
     */
    private boolean cleanOneFromFillFlagList(JSONArray fillFlagVOList) {
        if (fillFlagVOList == null) {
            return false;
        }
        try {
            int tried = 0;
            for (int i = 0; i < fillFlagVOList.length() && tried < 3; i++) {
                JSONObject fillFlag = fillFlagVOList.optJSONObject(i);
                if (fillFlag == null || !fillFlag.optBoolean("canClean")) {
                    continue;
                }
                String userId = fillFlag.optString("userId", "");
                if (userId.isEmpty() || userId.equals(UserIdMap.getCurrentUid())) {
                    continue;
                }
                tried++;
                if (cleanFriendOcean(userId)) {
                    return true;
                }
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "cleanOneFromFillFlagList err:", t);
        }
        return false;
    }

    private void queryTaskList() {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryTaskList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONArray ja = jo.optJSONArray("antOceanTaskVOList");
            for (int i = 0; ja != null && i < ja.length(); i++) {
                jo = ja.optJSONObject(i);
                if (jo == null) {
                    continue;
                }
                String taskStatus = jo.optString("taskStatus");
                String sceneCode = jo.optString("sceneCode");
                String taskType = jo.optString("taskType");
                JSONObject bizInfo = MyUtils.newJSONObject(jo.optString("bizInfo"));
                String taskTitle = bizInfo.optString("taskTitle");
                if (TaskStatus.RECEIVED.name().equals(taskStatus)) {
                    continue;
                }
                if (TaskStatus.TODO.name().equals(taskStatus) && !finishOceanTask(jo)) {
                    continue;
                }
                TimeUtil.sleep(500);

                receiveTaskAward(sceneCode, taskType, taskTitle);
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "queryTaskList err:", t);
        }
    }

    //日常任务
    private static void receiveTaskAward(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.receiveTaskAward(sceneCode, taskType));
            TimeUtil.sleep(500);
            if (MessageUtil.checkSuccess(TAG, jo)) {
                String awardCount = jo.optString("incAwardCount");
                Log.other("海洋任务🎖️领取[" + taskTitle + "]奖励#获得[" + awardCount + "块拼图]");
                return;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
            TimeUtil.sleep(800);
            TaskAward.confirmReceivedOrBlackList("海洋任务🎖️领取",
                    k -> probeOceanStatus(sceneCode, taskType, -1), taskTitle, taskTitle,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOceanAntiepTaskList", taskTitle, jo),
                    msg -> Log.other(msg));
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "receiveTaskAward err:", t);
        }
    }

    private Boolean finishOceanTask(JSONObject task) {
        try {
            if (task.has("taskProgress")) {
                // 进度类任务（如"连续N天来海洋"）无法用 RPC 直接完成，也不能拉黑（否则会永久跳过真任务）。
                // 常驻列表、每轮结果相同；静默（与周期任务跳过同类）
                return false;
            }
            // 周期/持续型任务：跳过，不尝试也不拉黑（常驻列表、每轮结果相同；静默）
            if (TaskAttemptPolicy.isCyclicTask(task)) {
                return false;
            }
            JSONObject bizInfo = MyUtils.newJSONObject(task.optString("bizInfo"));
            String taskTitle = bizInfo.optString("taskTitle");
            //黑名单任务跳过
            if (AntOceanAntiepTaskList.getValue().contains(taskTitle)) {
                return false;
            }
            String sceneCode = task.optString("sceneCode");
            String taskType = task.optString("taskType");
            // 答题任务走独立流程
            if (isOceanAnswerTask(taskType, taskTitle, bizInfo.optString("taskJumpUrl"))) {
                if (answerQuestion()) {
                    Log.other("海洋任务🧾完成[" + taskTitle + "]");
                    return true;
                }
                return false;
            }
            // 帮好友清理垃圾：服务端 bizInfo.autoCompleteTask=false ⇒ finishTask 必被拒（400000040 不支持rpc调用）。
            // 实测（2026-09-22 抓包 logs/chk_ocean）官方动作 = queryFriendPage + cleanFriendOcean(cleanedUserId)，
            // 清理成功后服务端**自行**把该任务翻成 FINISHED，随后由调用点的 receiveTaskAward 领奖，
            // 全程没有 finishTask，也不需要客户端申报
            if ("FRIENDRUBBISCLEAN_EVERYDAY_NEW".equals(taskType) || taskTitle.contains("帮好友清理垃圾")) {
                if (helpCleanOneFriend()) {
                    Log.other("海洋任务🧾完成[" + taskTitle + "]#帮好友清理垃圾");
                    return true;
                }
                Log.other("海洋任务⚠️未完成[" + taskTitle + "]，本次没找到可清理的好友");
                return false;
            }
            // 限时任务不自动完成（自动完成易触发风控），显式记录而不是静默跳过
            if (taskTitle.startsWith("限时任务：")) {
                Log.other("海洋任务⏭️跳过[" + taskTitle + "]，限时任务不自动完成");
                return false;
            }
            // 其余 TODO 一律尝试完成：原先按中文文案 + taskType 白名单精确分派，服务端一改文案
            // 或换个 taskType 变体就会整类任务一个请求都不发（列表拿到了却没动作、日志也没有）。
            // 做不了的由自动拉黑机制接管，避免用"服务端字符串精确相等"这种不稳定假设当开关
            // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
            // 多次任务（rightsTimesLimit>1）一次补齐：逐档取不同的策略键，否则第一档落下当日标记后
            // 后续档位全被挡下、任务停在第一档
            int rightsTimes = task.optInt("rightsTimes", 0);
            int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);
            int remain = rightsTimesLimit > 0 ? Math.min(60, Math.max(0, rightsTimesLimit - rightsTimes)) : 1;
            boolean progressed = false;
            for (int cnt = 0; cnt < remain; cnt++) {
                // 待领奖、已领取或状态不明时交回外层处理，不继续上报。
                if (cnt > 0 && probeOceanStatus(sceneCode, taskType, -1) != TaskAttemptPolicy.ProbeResult.TODO) break;
                int stage = rightsTimes + cnt;
                Outcome outcome = TaskAttemptPolicy.handle(
                        "ocean::" + sceneCode + "/" + taskType + "#" + (rightsTimes + cnt), taskTitle, null,
                        () -> attemptFinishOceanTask(sceneCode, taskType, taskTitle), Log::other,
                        new TaskAttemptPolicy.Site("AntOceanAntiepTaskList", "海洋任务", taskType, sceneCode,
                                (k) -> probeOceanStatus(sceneCode, taskType, stage)).withScene(sceneCode).withSource("ANTFOCEAN"));
                if (outcome == Outcome.TRIED_TODAY || outcome == Outcome.SKIPPED) {
                    break;
                }
                progressed = progressed || outcome == Outcome.DONE || outcome == Outcome.TRIGGERED;
                if (outcome != Outcome.DONE && outcome != Outcome.TRIGGERED) {
                    break; // 做不了就收手，不再空转剩余次数
                }
                TimeUtil.sleep(1000);
            }
            return progressed;
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "finishOceanTask err:", t);
        }
        return false;
    }

    /** 海洋任务完成上报：做不了的只记一行、不拉黑；"不支持rpc"交给通用类伪申报 */
    private static Outcome attemptFinishOceanTask(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.finishTask(sceneCode, taskType));
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOceanAntiepTaskList", taskTitle, jo);
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.other("海洋任务🧾上报已受理[" + taskTitle + "]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            Log.other("海洋任务⚠️未上报已受理[" + taskTitle + "]#taskType=" + taskType + "，需在支付宝内手动完成");
            return Outcome.UNABLE;
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "finishOceanTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 列表状态探针：重拉海洋任务列表，按 sceneCode+taskType 匹配该任务当前状态。 */
    private static TaskAttemptPolicy.ProbeResult probeOceanStatus(String sceneCode, String taskType, int previousRights) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryTaskList());
            if (!MessageUtil.checkResultCode(TAG, jo) || !jo.has("antOceanTaskVOList")) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONArray ja = jo.optJSONArray("antOceanTaskVOList");
            if (ja == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            for (int i = 0; i < ja.length(); i++) {
                JSONObject t = ja.optJSONObject(i);
                if (t == null) return TaskAttemptPolicy.ProbeResult.UNKNOWN;
                if (!sceneCode.equals(t.optString("sceneCode")) || !taskType.equals(t.optString("taskType"))) {
                    continue;
                }
                String status = t.optString("taskStatus");
                if ("TODO".equals(status) && previousRights >= 0 && t != null && t.optInt("rightsTimes", -1) > previousRights)
                    return TaskAttemptPolicy.ProbeResult.FINISHED;
                if ("FINISHED".equals(status)) {
                    return TaskAttemptPolicy.ProbeResult.FINISHED;
                }
                if ("RECEIVED".equals(status)) {
                    return TaskAttemptPolicy.ProbeResult.RECEIVED;
                }
                return "TODO".equals(status) ? TaskAttemptPolicy.ProbeResult.TODO : TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            // 任务已从列表消失：视为已完成且已领
            return TaskAttemptPolicy.ProbeResult.GONE;
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "probeOceanStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /** 标题文案会变，任务类型和跳转链接里的活动标识更稳定 */
    private static boolean isOceanAnswerTask(String taskType, String taskTitle, String jumpUrl) {
        return taskTitle.contains("答题学海洋") || taskType.contains("ANTOCEAN_DATI_PINTU")
                || jumpUrl.contains("ANTOCEAN_DATI_PINTU");
    }

    // 海洋答题任务
    private static Boolean answerQuestion() {
        // 与海洋其它任务一致：当天成功过就不再重复请求（服务端的 answered 只作兜底）
        if (DailyTask.skipFlag("Ocean::ANSWER_QUESTION", "海洋答题")) {
            return false;
        }
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.getQuestion());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            if (jo.optBoolean("answered")) {
                Status.flagToday("Ocean::ANSWER_QUESTION");
                Log.record("问题已经被回答过，跳过答题流程");
                return false;
            }
            String questionId = jo.optString("questionId");
            JSONArray options = jo.optJSONArray("options");
            if (options == null || options.length() == 0) {
                Log.record("海洋答题：选项为空，跳过");
                return false;
            }
            // 与蚂蚁新村每日答题用的是同一个 dada 接口，这里同样交给 AI 作答（AnswerAI 内部已兜底取第一项）
            String answer = AnswerAI.getAnswer(jo.optString("title"), JsonUtil.jsonArrayToList(options));
            TimeUtil.sleep(500);
            jo = MyUtils.newJSONObject(AntOceanRpcCall.submitAnswer(answer, questionId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.other("海洋答题📝成功");
                Status.flagToday("Ocean::ANSWER_QUESTION");
                return true;
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "answerQuestion err:", t);
        }
        return false;
    }

    // 制作万能拼图
    private static void exchangeUniversalPiece() {
        try {
            // 获取道具兑换列表的JSON数据
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryOceanPropList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            // 获取重复拼图数量
            int duplicatePieceNum = jo.optInt("duplicatePieceNum");
            while (duplicatePieceNum >= 10) {
                // 如果重复拼图数量大于等于10，则执行道具兑换操作
                int exchangeNum = Math.min(duplicatePieceNum / 10, 50);
                if (!exchangeUniversalPiece(exchangeNum)) {
                    break;
                }
                TimeUtil.sleep(1000);
                duplicatePieceNum -= exchangeNum * 10;
            }
        } catch (Throwable t) {
            Log.err(TAG, "exchangeUniversalPiece error:", t);
        }
    }

    private static Boolean exchangeUniversalPiece(int number) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.exchangeUniversalPiece(number));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                String duplicatePieceNum = jo.optString("duplicatePieceNum");
                String exchangeNum = jo.optString("exchangeNum");
                Log.other("神奇海洋🐳制作[万能拼图*" + exchangeNum + "]#剩余[重复拼图*" + duplicatePieceNum + "]");
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "exchangeUniversalPiece error:", t);
        }
        return false;
    }

    // 使用万能拼图
    private static void useUniversalPiece() {
        try {
            TimeUtil.sleep(0);
            // 获取道具使用类型列表的JSON数据
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.queryOceanPropList("UNIVERSAL_PIECE"));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            // 获取道具类型列表中的holdsNum值
            JSONArray oceanPropVOByTypeList = jo.optJSONArray("oceanPropVOByTypeList");
            // 遍历每个道具类型信息
            for (int i = 0; oceanPropVOByTypeList != null && i < oceanPropVOByTypeList.length(); i++) {
                JSONObject oceanPropVO = oceanPropVOByTypeList.optJSONObject(i);
                if (oceanPropVO == null) {
                    continue;
                }
                int holdsNum = oceanPropVO.optInt("holdsNum");
                int pageNum = 0;
                boolean hasMore = true;
                // 兜底：最多翻 50 页。原先只看 hasMore，服务端若恒返回 true 且每页都没消耗，会无限翻页发 RPC
                while (holdsNum > 0 && hasMore && pageNum < 50) {
                    // 查询鱼列表的JSON数据
                    pageNum++;
                    jo = MyUtils.newJSONObject(AntOceanRpcCall.queryFishList(pageNum));
                    // 检查是否成功获取到鱼列表并且 hasMore 为 true
                    if (!MessageUtil.checkResultCode(TAG, jo)) {
                        // 如果没有成功获取到鱼列表或者 hasMore 为 false，则停止后续操作
                        return;
                    }
                    hasMore = jo.optBoolean("hasMore");
                    // 获取鱼列表中的fishVOS数组
                    if (!jo.has("fishVOS")) {
                        return;
                    }
                    JSONArray fishVOS = jo.optJSONArray("fishVOS");
                    if (fishVOS == null) {
                        return;
                    }
                    int used = useUniversalPiece(fishVOS, holdsNum);
                    if (used < 0) {
                        // 写入失败时停止；本页没有缺片不代表后续页也没有。
                        break;
                    }
                    holdsNum -= used;
                }
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "useUniversalPiece error:", t);
        }
    }

    private static int useUniversalPiece(JSONArray fishVOS, int holdsNum) {
        int count = 0;
        try {
            for (int i = 0; i < fishVOS.length() && count < holdsNum; i++) {
                JSONObject fishVO = fishVOS.optJSONObject(i);
                if (fishVO == null || !fishVO.has("pieces")) {
                    continue;
                }
                int used = useUniversalPiece(fishVO, holdsNum - count);
                if (used < 0) return -1;
                count += used;
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "useUniversalPiece error:", t);
            return -1;
        }
        return count;
    }

    private static int useUniversalPiece(JSONObject fishVO, int holdsNum) {
        JSONArray assetsDetails = new JSONArray();
        try {
            int order = fishVO.optInt("order");
            String name = fishVO.optString("name");
            JSONArray pieces = fishVO.optJSONArray("pieces");
            for (int i = 0; pieces != null && i < pieces.length(); i++) {
                JSONObject piece = pieces.optJSONObject(i);
                if (piece == null || piece.optInt("num", -1) != 0) {
                    continue;
                }
                JSONObject assetsDetail = MyUtils.newJSONObject();
                assetsDetail.put("assets", order);
                assetsDetail.put("assetsNum", 1);
                assetsDetail.put("attachAssets", Integer.parseInt(piece.optString("id")));
                assetsDetail.put("propCode", "UNIVERSAL_PIECE");
                assetsDetails.put(assetsDetail);
                if (assetsDetails.length() == holdsNum) {
                    break;
                }
            }
            if (assetsDetails.length() == 0) return 0;
            if (useUniversalPiece(assetsDetails, name, holdsNum - assetsDetails.length())) {
                TimeUtil.sleep(1000);
                return assetsDetails.length();
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "useUniversalPiece error:", t);
        }
        return -1;
    }

    private static Boolean useUniversalPiece(JSONArray assetsDetails, String name, int holdsNum) {
        try {
            TimeUtil.sleep(0);
            if (assetsDetails.length() == 0) {
                return false;
            }
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.useUniversalPiece(assetsDetails));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                int userCount = assetsDetails.length();
                Log.other("神奇海洋🐳使用[万能拼图*" + userCount + "]迎回[" + name + "]#剩余[万能拼图*" + holdsNum + "]");
                return true;
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "useUniversalPiece error:", t);
        }
        return false;
    }

    public interface CleanOceanType {

        int NONE = 0;
        int CLEAN = 1;
        int NOT_CLEAN = 2;

        String[] nickNames = {"不清理海域", "清理已选好友", "清理未选好友"};

    }

    // ========== 神秘海洋（摸鱼）相关方法 ==========

    /**
     * 神秘海洋主方法
     */
    private void antfishRun() {
        try {
            // 1. 查询海洋状态
            if (!antfishQueryStatus()) {
                return;
            }

            // 2. 查询主页信息
            antfishQueryHomePage();

            // 3. 点赞得能量
            if (antfishAppraise.getValue()) {
                antfishAppraiseFish();
            }

            // 4. 查询并处理任务
            if (antfishAutoTask.getValue()) {
                antfishHandleTasks();
            }

            // 5. 执行摸鱼
            touchfish();
            if (antfishScientificRelease.getValue()) {
                antfishScientificRelease();
            }

        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "antfishRun err:", t);
        }
    }

    private static List<String> antfishProjectPhases(JSONObject root) {
        if (RpcRequestGuard.isFailure(root)) return null;
        String code = root.optString("resultCode");
        if (!"SUCCESS".equals(code) && !"100".equals(code)) return null;
        JSONObject project = root.optJSONObject("project");
        JSONArray phases = project == null ? null : project.optJSONArray("phaseList");
        if (phases == null) return null;
        List<String> states = new ArrayList<>();
        for (int i = 0; i < phases.length(); i++) {
            JSONObject phase = phases.optJSONObject(i);
            if (phase == null || !(phase.opt("exchangeStatus") instanceof String)
                    || phase.optString("exchangeStatus").isEmpty()) return null;
            states.add(phase.optString("exchangeStatus"));
        }
        return states;
    }

    /** Seedum 5406 / Semper 20261012：exchangeProject 无阶段参数，靠项目回查确认推进。 */
    private void antfishScientificRelease() {
        String stage = "查询";
        try {
            TimeUtil.sleep(0);
            JSONObject detail = MyUtils.newJSONObject(AntOceanRpcCall.antfishQueryProjectDetail());
            TimeUtil.sleep(0);
            if (detail.optBoolean("localRuleSkip") && "RPC_SKIPPED".equals(detail.optString("error"))) return;
            List<String> phases = antfishProjectPhases(detail);
            if (phases == null) {
                Log.markUnresolved();
                Log.record("科学放生[查询/queryProjectDetail]：接口失败或项目阶段无效，resultCode="
                        + detail.optString("resultCode", "未提供") + "，本轮未兑换");
                return;
            }
            if (!phases.contains("canExchange")) {
                Log.record("科学放生[查询]：暂无可兑换阶段");
                return;
            }
            // shortcut: 每轮最多处理10个已就绪阶段，更多阶段留待下一轮。
            for (int i = 0; i < 10 && phases.contains("canExchange"); i++) {
                stage = "兑换";
                TimeUtil.sleep(0);
                JSONObject exchanged = MyUtils.newJSONObject(AntOceanRpcCall.antfishExchangeProject());
                stage = "回查";
                TimeUtil.sleep(0);
                detail = MyUtils.newJSONObject(AntOceanRpcCall.antfishQueryProjectDetail());
                TimeUtil.sleep(0);
                List<String> after = antfishProjectPhases(detail);
                boolean progressed = false;
                // shortcut: 按phaseList阶段顺序回查；若服务端重排，改用经抓包确认的阶段ID。
                if (after != null && after.size() == phases.size()) {
                    for (int j = 0; j < phases.size(); j++) {
                        if ("canExchange".equals(phases.get(j)) && !"canExchange".equals(after.get(j))) {
                            progressed = true;
                            break;
                        }
                    }
                }
                boolean accepted = !RpcRequestGuard.isFailure(exchanged)
                        && ("SUCCESS".equals(exchanged.optString("resultCode")) || "100".equals(exchanged.optString("resultCode")));
                if (!progressed || !accepted) {
                    Log.markUnresolved();
                    Log.record("科学放生[回查]：exchangeProject"
                            + (accepted ? "已受理" : "未确认成功")
                            + "（resultCode=" + exchanged.optString("resultCode", "未提供") + "）"
                            + (after == null || after.size() != phases.size() ? "，项目回查失败或结构无效"
                            : progressed ? "，阶段已变化，领取结果仍未确认" : "，可兑换阶段未推进") + "，本轮停止");
                    return;
                }
                String summary = "海洋摸鱼🐟科学放生成功，回查剩余可兑换阶段" + Collections.frequency(after, "canExchange");
                Log.record(summary);
                Log.other(summary);
                phases = after;
            }
            if (phases.contains("canExchange")) Log.markUnresolved();
        } catch (TaskCancelledException e) { throw e; }
        catch (Throwable t) {
            Log.markUnresolved();
            Log.record("科学放生[" + stage + "]：异常中止，结果未确认");
            Log.err(TAG, "antfishScientificRelease " + stage + " err:", t);
        }
    }

    /**
     * 查询海洋状态
     */
    private boolean antfishQueryStatus() {
        try {
            String result = AntOceanRpcCall.antfishStatus();
            JSONObject jo = MyUtils.newJSONObject(result);

            if (MessageUtil.checkResultCode(TAG, jo)) {
                String fishStatus = jo.optString("fishStatus", "DEFAULT_AI_FISH");
                int level = jo.optInt("level", 0);
                if("DEFAULT_AI_FISH".equals(fishStatus)){
                    drawFish();
                }
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishQueryStatus err:", t);
        }
        return false;
    }

    /**
     * 查询主页信息
     */
    private void antfishQueryHomePage() {
        try {
            String result = AntOceanRpcCall.antfishHomepage();
            JSONObject jo = MyUtils.newJSONObject(result);

            if (MessageUtil.checkResultCode(TAG, jo)) {
                // 获取当前赛季信息
                String seasonTitle = "";
                String seasonId = "";
                String projectName = "";
                String region = "";
                String fishLevelName = "";
                String fishInteractStatus= "";
                String nickName = "";
                int touchEnergy = 0;
                int touchTotal = 0;
                int remainTouchChance = 0;
                JSONObject currentSeasonInfo = jo.optJSONObject("currentSeasonInfo");
                if (currentSeasonInfo != null) {
                    seasonId = currentSeasonInfo.optString("seasonId", "");
                    seasonTitle = "";
                    JSONObject extInfo = currentSeasonInfo.optJSONObject("extInfo");
                    if (extInfo != null) {
                        seasonTitle = extInfo.optString("seasonTitle", "");
                    }
                }

                // 获取能量
                long energy = jo.optLong("energy", 0);

                // 获取项目信息
                JSONObject project = jo.optJSONObject("project");
                if (project != null) {
                    projectName = project.optString("projectName", "");
                    region = project.optString("region", "");
                }
                // 获取摸鱼信息
                JSONObject myFish = jo.optJSONObject("myFish");
                if (myFish != null) {
                    nickName = myFish.optString("nickName", "");
                    touchEnergy = myFish.optInt("touchEnergy", 0);

                    // 获取鱼等级信息
                    JSONObject currentLevel = myFish.optJSONObject("currentLevel");
                    if (currentLevel != null) {
                        fishLevelName = currentLevel.optString("name", "");
                    }
                    JSONObject interactVO = myFish.optJSONObject("interactVO");
                    if (interactVO != null) {
                        touchTotal = interactVO.optInt("touchTotal", 0);
                        fishInteractStatus = interactVO.optString("fishInteractStatus", "");
                        remainTouchChance = interactVO.optInt("remainTouchChance", 0);
                        
                        // 解析鱼主人信息
                        JSONObject owner = interactVO.optJSONObject("owner");
                        if (owner != null) {
                            String ownerNickName = owner.optString("nickName", "");
                            String ownerUserId = owner.optString("userId", "");
                            if (!ownerNickName.isEmpty()) {
                                Log.i(TAG + "海洋摸鱼🐟当前鱼状态["+ fishInteractStatus +"]主人[" + ownerNickName + "](" + ownerUserId + ")");
                            }
                        }
                    }
                }
                Log.i(TAG + "海洋摸鱼🐟当前赛季[" + seasonTitle + "](" + seasonId + ")项目[" + projectName + "](" + region + ")用户[" + nickName + "]鱼状态["+ fishInteractStatus +"]等级[" + fishLevelName + "]可摸鱼"+remainTouchChance+"累计摸" + touchTotal + "累计获得能量" + touchEnergy + "g(总"+energy+"g)");
                //鱼被困了，解救鱼
                if("CAPTURED".equals(fishInteractStatus)){
                    rescueFish();
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishQueryHomePage err:", t);
        }
    }

    private boolean drawFish() {
        try {
            // 鱼图片URL列表
            String[] fishImgUrls = {
                "https://mdn.alipayobjects.com/afts/img/JNVwTJAPzqMAAAAAQOAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/ZK3FTK8eQ-IAAAAAQIAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/Se_RQ7215tsAAAAAQQAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/n8yQSYH-lvgAAAAAQGAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/_rKKT6IJRWcAAAAAQKAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/_zy6QaSffRMAAAAAQGAAAAgA9KBtAQJr/original?bz=ai_fish",
                "https://mdn.alipayobjects.com/afts/img/3tFWT43StnAAAAAAQHAAAAgA9KBtAQJr/original?bz=ai_fish"
            };
            
            // 随机选择一张图片
            int randomIndex = (int) (Math.random() * fishImgUrls.length);
            String imgUrl = fishImgUrls[randomIndex];
            
            // 从URL中提取imgId（img/和/original之间的部分）
            String imgId = imgUrl.substring(imgUrl.indexOf("img/") + 4, imgUrl.indexOf("/original"));
            
            String result = AntOceanRpcCall.drawFish(imgId, imgUrl);
            JSONObject jo = MyUtils.newJSONObject(result);

            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.other("开通摸鱼🐟提交画鱼成功");
                Toast.show("开通摸鱼🐟提交画鱼成功");
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "antfishFinishTask err:", t);
        }
        return false;
    }

    //解救鱼
    private boolean rescueFish() {
        try {
            String result = AntOceanRpcCall.rescueFish();
            JSONObject jo = MyUtils.newJSONObject(result);
            if (MessageUtil.checkResultCode(TAG, jo)) {
                // 解析解救后的状态
                JSONObject myFish = jo.optJSONObject("myFish");
                if (myFish != null) {
                    JSONObject interactVO = myFish.optJSONObject("interactVO");
                    if (interactVO != null) {
                        String fishInteractStatus = interactVO.optString("fishInteractStatus", "");
                        int remainChance = interactVO.optInt("remainTouchChance", 0);
                        int touchTotal = interactVO.optInt("touchTotal", 0);
                        
                        Log.other("摸鱼解救🐟解救成功[" + fishInteractStatus + "]可摸鱼次数" + remainChance + "累计摸鱼" + touchTotal);
                        Toast.show("摸鱼解救🐟解救成功[" + fishInteractStatus + "]");
                    } else {
                        Log.other("摸鱼任务🐟解救成功");
                    }
                } else {
                    Log.other("摸鱼任务🐟解救成功");
                }
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "rescueFish err:", t);
        }
        return false;
    }

    /**
     * 点赞别人的鱼得能量。
     * <p>点赞(LIKE)与点踩(DISLIKE)奖励相同，均为每次 1g，此处固定用 LIKE，不伤他人。
     * <p>每日上限由服务端 {@code appraiseRewardRemainNum} 给出（实测满额 30 次），归零即停。
     * <p>一次列表可批量评价：列表每页约 10 条，逐条评完再重拉，避免每条都拉一次列表。
     */
    private void antfishAppraiseFish() {
        if (Status.hasFlagToday("Ocean::FISH_APPRAISE_LIMIT")) return;
        try (TaskLifecycle.Work work = TaskLifecycle.enter()) {
            if (work == null) return;
            long day = Math.floorDiv(System.currentTimeMillis() + 28800000L, 86400000L);
            Runnable checkpoint = () -> {
                TimeUtil.sleep(0);
                if (day != Math.floorDiv(System.currentTimeMillis() + 28800000L, 86400000L)) throw new TaskCancelledException();
            };
            long totalEnergy = 0;
            int count = 0;
            Set<String> attempted = new HashSet<>();
            outer:
            while (count < 40) {
                checkpoint.run();
                JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.antfishQueryNeedAppraiseFishList());
                checkpoint.run();
                if (RpcRequestGuard.isFailure(jo) || !MessageUtil.checkResultCode(TAG, jo)) {
                    Log.record("海洋摸鱼[点赞列表]：接口未成功，resultCode=" + jo.optString("resultCode", "缺失") + "，本轮停止");
                    break;
                }
                Object remain = jo.opt("appraiseRewardRemainNum");
                Integer remaining = remain instanceof String || remain instanceof Number ? StringUtil.parseIntOrNull(remain.toString()) : null;
                if (remaining != null && remaining == 0) {
                    Status.flagToday("Ocean::FISH_APPRAISE_LIMIT");
                    break;
                }
                JSONArray fishList = jo.optJSONArray("fishList");
                if (fishList == null) {
                    Log.record("海洋摸鱼[点赞列表]：缺少有效 fishList，未确认今日满额");
                    break;
                }
                boolean appraisedAny = false;
                for (int i = 0; i < fishList.length() && count < 40; i++) {
                    JSONObject fish = fishList.optJSONObject(i);
                    JSONObject appraisal = fish == null ? null : fish.optJSONObject("appraiseVO");
                    if (appraisal == null || !Boolean.TRUE.equals(appraisal.opt("canAppraise"))) continue;
                    if (!(fish.opt("imageId") instanceof String) || !(fish.opt("seasonId") instanceof String)) continue;
                    String imageId = fish.optString("imageId").trim(), seasonId = fish.optString("seasonId").trim();
                    Object owner = appraisal.opt("receiveAppraiseUserId");
                    if (!(owner instanceof String) || ((String) owner).trim().isEmpty()) owner = fish.opt("userId");
                    if (!(owner instanceof String)) continue;
                    String targetUserId = ((String) owner).trim();
                    if (imageId.isEmpty() || seasonId.isEmpty() || targetUserId.isEmpty()
                            || !attempted.add(new JSONArray().put(imageId).put(seasonId).put(targetUserId).toString())) continue;
                    checkpoint.run();
                    JSONObject response = MyUtils.newJSONObject(AntOceanRpcCall.antfishFishAppraise(imageId, seasonId, targetUserId));
                    checkpoint.run();
                    if (RpcRequestGuard.isFailure(response) || !MessageUtil.checkResultCode(TAG, response)) {
                        Log.record("海洋摸鱼[点赞回执]：未确认受理，resultCode=" + response.optString("resultCode", "缺失") + "，本轮停止");
                        break outer;
                    }
                    count++;
                    appraisedAny = true;
                    JSONArray rewards = response.optJSONArray("appraiseRewardList");
                    boolean validRewards = rewards != null && rewards.length() <= 1000;
                    long energyThis = 0;
                    for (int j = 0; validRewards && j < rewards.length(); j++) {
                        JSONObject reward = rewards.optJSONObject(j);
                        JSONObject ext = reward == null ? null : reward.optJSONObject("extInfo");
                        JSONObject popup = ext == null ? null : ext.optJSONObject("popup");
                        Object raw = popup == null ? null : popup.opt("rightsNums");
                        Integer amount = raw instanceof String || raw instanceof Number ? StringUtil.parseIntOrNull(raw.toString()) : null;
                        if (amount == null || amount < 0) validRewards = false;
                        else energyThis += amount;
                    }
                    remain = response.opt("appraiseRewardRemainNum");
                    remaining = remain instanceof String || remain instanceof Number ? StringUtil.parseIntOrNull(remain.toString()) : null;
                    if (validRewards) totalEnergy += energyThis;
                    if (remaining != null && remaining == 0 || validRewards && energyThis == 0) {
                        Status.flagToday("Ocean::FISH_APPRAISE_LIMIT");
                        Log.record("海洋摸鱼[点赞]：今日奖励已满额，本轮停止");
                        break outer;
                    }
                    if (!validRewards) {
                        Log.record("海洋摸鱼[点赞回执]：已受理但奖励结构无效，未确认今日满额，本轮停止");
                        break outer;
                    }
                    TimeUtil.sleep(1000);
                }
                if (!appraisedAny) break;
            }
            if (totalEnergy > 0) Log.other("海洋摸鱼点赞[" + count + "]次，共获得" + totalEnergy + "g能量");
            if (count == 40) Log.record("海洋摸鱼[点赞]：达到本轮40次上限，剩余次数留待下轮");
        } catch (TaskCancelledException e) { throw e;
        } catch (Throwable t) {
            Log.err(TAG, "antfishAppraiseFish err:", t);
        }
    }

    /**
     * 处理任务（查询并完成任务获取摸鱼次数）
     */
    private void antfishHandleTasks() {
        try {
            String result = AntOceanRpcCall.antfishListTask();
            JSONObject jo = MyUtils.newJSONObject(result);

            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }

            JSONArray taskInfoList = jo.optJSONArray("taskInfoList");
            if (taskInfoList == null || taskInfoList.length() == 0) {
                Log.i("海洋摸鱼🐟暂无任务");
                return;
            }


            for (int i = 0; i < taskInfoList.length(); i++) {
                JSONObject taskInfo = taskInfoList.optJSONObject(i);
                if (taskInfo == null) continue;

                // 解析任务基础信息
                JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                if (taskBaseInfo == null) continue;

                String taskType = taskBaseInfo.optString("taskType", "");
                String taskStatus = taskBaseInfo.optString("taskStatus", "");
                String taskMode = taskBaseInfo.optString("taskMode", "");

                // 解析 bizInfo
                JSONObject bizInfo = MyUtils.newJSONObject(taskBaseInfo.optString("bizInfo", "{}"));
                String taskTitle = bizInfo.optString("taskTitle", "未知任务");

                // 解析任务奖励信息
                JSONObject taskRights = taskInfo.optJSONObject("taskRights");
                int awardCount = taskRights != null ? taskRights.optInt("awardCount", 0) : 0;

                // 已完成任务领取奖励
                if ("FINISHED".equals(taskStatus)) {
                    if (antfishReceiveTaskAward(taskType)) {
                        Log.other("摸鱼任务🎖️领取[" + taskTitle + "]获得摸鱼次数*" + awardCount);
                    }
                    continue;
                }
                //黑名单任务跳过
                if (AntOceanFishBlackList.getValue().contains(taskTitle)) {
                    continue;
                }
                // 处理其他 TODO 状态任务
                if ("TODO".equals(taskStatus)) {
                    if (antfishFinishTask(taskTitle, taskType)) {
                        if (antfishReceiveTaskAward(taskType)) {
                            Log.other("摸鱼任务🎖️领取[" + taskTitle + "]获得摸鱼次数*" + awardCount);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "antfishHandleTasks err:", t);
        }
    }

    /**
     * 完成任务：完成与否以任务列表为准（探针复核），响应不可信；
     * 400000040「不支持rpc调用」由 TaskAttemptPolicy 代为伪申报（同 antiep 家族）。
     */
    private boolean antfishFinishTask(String taskTitle, String taskType) {
        Outcome outcome = TaskAttemptPolicy.handle("ocean::fish::" + taskType, taskTitle, null,
                () -> attemptAntfishFinishTask(taskTitle, taskType), Log::other,
                new TaskAttemptPolicy.Site("AntOceanFishBlackList", "摸鱼任务", taskType, "ANTAIFISH",
                        (k) -> probeAntfishStatus(taskType)).withScene("ANTAIFISH").withSource("ANTAIFISH"));
        return outcome == Outcome.DONE;
    }

    private Outcome attemptAntfishFinishTask(String taskTitle, String taskType) {
        try {
            String result = AntOceanRpcCall.antfishFinishTask(taskType);
            JSONObject jo = MyUtils.newJSONObject(result);
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOceanFishBlackList", taskTitle, jo);
            if (MessageUtil.checkResultCode(TAG, jo)) {
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, "ANTAIFISH")) {
                return Outcome.UNSUPPORTED;
            }
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "attemptAntfishFinishTask err:", t);
            return Outcome.RETRY;
        }
        return Outcome.UNABLE;
    }

    /** 列表状态探针：重拉摸鱼任务列表（ANTAIFISH），按 taskType 匹配该任务当前状态。 */
    private static TaskAttemptPolicy.ProbeResult probeAntfishStatus(String taskType) {
        try {
            JSONObject jo = MyUtils.newJSONObject(AntOceanRpcCall.antfishListTask());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONArray taskInfoList = jo.optJSONArray("taskInfoList");
            if (taskInfoList == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            for (int i = 0; i < taskInfoList.length(); i++) {
                JSONObject taskInfo = taskInfoList.optJSONObject(i);
                JSONObject base = taskInfo == null ? null : taskInfo.optJSONObject("taskBaseInfo");
                if (base == null) return TaskAttemptPolicy.ProbeResult.UNKNOWN;
                if (!taskType.equals(base.optString("taskType"))) {
                    continue;
                }
                String status = base.optString("taskStatus");
                if ("FINISHED".equals(status)) {
                    return TaskAttemptPolicy.ProbeResult.FINISHED;
                }
                if ("RECEIVED".equals(status)) {
                    return TaskAttemptPolicy.ProbeResult.RECEIVED;
                }
                return "TODO".equals(status) ? TaskAttemptPolicy.ProbeResult.TODO : TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            // 任务已从列表消失：视为已完成且已领
            return TaskAttemptPolicy.ProbeResult.GONE;
        } catch (Throwable t) {
            if (t instanceof TaskCancelledException) throw (TaskCancelledException) t;
            Log.err(TAG, "probeAntfishStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /**
     * 领取任务奖励
     */
    private boolean antfishReceiveTaskAward(String taskType) {
        try {
            String result = AntOceanRpcCall.antfishReceiveTaskAward(taskType);
            JSONObject jo = MyUtils.newJSONObject(result);
            if (!Boolean.FALSE.equals(jo.opt("success")) && MessageUtil.checkResultCode(TAG, jo)) {
                return true;
            }
            Log.record("海洋摸鱼领奖：服务端未确认成功，任务保留重试，状态=" + jo.optString("resultCode", "UNKNOWN"));
        } catch (Throwable t) {
            Log.err(TAG, "antfishReceiveTaskAward err:", t);
        }
        return false;
    }

    /**
     * 执行摸鱼
     */
    private void touchfish() {
        try {
            // 先查询主页获取剩余摸鱼次数
            String homeResult = AntOceanRpcCall.antfishHomepage();
            JSONObject homeJo = MyUtils.newJSONObject(homeResult);

            if (!MessageUtil.checkResultCode(TAG, homeJo)) {
                return;
            }

            // 从主页响应中获取摸鱼相关信息
            JSONObject myFish = homeJo.optJSONObject("myFish");
            if (myFish == null) {
                Log.record("海洋摸鱼未获取到[我的鱼信息]");
                return;
            }

            // 获取交互状态
            JSONObject interactVO = myFish.optJSONObject("interactVO");
            if (interactVO == null) {
                Log.i("海洋摸鱼🐟未获取到交互状态信息");
                return;
            }

            int remainTouchChance = interactVO.optInt("remainTouchChance", 0);


            if (remainTouchChance <= 0) {
                return;
            }

            // 执行摸鱼循环
            int touchCount = 0;
            int totalEnergy = 0;
            // 护底：防止服务端未返回剩余摸鱼次数导致 while 永不退出（线程永久挂起，只能重启进程恢复）
            int touchGuard = 0;
            final int MAX_TOUCH = 200;
            while (remainTouchChance > 0 && touchGuard < MAX_TOUCH) {
                touchGuard++;
                String touchResult = AntOceanRpcCall.antfishTouchfish();
                JSONObject touchJo = MyUtils.newJSONObject(touchResult);

                if (!MessageUtil.checkResultCode(TAG, touchJo)) {
                    Log.other("海洋摸鱼🐟摸鱼失败");
                    break;
                }

                touchCount++;

                // 解析摸鱼结果
                String touchType = touchJo.optString("touchType", "");
                JSONArray touchRewardList = touchJo.optJSONArray("touchRewardList");

                int energyGain = 0;
                String rewardDesc = "";
                String rewardType = "";

                // 循环处理奖励列表
                for (int i = 0; touchRewardList != null && i < touchRewardList.length(); i++) {
                    JSONObject reward = touchRewardList.optJSONObject(i);
                    if (reward == null) continue;

                    JSONObject extInfo = reward.optJSONObject("extInfo");
                    if (extInfo == null) continue;

                    JSONObject popup = extInfo.optJSONObject("popup");
                    if (popup == null) continue;

                    energyGain += popup.optInt("rightsNums", 0);
                    if (rewardDesc.isEmpty()) {
                        rewardDesc = popup.optString("name", "");
                    }
                    if (rewardType.isEmpty()) {
                        rewardType = reward.optString("rewardType", "");
                    }

                    // 检查是否摸到鱼
                    JSONObject captureInfoVO = touchJo.optJSONObject("captureInfoVO");
                    if (captureInfoVO != null && "touchFish".equals(touchType)) {
                        String captureNickName = captureInfoVO.optString("nickName", "");
                        String captureUserId = captureInfoVO.optString("userId", "未知ID");
                        String displayName = captureNickName.isEmpty() ? captureUserId : captureNickName;
                        Log.other("海洋摸鱼🐟摸到了[" + displayName + "]的鱼获得" + popup.optInt("rightsNums", 0) + "g能量");
                        Toast.show("海洋摸鱼🐟获得" + popup.optInt("rightsNums", 0) + "g能量");
                    } else {
                        Log.other("海洋摸鱼🐟[" + popup.optString("name", "") + "]" + popup.optInt("rightsNums", 0) + "g");
                        Toast.show("海洋摸鱼🐟获得" + popup.optInt("rightsNums", 0) + "g能量");
                    }
                }
                totalEnergy += energyGain;
                Statistics.addData(Statistics.DataType.COLLECTED, energyGain);

                // 更新剩余次数：仅当响应明确带回 myFish.interactVO 时才采用，否则视为无法继续，安全退出避免死循环
                boolean remainUpdated = false;
                JSONObject myFishResult = touchJo.optJSONObject("myFish");
                if (myFishResult != null) {
                    JSONObject interactResult = myFishResult.optJSONObject("interactVO");
                    if (interactResult != null) {
                        remainTouchChance = interactResult.optInt("remainTouchChance", 0);
                        remainUpdated = true;
                    }
                }
                if (!remainUpdated) {
                    Log.record("海洋摸鱼🐟服务端未返回剩余摸鱼次数，结束摸鱼循环避免死循环");
                    break;
                }
            }

            if (touchGuard >= MAX_TOUCH) {
                Log.record("海洋摸鱼🐟摸鱼循环达到上限[" + MAX_TOUCH + "]，强制退出（疑似服务端未正确递减剩余次数）");
            }

            if (touchCount > 0) {
                Log.other("海洋摸鱼🐟[本次]#摸鱼" + touchCount + "次#获得" + totalEnergy + "g能量");
                Toast.show("海洋摸鱼🐟获得" + totalEnergy + "g能量");
            }

        } catch (Throwable t) {
            Log.err(TAG, "antfishDrawFish err:", t);
        }
    }

}
