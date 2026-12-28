package io.github.aw1y2z.sesame.model.task.antFarm;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Random;
import java.util.UUID;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MyUtils;
import io.github.aw1y2z.sesame.util.RandomUtil;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

public class AntFarmRpcCall {
    private static final String VERSION = "1.8.2302070202.46";

    public static String enterFarm(String userId) {
        String args = "[{\"queryLastRecordNum\":true,\"recall\":false,\"requestType\":\"NORMAL\"," + "\"sceneCode" + "\":\"ANTFARM\",\"source\":\"H5\",\"userId\":\"" + userId + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.enterFarm", args);
    }

    public static String enterFarm(String farmId, String userId) {
        String shareUniqueId = System.currentTimeMillis() + "_" + userId;
        return ApplicationHook.requestString("com.alipay.antfarm.enterFarm",
            "[{\"animalId\":\"\",\"bizCode\":\"\",\"farmId\":\"" + farmId + "\",\"gotoneScene\":\"\",\"gotoneTemplateId\":\"\"," +
            "\"groupId\":\"\",\"growthExtInfo\":\"\",\"inviteUserId\":\"\",\"masterFarmId\":\"\",\"queryLastRecordNum\":true,\"recall\":false," +
            "\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"shareId\":\"\",\"shareUniqueId\":\"" + shareUniqueId + "\"," +
            "\"source\":\"ANTFOREST\",\"starFarmId\":\"\",\"subBizCode\":\"\",\"touchRecordId\":\"\"," +
            "\"userId\":\"" + userId + "\",\"version\":\"" + VERSION + "\"}]");
    }

