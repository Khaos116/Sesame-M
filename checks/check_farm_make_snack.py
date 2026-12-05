"""Replay AntFarm.makeSnackForAwardSpace in isolation.

Scope: 饲料兑换面包 (com.alipay.antfarm.makeSnack). The switch defaults off and an off
switch sends nothing; a closed snack machine, a missing costFood, an unparsable stock or a
reward larger than the whole barn send no makeSnack; the count is the missing space rounded
up; feed reserved for one meal (180g) and for hiring (50g each) is never spent; a reply whose
snackCount or foodStock decrement disagrees with the request counts as a failure and stops
further attempts this run. No RPC, no Android.
"""
from pathlib import Path
import os
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method, SOURCE

FARM = "model/task/antFarm/AntFarm.java"
snack = method(FARM, "    private boolean makeSnackForAwardSpace(int requiredSpace)")
assert "snackMachineInfo" in snack and "costFood" in snack
# 必须用和 enterFarm() 相同的两参重载，单参重载的请求体不同，不确定带不带面包机信息
assert 'AntFarmRpcCall.enterFarm("", userId)' in snack
farm_src = (SOURCE / FARM).read_text(encoding="utf-8")
# 预留用量取生产常量，数值改了这里要跟着动，不在检查里重写一份
meal = farm_src.split("private static final int FEED_ONE_MEAL = ")[1].split(";")[0].strip()
hire = farm_src.split("private static final int HIRE_ONE_ANIMAL = ")[1].split(";")[0].strip()
assert meal == "180" and hire == "50", (meal, hire)

# 开关必须默认关闭，描述里写明预留与双重确认
assert 'new BooleanModelField("useFeedToMakeSnack", "饲料兑换面包", false)' in farm_src
# 本轮状态位每轮 run() 重置，否则活动开放后也不会再查
assert "snackMachineUnusableThisRun = false;" in farm_src
# 两个挂点：签到与饲料任务领奖，都是在"装不下"时才尝试
sign = method(FARM, "    private Boolean sign(JSONObject SignList)")
award = method(FARM, "    private Boolean receiveFarmTaskAward(JSONObject task)")
# 传的必须是奖励总量：缺口由方法内部按当前库存算，调用方再减一次剩余空间会减两次，
# 仓里还有空位时会算出负缺口、不兑换就直接返回 true，然后撑破饲料仓。
assert "makeSnackForAwardSpace(awardCount)" in sign
assert "makeSnackForAwardSpace(awardCount)" in award
assert "foodStockLimit - foodStock))" not in sign and "foodStockLimit - foodStock))" not in award
# 惊喜礼包的饲料奖励同样接入
gift = method(FARM, "    private void drawLotteryPlus(JSONObject lotteryPlusInfo)")
assert "makeSnackForAwardSpace(awardCount)" in gift
# 领到饲料必须同步内存库存，否则本轮后面的领奖按偏小的 foodStock 误判仓里还有空位
assert "add2FoodStock(awardCount);" in gift
# RPC 协议固定
rpc = (SOURCE / "model/task/antFarm/AntFarmRpcCall.java").read_text(encoding="utf-8")
assert "com.alipay.antfarm.makeSnack" in rpc
assert '\\"count\\":" + count + ",\\"requestType\\":\\"NORMAL\\",\\"sceneCode\\":\\"ANTFARM\\",\\"source\\":\\"H5\\"' in rpc

cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/org.json/json"
jars = list(cache.glob("*/*/json-*.jar"))
if not jars:
    raise SystemExit("org.json jar missing in Gradle cache; run the project's Gradle build first")
json_jar = sorted(jars)[-1]