    // 一起拿小鸡饲料
    public static String letsGetChickenFeedTogether() {
        String args1 = "[{\"needHasInviteUserByCycle\":\"true\",\"requestType\":\"RPC\"," + "\"sceneCode" + "\":\"ANTFARM_P2P\",\"source\":\"ANTFARM\",\"startIndex\":0," + "\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.canInvitePersonListP2P", args1);
    }

    // 赠送饲料
    public static String giftOfFeed(String bizTraceId, String userId) {
        String args1 = "[{\"beInvitedUserId\":\"" + userId + "\",\"bizTraceId\":\"" + bizTraceId + "\",\"requestType" + "\":\"RPC\",\"sceneCode\":\"ANTFARM_P2P\"," + "\"source\":\"ANTFARM\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.inviteP2P", args1);
    }

    public static String syncAnimalStatus(String farmId) throws org.json.JSONException {
        return syncAnimalStatus(farmId, false);
    }

    public static String syncAnimalStatus(String farmId, boolean queryFoodStockInfo) throws org.json.JSONException {
        JSONObject args = MyUtils.newJSONObject("{}");
        args.put("farmId", farmId).put("operType", "FEEDSYNC").put("queryFoodStockInfo", queryFoodStockInfo)
                .put("recall", false).put("requestType", "NORMAL").put("sceneCode", "ANTFARM")
                .put("source", "H5").put("userId", farmId2UserId(farmId)).put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.syncAnimalStatus", new JSONArray().put(args).toString());
    }

    public static String queryNpcFarm(String farmId) throws JSONException {
        JSONObject args = MyUtils.newJSONObject("{}");
        args.put("farmId", farmId).put("operTag", "SYNC_NPC").put("operType", "QUERY_FARM_INFO")
                .put("requestType", "NORMAL").put("sceneCode", "ANTFARM").put("source", "H5").put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.syncAnimalStatus", new JSONArray().put(args).toString());
    }

    public static String hireNpcAnimal(String animalId, String source) throws JSONException {
        JSONObject args = MyUtils.newJSONObject("{}");
        args.put("hireActionType", "HIRE_IN_SELF_FARM").put("hireAnimalId", animalId).put("isNpcAnimal", true)
                .put("requestType", "NORMAL").put("sceneCode", "ANTFARM").put("source", source).put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.hireAnimal", new JSONArray().put(args).toString());
    }

    public static String sendBackNpcAnimal(String animalId, String currentFarmId, String masterFarmId) throws JSONException {
        return sendBackNpcAnimal(animalId, currentFarmId, masterFarmId, "H5");
    }

    public static String sendBackNpcAnimal(String animalId, String currentFarmId, String masterFarmId, String source) throws JSONException {
        JSONObject args = MyUtils.newJSONObject("{}");
        args.put("animalId", animalId).put("currentFarmId", currentFarmId).put("masterFarmId", masterFarmId)
                .put("receiveNPCReward", true).put("requestType", "NORMAL").put("sceneCode", "ANTFARM")
                .put("sendType", "NORMAL").put("source", source).put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.sendBackAnimal", new JSONArray().put(args).toString());
    }

    public static String listPigeonFarmTasks() throws JSONException {
        return listNpcFarmTasks("zhimaxiaoji_lianjin", "ANTFARM_ZHIMA_NPC_TASK");
    }

    public static String listNpcFarmTasks(String source, String taskSceneCode) throws JSONException {
        JSONObject args = MyUtils.newJSONObject("{}");
        args.put("requestType", "NORMAL").put("sceneCode", "ANTFARM").put("source", source)
                .put("taskSceneCode", taskSceneCode).put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.listFarmTask", new JSONArray().put(args).toString());
    }

    public static String receivePigeonFarmAward(String taskId, String awardType) throws JSONException {
        return receiveNpcFarmAward(taskId, awardType, "zhimaxiaoji_lianjin", "ANTFARM_ZHIMA_NPC_TASK");
    }

    public static String receiveNpcFarmAward(String taskId, String awardType, String source, String taskSceneCode) throws JSONException {
        JSONObject args = MyUtils.newJSONObject("{}");
        args.put("taskId", taskId).put("awardType", awardType).put("requestType", "NORMAL").put("sceneCode", "ANTFARM")
                .put("source", source).put("taskSceneCode", taskSceneCode).put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.receiveFarmTaskAward", new JSONArray().put(args).toString());
    }

    public static String npcVisitAnimal() throws JSONException {
        JSONObject args = MyUtils.newJSONObject();
        args.put("requestType", "NORMAL").put("sceneCode", "ANTFARM").put("source", "H5").put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.npcVisitAnimal", new JSONArray().put(args).toString());
    }

    public static String npcVisitAnimalReport(String animalId, String actionType) throws JSONException {
        JSONObject args = MyUtils.newJSONObject();
        args.put("animalId", animalId).put("actionType", actionType).put("reportTime", System.currentTimeMillis())
                .put("requestType", "NORMAL").put("sceneCode", "ANTFARM").put("source", "H5").put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.npcVisitAnimalReport", new JSONArray().put(args).toString());
    }

    public static String doNpcFarmTask(String bizKey, String taskSceneCode) throws JSONException {
        if (bizKey == null || bizKey.trim().isEmpty() || taskSceneCode == null || taskSceneCode.trim().isEmpty()
                || TaskAlternative.isTransactionTask(bizKey)) return "{}";
        JSONObject args = MyUtils.newJSONObject();
        args.put("bizKey", bizKey).put("taskSceneCode", taskSceneCode).put("requestType", "NORMAL")
                .put("sceneCode", "ANTFARM").put("source", "H5").put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.doFarmTask", new JSONArray().put(args).toString());
    }

    public static String sleep() {
        String args1 = "[{\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"LOVECABIN\"," + "\"version" + "\":\"unknown\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.sleep", args1);
    }

    public static String wakeUp() {
        String args1 = "[{\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"LOVECABIN\"," + "\"version" + "\":\"unknown\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.wakeUp", args1);
    }

    public static String queryLoveCabin(String userId) {
        String args = "[{\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"LOVECABIN\",\"userId\":\"" + userId + "\"}]";
        //        String args1 = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"ENTERFARM\",
        //        \"userId\":\"" + userId + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.queryLoveCabin", args);
    }

    public static String rewardFriend(String consistencyKey, String friendId, String productNum, String time) {
        String args1 = "[{\"canMock\":true,\"consistencyKey\":\"" + consistencyKey + "\",\"friendId\":\"" + friendId + "\"," + "\"operType\":\"1\",\"productNum\":" + productNum + ",\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"time\":" + time + ",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.rewardFriend", args1);
    }

    public static String recallAnimal(String animalId, String currentFarmId, String masterFarmId) {
        String args1 = "[{\"animalId\":\"" + animalId + "\",\"currentFarmId\":\"" + currentFarmId + "\"," + "\"masterFarmId\":\"" + masterFarmId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.recallAnimal", args1);
    }

    public static String orchardRecallAnimal(String animalId, String userId) {
        String args1 = "[{\"animalId\":\"" + animalId + "\",\"orchardUserId\":\"" + userId + "\",\"requestType" + "\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"zhuangyuan_zhaohuixiaoji\",\"version\":\"0.1" + ".2403061630.6\"}]";
        return ApplicationHook.requestString("com.alipay.antorchard.recallAnimal", args1);
    }

    public static String sendBackAnimal(String sendType, String animalId, String currentFarmId, String masterFarmId) {
        String args1 = "[{\"animalId\":\"" + animalId + "\",\"currentFarmId\":\"" + currentFarmId + "\"," + "\"masterFarmId\":\"" + masterFarmId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"sendType\":\"" + sendType + "\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.sendBackAnimal", args1);
    }

    public static String harvestProduce(String farmId) {
        String args1 = "[{\"canMock\":true,\"farmId\":\"" + farmId + "\",\"giftType\":\"\"," + "\"requestType" + "\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.harvestProduce", args1);
    }

    public static String getCharityAccount(String userId) {
        String args = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"userId\":\"" + userId + "\",\"version\":\"unknown\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.getCharityAccount", args);
    }

    public static String listActivityInfo() {
        String args1 = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.listActivityInfo", args1);
    }

    public static String getProjectInfo(String projectId) {
        String args = "[{\"activityId\":\"\",\"projectId\":\"" + projectId + "\",\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"ANTFARM\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.getProjectInfo", args);
    }

    public static String donation(String activityId, int donationAmount) {
        String args1 = "[{\"activityId\":\"" + activityId + "\",\"donationAmount\":" + donationAmount + "," + "\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.donation", args1);
    }

    /**
     * 爱心鸡结号(S2)捐蛋：真实接口使用 projectId（非 activityId），并带 cele:1。
     */
    public static String donationCompetition(String projectId, int donationAmount) {
        String args1 = "[{\"cele\":1,\"donationAmount\":" + donationAmount + ",\"projectId\":\"" + projectId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.donation", args1);
    }

    public static String listFarmTask() {
        String args1 = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.listFarmTask", args1);
    }

    public static String getAnswerInfo() {
        String args1 = "[{\"answerSource\":\"foodTask\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.getAnswerInfo", args1);
    }

    public static String answerQuestion(String quesId, int answer) {
        String args1 = "[{\"answers\":\"[{\\\"questionId\\\":\\\"" + quesId + "\\\",\\\"answers\\\":[" + answer + "]}]\",\"bizkey\":\"ANSWER\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"," + "\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.doFarmTask", args1);
    }

    //String outBizNo = taskType + "_" + RandomUtil.nextDouble();
    //{"bizKey":"IP_EXCHANGE_TASK","requestType":"RPC","sceneCode":"ANTFARM","source":"antfarm_villa","taskSceneCode":"ANTFARM_IP_DRAW_TASK"}

    //{"bizKey":"ccl_rongrongxiaoji","requestType":"RPC","sceneCode":"ANTFARM","source":"antfarm_villa","taskSceneCode":"ANTFARM_DAILY_DRAW_TASK"}
    public static String doFarmTask(String bizKey, String taskSceneCode) {
        // 另一种实现方案 payload 只剩一份实现，见 TaskAlternative.request（version 沿用本模块的 VERSION）
        return TaskAlternative.request(bizKey, taskSceneCode, VERSION);
    }

    //{"bizKey":"SHH_liyunrui","requestType":"NORMAL","sceneCode":"ANTFARM","source":"H5","version":"1.8.2302070202.46"}]}
    public static String doFarmTask(String bizKey) {
        if (TaskAlternative.isTransactionTask(bizKey)) {
            Log.i("⏭️跳过交易/履约类任务#bizKey=" + bizKey + "，不自动申报");
            return "{}";
        }
        String args1 = "[{\"bizKey\":" + JSONObject.quote(bizKey) + ",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.doFarmTask", args1);
    }

    public static String finishTask(String taskType, String sceneCode) {
        StringBuilder randomStr = new StringBuilder(8);
        String RANDOM_CHAR_POOL = "0123456789abcdef";
        Random RANDOM = new Random();
        for (int i = 0; i < 8; i++) {
            randomStr.append(RANDOM_CHAR_POOL.charAt(RANDOM.nextInt(RANDOM_CHAR_POOL.length())));
        }
        String outBizNo = taskType + "_" + System.currentTimeMillis() + "_" + randomStr;
        //{"outBizNo":"IP_SHANGYEHUA_TASK_1764696782007_f5c68d4d","requestType":"RPC","sceneCode":"ANTFARM_IP_DRAW_TASK","source":"ADBASICLIB","taskType":"IP_SHANGYEHUA_TASK"}
        String args1 = "[{\"outBizNo\":\"" + outBizNo + "\",\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"ADBASICLIB\",\"taskType\":\"" + taskType + "\"}]";
        return ApplicationHook.requestString("com.alipay.antiep.finishTask", args1);
    }

    public static String receiveFarmTaskAward(String taskId, String awardType) {
        String awardTypeArg = awardType.isEmpty() ? "" : "\"awardType\":" + JSONObject.quote(awardType) + ",";
        String args1 = "[{" + awardTypeArg + "\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"taskId\":" + JSONObject.quote(taskId) + ",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.receiveFarmTaskAward", args1);
    }

    public static String queryOptionalPlay() {
        String args1 = "[{\"bizType\":\"ANTFARM\",\"commonDegradeFilterRequest\":{\"appMode\":\"normal\",\"deviceLevel\":\"high\",\"initialized\":true,\"platform\":\"Android\",\"unityDeviceLevel\":\"high\"},\"playTypeList\":[\"TASK_TRIGGER\",\"TOP_UP_COUPON\"],\"recentAppRecordList\":[],\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM_COMMON\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.charitygamecenter.queryOptionalPlay", args1);
    }

    public static String receiveTaskAwardantfarm(int awardCountForReceive, String sceneCode, String taskType) {
        String args1 = "[{\"awardCountForReceive\":" + awardCountForReceive + ",\"ignoreLimit\":true,\"requestType\":\"RPC\",\"sceneCode\":\"" + sceneCode + "\",\"source\":\"antfarm\",\"taskType\":\"" + taskType + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.receiveTaskAwardantfarm", args1);
    }

    public static String listToolTaskDetails() {
        String args1 = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.listToolTaskDetails", args1);
    }

    public static String receiveToolTaskReward(String rewardType, int rewardCount, String taskType) throws JSONException {
        JSONObject args = MyUtils.newJSONObject().put("ignoreLimit", false).put("requestType", "NORMAL")
                .put("rewardCount", rewardCount).put("rewardType", rewardType).put("sceneCode", "ANTFARM")
                .put("source", "H5").put("taskType", taskType).put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.receiveToolTaskReward", new JSONArray().put(args).toString());
    }

    public static String feedAnimal(String farmId) {
        String args1 = "[{\"animalType\":\"CHICK\",\"canMock\":true,\"farmId\":\"" + farmId + "\",\"requestType" + "\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.feedAnimal", args1);
    }

    public static String listFarmTool() {
        String args1 = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.listFarmTool", args1);
    }

    public static String useFarmTool(String targetFarmId, String toolId, String toolType) throws org.json.JSONException {
        org.json.JSONObject args = io.github.aw1y2z.sesame.util.MyUtils.newJSONObject().put("requestType", "NORMAL")
                .put("sceneCode", "ANTFARM").put("source", "H5").put("targetFarmId", targetFarmId)
                .put("toolId", toolId).put("toolType", toolType).put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.useFarmTool", new org.json.JSONArray().put(args).toString());
    }

    public static String useDollTool(String farmId, String toolId, String achievementId, String dollId) throws org.json.JSONException {
        org.json.JSONObject args = io.github.aw1y2z.sesame.util.MyUtils.newJSONObject().put("requestType", "NORMAL")
                .put("sceneCode", "ANTFARM").put("source", "H5").put("targetFarmId", farmId).put("toolId", toolId)
                .put("toolType", "DOLLTOOL").put("achievementId", achievementId).put("dollId", dollId).put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.useFarmTool", new org.json.JSONArray().put(args).toString());
    }

    public static String queryAntfarmDoll(String dollId) throws org.json.JSONException {
        org.json.JSONObject args = io.github.aw1y2z.sesame.util.MyUtils.newJSONObject().put("dollId", dollId)
                .put("requestType", "NORMAL").put("sceneCode", "ANTFARM").put("source", "H5").put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.queryAntfarmDoll", new org.json.JSONArray().put(args).toString());
    }

    public static String rankingList(int pageStartSum) {
        String args1 = "[{\"pageSize\":20,\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"," + "\"startNum\":" + pageStartSum + ",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.rankingList", args1);
    }

    public static String notifyFriend(String animalId, String notifiedFarmId) {
        String args1 = "[{\"animalId\":\"" + animalId + "\",\"animalType\":\"CHICK\",\"canBeGuest\":true," + "\"notifiedFarmId\":\"" + notifiedFarmId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.notifyFriend", args1);
    }

    public static String feedFriendAnimal(String friendFarmId) {
        String args = "[{\"friendFarmId\":\"" + friendFarmId + "\",\"requestType\":\"NORMAL\"," + "\"sceneCode" + "\":\"ANTFARM\",\"source\":\"chInfo_ch_appcollect__chsub_my-recentlyUsed\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.feedFriendAnimal", args);
    }

    public static String feedFriendAnimal(String friendFarmId, String groupId) {
        if (StringUtil.isEmpty(groupId)) {
            return feedFriendAnimal(friendFarmId);
        }
        String args = "[{\"friendFarmId\":\"" + friendFarmId + "\",\"groupId\":\"" + groupId + "\",\"requestType" + "\":\"NORMAL\",\"sceneCode\":\"ChickFamily\",\"source\":\"H5\",\"spaceType\":\"ChickFamily\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.feedFriendAnimal", args);
    }

    public static String farmId2UserId(String farmId) {
        int l = farmId.length() / 2;
        return farmId.substring(l);
    }

    public static String collectManurePot(String manurePotNO) {
        return ApplicationHook.requestString("com.alipay.antfarm.collectManurePot", "[{\"manurePotNOs\":\"" + manurePotNO + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String sign() {
        return ApplicationHook.requestString("com.alipay.antfarm.sign", "[{\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }

    /** 面包机：把饲料兑换成面包，count 为兑换份数 */
    public static String makeSnack(int count) {
        return ApplicationHook.requestString("com.alipay.antfarm.makeSnack",
            "[{\"count\":" + count + ",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]");
    }

    public static String initFarmGame(String gameType) {
        if ("flyGame".equals(gameType)) {
            return ApplicationHook.requestString("com.alipay.antfarm.initFarmGame", "[{\"gameType\":\"flyGame\"," + "\"requestType\":\"RPC\",\"sceneCode\":\"FLAYGAME\"," + "\"source\":\"FARM_game_yundongfly\"," + "\"toolTypes\":\"ACCELERATETOOL,SHARETOOL,NONE\",\"version\":\"\"}]");
        }
        return ApplicationHook.requestString("com.alipay.antfarm.initFarmGame", "[{\"gameType\":\"" + gameType + "\"," + "\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"toolTypes\":\"STEALTOOL," + "ACCELERATETOOL,SHARETOOL\"}]");
    }

    public static int RandomScore(String str) {
        if ("starGame".equals(str)) {
            return RandomUtil.nextInt(300, 400);
        } else if ("jumpGame".equals(str)) {
            return RandomUtil.nextInt(250, 270) * 10;
        } else if ("flyGame".equals(str)) {
            return RandomUtil.nextInt(4000, 8000);
        } else if ("hitGame".equals(str)) {
            return RandomUtil.nextInt(80, 120);
        } else {
            return 210;
        }
    }

    public static String recordFarmGame(String gameType) {
        String uuid = getUuid();
        String md5String = getMD5(uuid);
        int score = RandomScore(gameType);
        if ("flyGame".equals(gameType)) {
            int foodCount = score / 50;
            return ApplicationHook.requestString("com.alipay.antfarm.recordFarmGame", "[{\"foodCount\":" + foodCount + ",\"gameType\":\"flyGame\",\"md5\":\"" + md5String + "\"," + "\"requestType\":\"RPC\",\"sceneCode\":\"FLAYGAME\",\"score\":" + score + ",\"source" + "\":\"ANTFARM\"," + "\"toolTypes\":\"ACCELERATETOOL,SHARETOOL,NONE\",\"uuid\":\"" + uuid + "\",\"version\":\"\"}]");
        }
        return ApplicationHook.requestString("com.alipay.antfarm.recordFarmGame", "[{\"gameType\":\"" + gameType + "\",\"md5\":\"" + md5String + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"score\":" + score + ",\"source\":\"H5\",\"toolTypes\":\"STEALTOOL,ACCELERATETOOL,SHARETOOL\"," + "\"uuid\":\"" + uuid + "\"}]");
    }

    private static String getUuid() {
        StringBuilder sb = new StringBuilder();
        for (String str : UUID.randomUUID().toString().split("-")) {
            sb.append(str.substring(str.length() / 2));
        }
        return sb.toString();
    }

    public static String getMD5(String password) {
        try {
            // 得到一个信息摘要器
            MessageDigest digest = MessageDigest.getInstance("md5");
            byte[] result = digest.digest(password.getBytes());
            StringBuilder buffer = new StringBuilder();
            // 把没一个byte 做一个与运算 0xff;
            for (byte b : result) {
                // 与运算
                int number = b & 0xff;// 加盐
                String str = Integer.toHexString(number);
                if (str.length() == 1) {
                    buffer.append("0");
                }
                buffer.append(str);
            }

            // 标准的md5加密后的结果
            return buffer.toString();
        } catch (NoSuchAlgorithmException e) {
            e.printStackTrace();
            return "";
        }
    }

    /* 小鸡厨房 */

    public static String enterKitchen(String userId) {
        return ApplicationHook.requestString("com.alipay.antfarm.enterKitchen", "[{\"requestType\":\"RPC\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"antfarmzuofanrw\",\"userId\":\"" + userId + "\",\"version" + "\":\"unknown\"}]");
    }

    public static String collectDailyFoodMaterial(int dailyFoodMaterialAmount) {
        return ApplicationHook.requestString("com.alipay.antfarm.collectDailyFoodMaterial", "[{\"collectDailyFoodMaterialAmount\":" + dailyFoodMaterialAmount + ",\"requestType\":\"RPC\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"antfarmzuofanrw\",\"version\":\"unknown\"}]");
    }

    public static String queryFoodMaterialPack() {
        return ApplicationHook.requestString("com.alipay.antfarm.queryFoodMaterialPack", "[{\"requestType\":\"RPC\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"kitchen\"," + "\"version" + "\":\"unknown\"}]");
    }

    public static String collectDailyLimitedFoodMaterial(int dailyLimitedFoodMaterialAmount) {
        return ApplicationHook.requestString("com.alipay.antfarm.collectDailyLimitedFoodMaterial", "[{\"collectDailyLimitedFoodMaterialAmount\":" + dailyLimitedFoodMaterialAmount + ",\"requestType" + "\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"kitchen\",\"version\":\"unknown\"}]");
    }

    public static String farmFoodMaterialCollect() {
        return ApplicationHook.requestString("com.alipay.antorchard.farmFoodMaterialCollect", "[{\"collect\":true," + "\"requestType\":\"RPC\",\"sceneCode\":\"ORCHARD\",\"source\":\"VILLA\"," + "\"version\":\"unknown\"}]");
    }

    public static String cook(String userId) {
        return ApplicationHook.requestString("com.alipay.antfarm.cook", "[{\"requestType\":\"RPC\"," + "\"sceneCode" + "\":\"ANTFARM\",\"source\":\"antfarmzuofanrw\"," + "\"userId\":\"" + userId + "\",\"version" + "\":\"unknown\"}]");
    }

    /**
     * 使用美食喂鸡。
     * <p>厨房赛季菜必须带上 {@code cuisineType}（如 AI_KITCHEN）与 {@code resultLevel}（菜品评级，如 BAD）：
     * 服务端靠这两个字段定位赛季食谱，缺了它们一律回 U05「食谱未配置」。老菜谱传空串即可，参数与原先一致。
     */
    public static String useFarmFood(String cookbookId, String cuisineId, String cuisineType, String resultLevel) throws JSONException {
        JSONObject args = MyUtils.newJSONObject();
        args.put("cookbookId", cookbookId).put("cuisineId", cuisineId).put("requestType", "NORMAL")
                .put("sceneCode", "ANTFARM").put("source", "chInfo_ch_appcenter__chsub_9patch")
                .put("useCuisine", true).put("version", VERSION);
        if (cuisineType != null && !cuisineType.isEmpty()) args.put("cuisineType", cuisineType);
        if (resultLevel != null && !resultLevel.isEmpty()) args.put("resultLevel", resultLevel);
        return ApplicationHook.requestString("com.alipay.antfarm.useFarmFood", new JSONArray().put(args).toString());
    }

    public static String collectKitchenGarbage() {
        return ApplicationHook.requestString("com.alipay.antfarm.collectKitchenGarbage", "[{\"requestType\":\"RPC\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"VILLA\"," + "\"version" + "\":\"unknown\"}]");
    }

    /* 日常任务 */

    public static String queryTabVideoUrl() {
        return ApplicationHook.requestString("com.alipay.antfarm.queryTabVideoUrl", "[{\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String videoDeliverModule(String bizId) {
        return ApplicationHook.requestString("alipay.content.reading.life.deliver.module", "[{\"bizId\":\"" + bizId + "\",\"bizType\":\"CONTENT\",\"chInfo\":\"ch_antFarm\"," + "\"refer" + "\":\"antFarm\",\"timestamp\":\"" + System.currentTimeMillis() + "\"}]");
    }

    public static String videoTrigger(String bizId) {
        return ApplicationHook.requestString("alipay.content.reading.life.prize.trigger", "[{\"bizId\":\"" + bizId + "\",\"bizType\":\"CONTENT\",\"prizeFlowNum\":\"VIDEO_TASK\",\"prizeType\":\"farmFeed\"}]");
    }

    /* 惊喜礼包 */
    public static String drawLotteryPlus() {
        return ApplicationHook.requestString("com.alipay.antfarm.drawLotteryPlus", "[{\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5 \",\"version\":\"\"}]");
    }

    /* 小麦 */

    public static String acceptGift() {
        return ApplicationHook.requestString("com.alipay.antfarm.acceptGift", "[{\"ignoreLimit\":false," + "\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String visitFriend(String friendFarmId) {
        return ApplicationHook.requestString("com.alipay.antfarm.visitFriend", "[{\"friendFarmId\":\"" + friendFarmId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }

    /* 小鸡日记 */
    public static String queryChickenDiaryList() {
        return ApplicationHook.requestString("com.alipay.antfarm.queryChickenDiaryList", "[{\"requestType\":\"NORMAL" + "\",\"sceneCode\":\"DIARY\",\"source\":\"antfarm_icon\"}]");
    }

    public static String useFarmFood(JSONArray cuisineList) throws JSONException {
        if (cuisineList == null || cuisineList.length() == 0) return "";
        JSONObject args = MyUtils.newJSONObject();
        args.put("cuisineList", cuisineList).put("requestType", "NORMAL").put("sceneCode", "ANTFARM")
                .put("source", "chInfo_ch_appcenter__chsub_9patch").put("version", VERSION);
        return ApplicationHook.requestString("com.alipay.antfarm.useFarmFood", new JSONArray().put(args).toString());
    }

    public static String queryChickenDiaryList(String month) throws org.json.JSONException {
        org.json.JSONObject args = io.github.aw1y2z.sesame.util.MyUtils.newJSONObject().put("queryMonthStr", month)
                .put("requestType", "NORMAL").put("sceneCode", "DIARY").put("source", "antfarm_icon");
        return ApplicationHook.requestString("com.alipay.antfarm.queryChickenDiaryList", new org.json.JSONArray().put(args).toString());
    }

    public static String collectChickenDiary(String diaryId) throws org.json.JSONException {
        org.json.JSONObject args = io.github.aw1y2z.sesame.util.MyUtils.newJSONObject().put("diaryId", diaryId)
                .put("collectStatus", true).put("requestType", "NORMAL").put("sceneCode", "MOOD").put("source", "H5");
        return ApplicationHook.requestString("com.alipay.antfarm.collectChickenDiary", new org.json.JSONArray().put(args).toString());
    }

    public static String queryChickenDiary(String queryDayStr) {
        return ApplicationHook.requestString("com.alipay.antfarm.queryChickenDiary", "[{\"queryDayStr\":\"" + queryDayStr + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"DIARY\"," + "\"source\":\"antfarm_icon\"}]");
    }

    public static String diaryTietie(String diaryDate, String roleId) {
        return ApplicationHook.requestString("com.alipay.antfarm.diaryTietie", "[{\"diaryDate\":\"" + diaryDate + "\",\"requestType\":\"NORMAL\",\"roleId\":\"" + roleId + "\",\"sceneCode\":\"DIARY\"," + "\"source" + "\":\"antfarm_icon\"}]");
    }

    public static String visitAnimal() {
        return ApplicationHook.requestString("com.alipay.antfarm.visitAnimal", "[{\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String feedFriendAnimalVisit(String friendFarmId) {
        return ApplicationHook.requestString("com.alipay.antfarm.feedFriendAnimal", "[{\"friendFarmId\":\"" + friendFarmId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"visitChicken\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String visitAnimalSendPrize(String token) {
        return ApplicationHook.requestString("com.alipay.antfarm.visitAnimalSendPrize", "[{\"requestType\":\"NORMAL" + "\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"token\":\"" + token + "\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String getMallHome(String bizType) {
        return ApplicationHook.requestString("com.alipay.charitygamecenter.getMallHome", "[{\"bizType\":\"" + bizType + "\",\"pageSize\":10,\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"startIndex\":0}]");
    }

    public static String getMallItemDetail(String spuId) {
        return ApplicationHook.requestString("com.alipay.charitygamecenter.getMallItemDetail", "[{\"bizType\":\"ANTFARM_GAME_CENTER\",\"itemId\":\"" + spuId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]");
    }

    public static String buyMallItem(String spuId, String skuId) {
        return ApplicationHook.requestString("com.alipay.charitygamecenter.buyMallItem", "[{\"bizType\":\"ANTFARM_GAME_CENTER\",\"ignoreHoldLimit\":false,\"itemId\":\"" + spuId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"subItemId\":\"" + skuId + "\"}]");
    }

    /*抽抽乐*/
    public static String listFarmDrawTask(String taskSceneCode) {
        return ApplicationHook.requestString("com.alipay.antfarm.listFarmTask", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"signSceneCode\":\"\",\"source\":\"H5\",\"taskSceneCode\":\"" + taskSceneCode + "\",\"topTask\":\"\"}]");
    }

    public static String receiveFarmDrawTimesTaskAward(String taskId, String awardType, String taskSceneCode) {
        return ApplicationHook.requestString("com.alipay.antfarm.receiveFarmTaskAward", "[{\"awardType\":\"" + awardType + "\",\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"taskId\":\"" + taskId + "\",\"taskSceneCode\":\"" + taskSceneCode + "\"}]");
    }

    public static String queryDrawMachineActivity(String otherScenes, String scene) {
        return ApplicationHook.requestString("com.alipay.antfarm.queryDrawMachineActivity", "[{\"otherScenes\":[\"" + otherScenes + "\"],\"requestType\":\"RPC\",\"scene\":\"" + scene + "\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]");
    }

    public static String drawMachine(String scene) {
        return ApplicationHook.requestString("com.alipay.antfarm.drawMachine", "[{\"requestType\":\"RPC\",\"scene\":\"" + scene + "\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]");
    }

    /* 抽抽乐
    public static String enterDrawMachine() {
        return ApplicationHook.requestString("com.alipay.antfarm.enterDrawMachine", "[{\"requestType\":\"RPC\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"icon\"}]");
    }
    
    public static String queryDrawMachineActivity() {
        return ApplicationHook.requestString("com.alipay.antfarm.queryDrawMachineActivity", "[{\"otherScenes\":[\"dailyDrawMachine\"],\"requestType\":\"RPC\",\"scene\":\"ipDrawMachine\",\"sceneCode\":\"ANTFARM\",\"source\":\"antfarm_villa\"}]");
    }
    
    public static String drawPrize() {
        return ApplicationHook.requestString("com.alipay.antfarm.DrawPrize", "[{\"requestType\":\"RPC\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]");
    }
    
    //
    public static String drawMachine() {
        return ApplicationHook.requestString("com.alipay.antfarm.drawMachine", "[{\"requestType\":\"RPC\",\"scene\":\"ipDrawMachine\",\"sceneCode\":\"ANTFARM\",\"source\":\"antfarm_villa\"}]");
    }
    
    public static String listFarmDrawTimesTask() {
        return ApplicationHook.requestString("com.alipay.antfarm.listFarmTask", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"signSceneCode\":\"\",\"source\":\"H5\",\"taskSceneCode\":\"ANTFARM_DRAW_TIMES_TASK\",\"topTask\":\"\"}]");
    }
    
    public static String listFarmDrawActivityTimeTask() {
        return ApplicationHook.requestString("com.alipay.antfarm.listFarmTask", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"signSceneCode\":\"\",\"source\":\"H5\",\"taskSceneCode\":\"ANTFARM_IP_DRAW_TASK\",\"topTask\":\"\"}]");
    }
    
    //{\"awardType\":\"DRAW_TIMES\",\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"taskId\":\"" + taskId + "\",\"taskSceneCode\":\"ANTFARM_DRAW_TIMES_TASK\"}
    //{"awardType":"IP_DRAW_MACHINE_DRAW_TIMES","requestType":"RPC","sceneCode":"ANTFARM","source":"antfarm_villa","taskId":"IP_SIGN_FREE","taskSceneCode":"ANTFARM_IP_DRAW_TASK"}
    public static String receiveFarmDrawTimesTaskAward(String taskId, String awardType, String taskSceneCode) {
        return ApplicationHook.requestString("com.alipay.antfarm.receiveFarmTaskAward", "[{\"awardType\":\"" + awardType + "\",\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"taskId\":\"" + taskId + "\",\"taskSceneCode\":\"" + taskSceneCode + "\"}]");
    }
    */
    /** 「雇佣小鸡拿饲料」任务的服务端候选；和好友排行榜不是同一批，雇排行榜的好友不会推进该任务。 */
    public static String hireAnimalTaskList() throws JSONException {
        return ApplicationHook.requestString("com.alipay.antfarm.hireAnimalTaskList", new JSONArray().put(MyUtils.newJSONObject()
                .put("requestType", "NORMAL").put("sceneCode", "ANTFARMWORKSHOP").put("source", "H5")).toString());
    }

    /** 雇佣任务候选。不给好友发聊天卡片（sendCardChat），也就不申请双倍奖励。 */
    public static String hireAnimalFromTaskList(String friendUserId) throws JSONException {
        return ApplicationHook.requestString("com.alipay.antfarm.hireAnimal", new JSONArray().put(MyUtils.newJSONObject()
                .put("friendUserId", friendUserId).put("hireActionType", "HIRE_IN_FRIEND_FARM").put("isDoubleReward", false)
                .put("isFromHireTaskList", true).put("requestType", "NORMAL").put("sceneCode", "ANTFARMWORKSHOP")
                .put("sendCardChat", false).put("source", "H5")).toString());
    }

    public static String hireAnimal(String farmId, String animalId) {
        return ApplicationHook.requestString("com.alipay.antfarm.hireAnimal", "[{\"friendFarmId\":\"" + farmId + "\"," + "\"hireActionType\":\"HIRE_IN_FRIEND_FARM\",\"hireAnimalId\":\"" + animalId + "\",\"requestType" + "\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"sendCardChat\":false," + "\"source" + "\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String drawGameCenterAward() {
        return ApplicationHook.requestString("com.alipay.antfarm.drawGameCenterAward", "[{\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }
    /*
    public static String queryGameList() {
        return ApplicationHook.requestString("com.alipay.antfarm.queryGameList",
                "[{\"commonDegradeResult" + "\":{\"deviceLevel\":\"high\",\"resultReason\":0,\"resultType\":0},\"platform\":\"Android\"," + "\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }*/

    // 小鸡换装
    public static String listOrnaments() {
        return ApplicationHook.requestString("com.alipay.antfarm.listOrnaments", "[{\"pageNo\":\"1\"," + "\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"setsType\":\"ACHIEVEMENTSETS\"," + "\"source" + "\":\"H5\",\"subType\":\"sets\",\"type\":\"apparels\",\"version\":\"" + VERSION + "\"}]");
    }

    public static String saveOrnaments(String animalId, String farmId, String ornaments) {
        return ApplicationHook.requestString("com.alipay.antfarm.saveOrnaments", "[{\"animalId\":\"" + StringUtil.escapeJson(animalId) + "\",\"farmId\":\"" + StringUtil.escapeJson(farmId) + "\",\"ornaments\":\"" + StringUtil.escapeJson(ornaments) + "\",\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }

    // 亲密家庭
    public static String enterFamily() {
        String args = "[{\"fromAnn\":false,\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.enterFamily", args);
    }

    /**
     * 同步家庭状态
     *
     * @param groupId     家庭ID
     * @param operType    要同步的信息类型
     *                    INTIMACY_VALUE : 亲密度
     *                    FAMILY_INTERACT_ACTION : 进行的活动
     *                    ANIMAL_STATUS : 小鸡状态
     *                    SLEEP_INFO|ANIMAL_STATUS : 小鸡状态与睡眠信息
     * @param syncUserIds 要同步的用户ID
     * @return String
     */
    public static String syncFamilyStatus(String groupId, String operType, String syncUserIds) {
        // INTIMACY_VALUE
        // FAMILY_INTERACT_ACTION
        // SLEEP_INFO|ANIMAL_STATUS
        // ANIMAL_STATUS|SLEEP_INFO
        // ANIMAL_STATUS
        String args = "[{\"groupId\":\"" + groupId + "\",\"operType\":\"" + operType + "\",\"requestType\":\"NORMAL" + "\"," + "\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"syncUserIds\":[\"" + syncUserIds + "\"]}]";
        return ApplicationHook.requestString("com.alipay.antfarm.syncFamilyStatus", args);
    }

    public static String familyReceiveFarmTaskAward(String taskId) {
        String args = "[{\"awardType\":\"FAMILY_INTIMACY\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\",\"taskId\":\"" + taskId + "\",\"taskSceneCode\":\"ANTFARM_FAMILY_TASK\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.receiveFarmTaskAward", args);
    }

    public static String familyAwardList() {
        String args = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.familyAwardList", args);
    }

    public static String receiveFamilyAward(String rightId) {
        String args = "[{\"requestType\":\"NORMAL\",\"rightId\":\"" + rightId + "\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.receiveFamilyAward", args);
    }

    public static String familySleep(String groupId) {
        String args = "[{\"groupId\":\"" + groupId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\",\"spaceType\":\"ChickFamily\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.sleep", args);
    }

    public static String familyWakeUp() {
        String args = "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"aixinxiaowutojiating\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.wakeUp", args);
    }

    public static String familyEatTogether(String groupId, JSONArray cuisines, JSONArray EatTogetherUserIds) {
        String args = "[{\"cuisines\":" + cuisines + ",\"friendUserIds\":" + EatTogetherUserIds + ",\"groupId\":\"" + groupId + "\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"spaceType\":\"ChickFamily\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.familyEatTogether", args);
    }

    public static String familyTaskTips(JSONArray familyAnimalsExceptUser) {
        String args = "[{\"animals\":" + familyAnimalsExceptUser.toString() + ",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"taskSceneCode\":\"ANTFARM_FAMILY_TASK\",\"timeZoneId\":\"Asia/Shanghai\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.familyTaskTips", args);
    }

    /*
    public static String OpenAIPrivatePolicy() {
        String args = "[{\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.OpenAIPrivatePolicy", args);
    }*/
    public static String OpenAIPrivatePolicy() throws JSONException {
        JSONObject args = MyUtils.newJSONObject();
        args.put("privatePolicyIdList", new JSONArray().put("AI_CHICK_PRIVATE_POLICY"));
        args.put("requestType", "NORMAL");
        args.put("sceneCode", "ANTFARM");
        args.put("source", "H5");
        args.put("version", VERSION);
        String params = "[" + args + "]";
        return ApplicationHook.requestString("com.alipay.antfarm.OpenPrivatePolicy", params);
    }

    public static String deliverSubjectRecommend(JSONArray userIds) throws JSONException {
        JSONObject args = MyUtils.newJSONObject();
        args.put("friendUserIds", userIds);
        args.put("requestType", "NORMAL");
        args.put("sceneCode", "ChickFamily");
        args.put("source", "H5");
        String params = "[" + args + "]";
        return ApplicationHook.requestString("com.alipay.antfarm.deliverSubjectRecommend", params);
    }

    public static String deliverContentExpand(String ariverRpcTraceId, String eventId, String eventName, String memo, String resultCode, String sceneId, String sceneName, boolean success, JSONArray userIds) throws JSONException {
        JSONObject args = MyUtils.newJSONObject();
        args.put("ariverRpcTraceId", ariverRpcTraceId);
        args.put("eventId", eventId);
        args.put("eventName", eventName);
        args.put("friendUserIds", userIds);
        args.put("memo", memo);
        args.put("requestType", "NORMAL");
        args.put("resultCode", resultCode);
        args.put("sceneCode", "ANTFARM");
        args.put("sceneId", sceneId);
        args.put("sceneName", sceneName);
        args.put("source", "H5");
        args.put("success", success);
        String params = "[" + args + "]";
        return ApplicationHook.requestString("com.alipay.antfarm.DeliverContentExpand", params);
    }

    public static String QueryExpandContent(String deliverId) throws JSONException {
        JSONObject args = MyUtils.newJSONObject();
        args.put("deliverId", deliverId);
        args.put("requestType", "NORMAL");
        args.put("sceneCode", "ANTFARM");
        args.put("source", "H5");
        String params = "[" + args + "]";
        return ApplicationHook.requestString("com.alipay.antfarm.QueryExpandContent", params);
    }

    public static String deliverMsgSend(String groupId, JSONArray userIds, String content, String deliverId) throws JSONException {
        JSONObject args = MyUtils.newJSONObject();
        args.put("content", content);
        args.put("deliverId", deliverId);
        args.put("friendUserIds", userIds);
        args.put("groupId", groupId);
        args.put("mode", "AI");
        args.put("requestType", "NORMAL");
        args.put("sceneCode", "ANTFARM");
        args.put("source", "H5");
        args.put("spaceType", "ChickFamily");
        String params = "[" + args + "]";
        return ApplicationHook.requestString("com.alipay.antfarm.DeliverMsgSend", params);
    }

    /*
    public static String inviteFriendVisitFamily(JSONArray inviteList) {
        String args = "[{\"inviteList\":" + inviteList.toString() + ",\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.inviteFriendVisitFamily", args);
    }
    */
    public static String batchInviteP2P(String ownerGroupId, String inviteUID) throws JSONException {
        JSONObject args = MyUtils.newJSONObject().put("inviteP2PVOList", new JSONArray().put(MyUtils.newJSONObject().put("beInvitedUserId", inviteUID).put("bizTraceId", "")))
                .put("invitedBizExtendInfo", MyUtils.newJSONObject().put("familyId", ownerGroupId).put("inviteSceneCode", "ANTFARM_FAMILY_INVITE"))
                .put("linkParams", MyUtils.newJSONObject().put("groupId", ownerGroupId).put("inviteSceneCode", "ANTFARM_FAMILY_INVITE").put("inviteUserId", UserIdMap.getCurrentUid()).put("source", "familyInvite"))
                .put("requestType", "RPC").put("sceneCode", "ANTFARM_FAMILY_INVITE").put("source", "antfarm");
        return ApplicationHook.requestString("com.alipay.antiep.batchInviteP2P", new JSONArray().put(args).toString(), 1, 0);
    }

    public static String assignFamilyMember(String assignAction, String beAssignUser) throws JSONException {
        JSONObject args = MyUtils.newJSONObject().put("assignAction", assignAction).put("beAssignUser", beAssignUser)
                .put("requestType", "RPC").put("sceneCode", "ANTFARM").put("source", "H5");
        return ApplicationHook.requestString("com.alipay.antfarm.assignFamilyMember", new JSONArray().put(args).toString(), 1, 0);
    }

    public static String familyTreadMill() throws JSONException {
        return ApplicationHook.requestString("com.alipay.antfarm.familyTreadMill", new JSONArray().put(MyUtils.newJSONObject()
                .put("openSportsPolicy", true).put("requestType", "NORMAL").put("sceneCode", "ANTFARM").put("source", "H5").put("timeZoneId", "Asia/Shanghai")).toString());
    }

    public static String clickForGiftV2(String foodType, int giftIndex) {
        String args = "[{\"foodType\":\"" + foodType + "\",\"giftIndex\":" + giftIndex + ",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.clickForGiftV2", args);
    }

    /**
     * 查询物品列表（ip抽抽乐）
     *
     * @param activityId 活动ID（如图片中的 ipDrawMachine_260112）
     * @param pageSize   每页数量 * @param startIndex 起始索引
     * @return 返回结果JSON字符串
     */
    public static String getItemList(String activityId, int pageSize, int startIndex) {
        String data = "[{" + "\"activityId\":\"" + activityId + "\"," + "\"pageSize\":" + pageSize + "," + "\"requestType\":\"RPC\"," + "\"sceneCode\":\"ANTFARM_IP_DRAW_MALL\"," + "\"source\":\"antfarm.villa\"," + "\"startIndex\":" + startIndex + "}]";
        return ApplicationHook.requestString("com.alipay.antiep.itemList", data);
    }

    private static String generateRequestId() {
        long timestamp = System.currentTimeMillis();
        // 生成16位随机长整型数字（正数）
        long randomNum = (long) ((Math.random() * 9 + 1) * Math.pow(10, 15));
        return timestamp + "_" + randomNum;
    }

    /**
     * ip抽抽乐兑换装扮
     *
     * @param spuId      标准产品单元ID
     * @param skuId      库存保持单位ID
     * @param activityId 活动ID (例如: ipDrawMachine_260112)
     * @param sceneCode  场景代码 (例如: ANTFARM_IP_DRAW_MALL)
     * @param source     来源
     * @return 返回结果JSON字符串
     */
    public static String exchangeBenefit(String spuId, String skuId, String activityId, String sceneCode, String source) {
        String requestId = generateRequestId();
        try {
            JSONObject requestDataItem = MyUtils.newJSONObject();

            JSONObject context = MyUtils.newJSONObject();
            context.put("activityId", activityId);

            requestDataItem.put("context", context);
            requestDataItem.put("requestId", requestId);
            requestDataItem.put("requestType", "RPC");
            requestDataItem.put("sceneCode", sceneCode);
            requestDataItem.put("skuId", skuId);
            requestDataItem.put("source", source);
            requestDataItem.put("spuId", spuId);
            JSONArray requestData = new JSONArray().put(requestDataItem);

            return ApplicationHook.requestString("com.alipay.antcommonweal.exchange.h5.exchangeBenefit", requestData.toString());
        } catch (JSONException e) {
            Log.printStackTrace("exchangeBenefit Error", e);
            return "";
        }
    }

    /**
     * 领取蚂蚁庄园游戏中心奖励 (开宝箱)
     *
     * @param drawTimes 开启次数
     */
    public static String drawGameCenterAward(int drawTimes) {
        return ApplicationHook.requestString("com.alipay.antfarm.drawGameCenterAward", "[{" + "  \"drawTimes\": " + drawTimes + "," + "  \"requestType\": \"NORMAL\"," + "  \"sceneCode\": \"ANTFARM\"," + "  \"source\": \"H5\"," + "  \"version\": \"" + VERSION + "\"" + "}]");
    }

    /**
     * 查询排位赛入口信息
     * 返回 hasUnReceivedAward 表示是否有待领取的奖励
     */
    public static String queryCompetitionEntranceInfo() {
        return ApplicationHook.requestString("com.alipay.antfarm.queryCompetitionEntranceInfo", "[{" + "  \"requestType\": \"NORMAL\"," + "  \"sceneCode\": \"ANTFARM\"," + "  \"source\": \"H5\"," + "  \"version\": \"" + VERSION + "\"" + "}]");
    }

    /**
     * 进入排位赛排名页面（加入排位赛）
     */
    public static String enterDonationCompetitionRank() {
        return ApplicationHook.requestString("com.alipay.antfarm.enterDonationCompetitionRank", "[{" + "  \"requestType\": \"NORMAL\"," + "  \"sceneCode\": \"ANTFARM\"," + "  \"source\": \"H5\"," + "  \"version\": \"" + VERSION + "\"" + "}]");
    }

    /**
     * 设置排位赛配置（退出排位赛使用 action="EXIT"）
     */
    public static String setDonationCompetitionConf(String action) {
        return ApplicationHook.requestString("com.alipay.antfarm.setDonationCompetitionConf", "[{" + "  \"action\": \"" + action + "\"," + "  \"requestType\": \"NORMAL\"," + "  \"sceneCode\": \"ANTFARM\"," + "  \"source\": \"H5\"," + "  \"version\": \"" + VERSION + "\"" + "}]");
    }

    /**
     * 查询排位赛奖励列表页面
     */
    public static String enterCompetitionAwardPage() {
        return ApplicationHook.requestString("com.alipay.antfarm.enterCompetitionAwardPage", "[{" + "  \"requestType\": \"NORMAL\"," + "  \"sceneCode\": \"ANTFARM\"," + "  \"source\": \"H5\"," + "  \"version\": \"" + VERSION + "\"" + "}]");
    }

    /**
     * 查询爱心鸡结号(S2)竞赛任务列表，响应含 taskList。
     */
    public static String listCompetitionTask() {
        return ApplicationHook.requestString("com.alipay.antfarm.listCompetitionTask", "[{" + "  \"requestType\": \"NORMAL\"," + "  \"sceneCode\": \"ANTFARM\"," + "  \"source\": \"H5\"," + "  \"version\": \"" + VERSION + "\"" + "}]");
    }

    /**
     * 领取爱心鸡结号(S2)竞赛任务奖励（如轮次-500颗蛋任务）。
     * 注意：接口在 com.alipay.antieptask 包下，taskType 取任务项的 taskType 字段。
     */
    public static String receiveCompetitionTaskAward(String taskType, int awardCount) {
        String args1 = "[{\"awardCountForReceive\":" + awardCount + ",\"ignoreLimit\":true,\"requestType\":\"RPC\",\"sceneCode\":\"ANTFARM_PK_COMPETITION\",\"source\":\"antfarm\",\"taskType\":\"" + taskType + "\"}]";
        return ApplicationHook.requestString("com.alipay.antieptask.receiveTaskAwardantfarm", args1);
    }

    /**
     * 领取排位赛奖励
     */
    //{"requestType":"NORMAL","rightsId":"0501_16","sceneCode":"ANTFARM","source":"H5","version":"1.8.2302070202.46"}
    public static String receiveDonationLevelReward(String rightsId) {
        return ApplicationHook.requestString("com.alipay.antfarm.receiveDonationLevelReward", "[{" + "  \"requestType\": \"NORMAL\"," + "  \"rightsId\": \"" + rightsId + "\"," + "  \"sceneCode\": \"ANTFARM\"," + "  \"source\": \"H5\"," + "  \"version\": \"" + VERSION + "\"" + "}]");
    }

    public static String receiveDonationCompetitionProgressAward() {
        return ApplicationHook.requestString("com.alipay.antfarm.receiveDonationCompetitionProgressAward", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"" + "}]");
    }

    /**
     * 爱心鸡结号(S2赛季)领取动作。
     * 注：抓包中仅出现此唯一 S2 动作接口，真实「领取奖励」是否走它仍需点击领取的抓包确认。
     */
    public static String deliverChickTeam() {
        return ApplicationHook.requestString("com.alipay.antfarm.DeliverChickTeam", "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\",\"version\":\"" + VERSION + "\"}]");
    }


    /**
     * 查询游戏列表 (如：蚂蚁农场、庄园等)
     * 对应 methodName: com.alipay.charitygamecenter.queryGameList
     */
    public static String queryGameList() {
        // 按照你提供的 JSON 结构进行字符串拼接
        // 注意：requestData 是一个数组，内部包含一个对象
        String data = "[{" + "\"bizType\":\"ANTFARM\"," + "\"commonDegradeFilterRequest\":{" + "\"deviceLevel\":\"high\"," + "\"platform\":\"Android\"," + "\"unityDeviceLevel\":\"high\"" + "}," + "\"recentAppRecordList\":[]," + "\"requestType\":\"NORMAL\"," + "\"sceneCode\":\"ANTFARM\"," + "\"source\":\"H5\"," + "\"version\":\"" + VERSION + "\"" + "}]";

        return ApplicationHook.requestString("com.alipay.charitygamecenter.queryGameList", data);
    }

    /**
     * 查询最近的几份美食（家庭请客吃美食用）
     */
    public static String queryRecentFarmFood(int queryNum) {
        String args = "[{\"queryNum\": " + queryNum + ",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.queryRecentFarmFood", args);
    }

    /**
     * 邀请好友加入/访问家庭
     */
    public static String inviteFriendVisitFamily(JSONArray receiverUserId) {
        String args = "[{\"bizType\":\"FAMILY_SHARE\",\"receiverUserId\":" + receiverUserId + ",\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM\",\"source\":\"H5\"}]";
        return ApplicationHook.requestString("com.alipay.antfarm.inviteFriendVisitFamily", args);
    }

    /**
     * 装修金商城 - 分页查询家具列表
     */
    public static String getFitmentItemList(String activityId, int pageSize, String labelType, int startIndex) {
        try {
            JSONObject args = MyUtils.newJSONObject();
            args.put("activityId", activityId);
            if (labelType != null && !labelType.isEmpty()) {
                args.put("labelType", labelType);
            }
            args.put("pageSize", pageSize);
            args.put("requestType", "NORMAL");
            args.put("sceneCode", "ANTFARM_FITMENT_MALL");
            args.put("source", "antfarm");
            args.put("startIndex", startIndex);

            return ApplicationHook.requestString("com.alipay.antiep.itemList", "[" + args + "]");
        } catch (JSONException e) {
            Log.printStackTrace("getFitmentItemList Error", e);
            return "";
        }
    }

    /**
     * 兑换庄园家具（装修金商城，activityId 取自 enterFamily 返回的 decorationCoinActivityId）
     */
    public static String exchangeBenefit(String spuId, String skuId, String activityId) {
        String requestId = generateRequestId();
        try {
            JSONObject requestDataItem = MyUtils.newJSONObject();

            JSONObject context = MyUtils.newJSONObject();
            context.put("activityId", activityId);

            requestDataItem.put("context", context);
            requestDataItem.put("requestId", requestId);
            requestDataItem.put("requestType", "NORMAL");
            requestDataItem.put("sceneCode", "ANTFARM_FITMENT_MALL");
            requestDataItem.put("skuId", skuId);
            requestDataItem.put("source", "H5");
            requestDataItem.put("spuId", spuId);

            JSONArray requestData = new JSONArray().put(requestDataItem);
            return ApplicationHook.requestString("com.alipay.antcommonweal.exchange.h5.exchangeBenefit", requestData.toString());
        } catch (JSONException e) {
            Log.printStackTrace("exchangeBenefit Error", e);
            return "";
        }
    }
}