code = r"""
import java.util.*;
import org.json.*;

class TaskCancelledException extends RuntimeException {}
class Log {
    static final List<String> records = new ArrayList<>();
    static void record(String line) { records.add(line); }
    static void farm(String line) { records.add(line); }
    static void err(String tag, String what, Throwable t) { throw new AssertionError(what, t); }
    static boolean saw(String part) { for (String l : records) if (l.contains(part)) return true; return false; }
}
class MyUtils {
    static JSONObject newJSONObject(String raw) {
        if (raw == null) return new JSONObject();
        try { return new JSONObject(raw); } catch (Exception e) { return new JSONObject(); }
    }
}
class MessageUtil {
    static boolean checkMemo(String tag, JSONObject jo) { return jo != null && jo.optBoolean("success"); }
}
class UserIdMap { static String uid = "2088self"; static String getCurrentUid() { return uid; } }
class MyUtilsHolder {}

public class FarmMakeSnackCheck {
    static final String TAG = "check";

    // ---- 被测方法用到的宿主状态 ----
    int foodStock, foodStockLimit;
    boolean snackMachineUnusableThisRun = false;

    static class Bool {
        boolean v;
        Bool(boolean v) { this.v = v; }
        boolean getValue() { return v; }
    }
    static class Choice {
        int v;
        Choice(int v) { this.v = v; }
        int getValue() { return v; }
    }
    interface HireAnimalType { int NONE = 0, HIRE = 1; }
    Bool useFeedToMakeSnack = new Bool(true);
    Bool feedAnimal = new Bool(false);
    Choice hireAnimalType = new Choice(HireAnimalType.NONE);

    // ---- 伪造的 RPC ----
    static String homeReply, snackReply;
    static int snackCalls, requestedCount;
    static class AntFarmRpcCall {
        static String enterFarm(String farmId, String userId) { return homeReply; }
        static String makeSnack(int count) { snackCalls++; requestedCount = count; return snackReply; }
    }

    static final int FEED_ONE_MEAL = @@MEAL@@;
    static final int HIRE_ONE_ANIMAL = @@HIRE@@;

@@SNACK@@

    static String home(boolean enabled, int costFood, int stock, int limit, Integer animals) {
        JSONObject machine = new JSONObject();
        machine.put("enabled", enabled);
        if (costFood >= 0) machine.put("costFood", costFood);
        JSONObject farm = new JSONObject();
        if (stock >= 0) farm.put("foodStock", stock);
        if (limit >= 0) farm.put("foodStockLimit", limit);
        if (animals != null) {
            JSONArray list = new JSONArray();
            for (int i = 0; i < animals; i++) list.put(new JSONObject());
            farm.put("subFarmVO", new JSONObject().put("animals", list));
        }
        return new JSONObject().put("success", true)
                .put("dynamicGlobalConfig", new JSONObject().put("snackMachineInfo", machine))
                .put("farmVO", farm).toString();
    }

    static String snack(int count, int foodStock) {
        return new JSONObject().put("success", true).put("snackCount", count)
                .put("snackName", "全麦面包").put("foodStock", foodStock).toString();
    }

    static FarmMakeSnackCheck fresh(int stock, int limit) {
        FarmMakeSnackCheck c = new FarmMakeSnackCheck();
        c.foodStock = stock;
        c.foodStockLimit = limit;
        snackCalls = 0;
        requestedCount = -1;
        Log.records.clear();
        return c;
    }

    public static void main(String[] args) {
        // 1) 开关关着：一个请求都不发
        FarmMakeSnackCheck off = fresh(1800, 1800);
        off.useFeedToMakeSnack = new Bool(false);
        homeReply = home(true, 90, 1800, 1800, 0);
        snackReply = snack(1, 1710);
        assert !off.makeSnackForAwardSpace(90);
        assert snackCalls == 0;

        // 2) 活动未开放：不兑换，且本轮不再尝试
        FarmMakeSnackCheck closed = fresh(1800, 1800);
        homeReply = home(false, 90, 1800, 1800, 0);
        assert !closed.makeSnackForAwardSpace(90);
        assert snackCalls == 0 && closed.snackMachineUnusableThisRun;
        assert Log.saw("面包机活动未开放");
        homeReply = home(true, 90, 1800, 1800, 0);
        assert !closed.makeSnackForAwardSpace(90) : "本轮标记后不该再查";
        assert snackCalls == 0;

        // 3) 正常兑换：缺 90g、单份 90g => 1 份；预留为 0
        FarmMakeSnackCheck ok = fresh(1800, 1800);
        homeReply = home(true, 90, 1800, 1800, 3);
        snackReply = snack(1, 1710);
        assert ok.makeSnackForAwardSpace(90);
        assert snackCalls == 1 && requestedCount == 1;
        assert ok.foodStock == 1710;
        assert Log.saw("饲料兑换面包") && Log.saw("全麦面包");

        // 4) 份数向上取整：缺 100g、单份 90g => 2 份
        FarmMakeSnackCheck ceil = fresh(1800, 1800);
        homeReply = home(true, 90, 1800, 1800, 3);
        snackReply = snack(2, 1620);
        assert ceil.makeSnackForAwardSpace(100);
        assert requestedCount == 2 && ceil.foodStock == 1620;

        // 5) 已经够空间：直接通过，不发兑换请求
        FarmMakeSnackCheck room = fresh(1000, 1800);
        homeReply = home(true, 90, 1000, 1800, 3);
        assert room.makeSnackForAwardSpace(90);
        assert snackCalls == 0;

        // 6) 预留投喂 180g + 雇佣 2 只 100g：库存 1800、要腾 1620g 时不够，不兑换
        FarmMakeSnackCheck reserve = fresh(1800, 1800);
        reserve.feedAnimal = new Bool(true);
        reserve.hireAnimalType = new Choice(HireAnimalType.HIRE);
        homeReply = home(true, 90, 1800, 1800, 1);
        snackReply = snack(18, 180);
        assert !reserve.makeSnackForAwardSpace(1620);
        assert snackCalls == 0;
        assert Log.saw("需保留[280g]");

        // 7) 同样的预留，腾 1440g 刚好可行：16 份 1440g <= 1800-280
        FarmMakeSnackCheck fit = fresh(1800, 1800);
        fit.feedAnimal = new Bool(true);
        fit.hireAnimalType = new Choice(HireAnimalType.HIRE);
        homeReply = home(true, 90, 1800, 1800, 1);
        snackReply = snack(16, 360);
        assert fit.makeSnackForAwardSpace(1440);
        assert requestedCount == 16 && fit.foodStock == 360;

        // 8) 回包没给小鸡列表：按还能雇满 3 只保守预留 150g
        FarmMakeSnackCheck noList = fresh(1800, 1800);
        noList.hireAnimalType = new Choice(HireAnimalType.HIRE);
        homeReply = home(true, 90, 1800, 1800, null);
        snackReply = snack(19, 90);
        assert !noList.makeSnackForAwardSpace(1710);
        assert snackCalls == 0 && Log.saw("需保留[150g]");

        // 9) 需要的空间超过饲料仓上限：不可能腾出
        FarmMakeSnackCheck tooBig = fresh(1800, 1800);
        homeReply = home(true, 90, 1800, 1800, 3);
        assert !tooBig.makeSnackForAwardSpace(2000);
        assert snackCalls == 0 && Log.saw("超过饲料仓上限");

        // 10) 回包份数不符：当失败，库存不更新，本轮停止
        FarmMakeSnackCheck wrongCount = fresh(1800, 1800);
        homeReply = home(true, 90, 1800, 1800, 3);
        snackReply = snack(0, 1710);
        assert !wrongCount.makeSnackForAwardSpace(90);
        assert wrongCount.foodStock == 1800 && wrongCount.snackMachineUnusableThisRun;
        assert Log.saw("结果未确认");

        // 11) 回包饲料扣减不符：同样当失败
        FarmMakeSnackCheck wrongStock = fresh(1800, 1800);
        homeReply = home(true, 90, 1800, 1800, 3);
        snackReply = snack(1, 1800);
        assert !wrongStock.makeSnackForAwardSpace(90);
        assert wrongStock.foodStock == 1800 && wrongStock.snackMachineUnusableThisRun;

        // 12) 兑换请求本身失败（success=false）：不更新库存，本轮停止
        FarmMakeSnackCheck rejected = fresh(1800, 1800);
        homeReply = home(true, 90, 1800, 1800, 3);
        snackReply = new JSONObject().put("success", false).put("memo", "系统繁忙").toString();
        assert !rejected.makeSnackForAwardSpace(90);
        assert rejected.foodStock == 1800 && rejected.snackMachineUnusableThisRun;

        // 13) 单份用量无效：不发兑换请求
        FarmMakeSnackCheck noCost = fresh(1800, 1800);
        homeReply = home(true, 0, 1800, 1800, 3);
        assert !noCost.makeSnackForAwardSpace(90);
        assert snackCalls == 0 && Log.saw("单份饲料用量");

        // 14) 库存回查无效：不发兑换请求，也不把本轮标记成不可用（下一次领奖还能再试）
        FarmMakeSnackCheck noStock = fresh(1800, 1800);
        homeReply = home(true, 90, -1, 1800, 3);
        assert !noStock.makeSnackForAwardSpace(90);
        assert snackCalls == 0 && !noStock.snackMachineUnusableThisRun;
        assert Log.saw("库存回查");

        // 15) 查询庄园失败：不兑换
        FarmMakeSnackCheck homeFail = fresh(1800, 1800);
        homeReply = new JSONObject().put("success", false).toString();
        assert !homeFail.makeSnackForAwardSpace(90);
        assert snackCalls == 0 && homeFail.snackMachineUnusableThisRun;

        // 16) 仓里还有空位：传入的是奖励总量，缺口由方法自己算
        // 上限 1800、库存 1700（空余 100）、待领 180 => 缺 80，单份 90 => 1 份
        FarmMakeSnackCheck partial = fresh(1700, 1800);
        homeReply = home(true, 90, 1700, 1800, 3);
        snackReply = snack(1, 1610);
        assert partial.makeSnackForAwardSpace(180);
        assert snackCalls == 1 && requestedCount == 1;
        assert partial.foodStock == 1610 && 1800 - 1610 >= 180;

        // 17) 兑换 1 份仍不够放下整份奖励：必须返回 false，不能让调用方去领奖撑破饲料仓
        // 上限 1800、库存 1750（空余 50）、待领 180 => 缺 130，单份 90 => 2 份；
        // 若内部把参数当缺口算，只会兑 1 份（空余 140 < 180）却返回 true
        FarmMakeSnackCheck notEnough = fresh(1750, 1800);
        homeReply = home(true, 90, 1750, 1800, 3);
        snackReply = snack(1, 1660);
        assert !notEnough.makeSnackForAwardSpace(180) : "兑换后空间仍不足必须返回 false";
        assert requestedCount == 2 : "缺 130g、单份 90g 应兑换 2 份，实际=" + requestedCount;

        // 18) 同样的库存，回包按 2 份如实返回：腾出 180g，通过
        FarmMakeSnackCheck twoParts = fresh(1750, 1800);
        homeReply = home(true, 90, 1750, 1800, 3);
        snackReply = snack(2, 1570);
        assert twoParts.makeSnackForAwardSpace(180);
        assert requestedCount == 2 && twoParts.foodStock == 1570;

        System.out.println("PASS farm make snack: off switch and closed machine send nothing, "
                + "count rounds up, feed for one meal and hiring is reserved, "
                + "unconfirmed snack count or food decrement counts as failure");
    }
}
"""

code = code.replace("@@SNACK@@", snack).replace("@@MEAL@@", meal).replace("@@HIRE@@", hire)
# 生产体里带了同名常量声明（method() 只切方法，不含字段），桩里已声明，无需去重

with tempfile.TemporaryDirectory(prefix="sesame-snack-") as directory:
    path = Path(directory)
    source = path / "FarmMakeSnackCheck.java"
    source.write_text(code, encoding="utf-8")
    env = dict(os.environ, JAVA_TOOL_OPTIONS="-Xms16m -Xmx192m")
    subprocess.run(["javac", "-encoding", "UTF-8", "-cp", str(json_jar), "-d", directory, str(source)],
                   check=True, env=env)
    subprocess.run(["java", "-ea", "-cp", directory + os.pathsep + str(json_jar), "FarmMakeSnackCheck"],
                   check=True, env=env)
