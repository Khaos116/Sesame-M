"""Replay the production 小鸡乐园兑奖 loop (AntFarm.gameCenterBuyMallItem) in isolation.

Scope: the per-SKU daily cap. 加饭卡 is capped at 5 exchanges a day no matter what the
config says (背包只放得下 5 张), other SKUs keep the configured count, a name that cannot be
resolved is not capped, and the cap is read from the server's skuName with the local
name map as fallback. No RPC, no Android.
"""
from pathlib import Path
import os
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method

FARM = "model/task/antFarm/AntFarm.java"
loop = method(FARM, "private void gameCenterBuyMallItem()")
sku_name = method(FARM, "private String skuName(String skuId)")
sku_limit = method(FARM, "private int skuDailyLimit(String skuId)")
assert "BIG_EATER_DAILY_LIMIT" in sku_limit and "BIG_EATER_NAME" in sku_limit

cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/org.json/json"
jars = list(cache.glob("*/*/json-*.jar"))
if not jars:
    raise SystemExit("org.json jar missing in Gradle cache; run the project's Gradle build first")
json_jar = sorted(jars)[-1]

code = r'''
import java.util.*;
import org.json.*;

class Log {
    static final List<String> records = new ArrayList<>();
    static void record(String line) { records.add(line); }
    static void err(String tag, String what, Throwable t) { throw new AssertionError(what, t); }
}
class TimeUtil { static void sleep(int ms) {} }
class Status {
    static final Map<String, Integer> bought = new HashMap<>();
    static boolean hasFlagToday(String flag) { return false; }
    static void flagToday(String flag) {}
    static int count(String skuId) { return bought.getOrDefault(skuId, 0); }
    static boolean canGameCenterBuyMallItemToday(String skuId, int count) { return count(skuId) < count; }
}
class GameCenterMallItemMap {
    static final Map<String, String> map = new HashMap<>();
    static Map<String, String> getMap() { return map; }
}

public class MallLimitCheck { static class TaskCancelledException extends RuntimeException {}
    static final int BIG_EATER_DAILY_LIMIT_PROBE = 5;
    Map<String, Integer> configured = new LinkedHashMap<>();
    Map<String, JSONObject> skuInfo = new HashMap<>();

    class Field { Map<String, Integer> getValue() { return configured; } }
    Field gameCenterBuyMallItemList = new Field();

    void queryOptionalPlay() {}
    boolean getAllSkuInfo() { return true; }
    static final String TAG = "AntFarm";

    Boolean BuyMallItem(String skuId) {
        Status.bought.merge(skuId, 1, Integer::sum);
        return true;
    }

@@LOOP@@

@@SKU_NAME@@

@@SKU_LIMIT@@

    static final int BIG_EATER_DAILY_LIMIT = @@LIMIT@@;
    static final String BIG_EATER_NAME = "@@NAME@@";

    static JSONObject sku(String name) throws Exception {
        return new JSONObject().put("skuName", name);
    }

    public static void main(String[] args) throws Exception {
        // 服务端回包里有名字：加饭卡按上限 5 次收敛，配置的 40 次不生效
        MallLimitCheck check = new MallLimitCheck();
        check.skuInfo.put("SKU1", sku("小鸡加饭卡"));
        check.skuInfo.put("SKU2", sku("小鸡饲料"));
        check.configured.put("SKU1", 40);
        check.configured.put("SKU2", 7);
        check.gameCenterBuyMallItem();
        assert Status.count("SKU1") == 5 : Status.count("SKU1");
        assert Status.count("SKU2") == 7 : Status.count("SKU2");
        assert Log.records.stream().anyMatch(line -> line.contains("加饭卡") && line.contains("每日上限5次"));

        // 配置本来就不超上限：原样执行，不打提示
        Status.bought.clear(); Log.records.clear();
        check = new MallLimitCheck();
        check.skuInfo.put("SKU1", sku("小鸡加饭卡"));
        check.configured.put("SKU1", 3);
        check.gameCenterBuyMallItem();
        assert Status.count("SKU1") == 3 && Log.records.isEmpty();

        // 本轮没拉到商品详情：退回本地名称映射，仍然限到 5 次
        Status.bought.clear(); Log.records.clear();
        check = new MallLimitCheck();
        GameCenterMallItemMap.map.put("SKU1", "加饭卡");
        check.configured.put("SKU1", 9);
        check.gameCenterBuyMallItem();
        assert Status.count("SKU1") == 5 : Status.count("SKU1");

        // 名字完全查不到：不设限，避免误伤其它商品
        Status.bought.clear(); Log.records.clear(); GameCenterMallItemMap.map.clear();
        check = new MallLimitCheck();
        check.configured.put("SKU3", 9);
        check.gameCenterBuyMallItem();
        assert Status.count("SKU3") == 9 : Status.count("SKU3");

        // 次数为 0 或负数仍然跳过（勾选但未设次数的旧行为不变）
        Status.bought.clear();
        check = new MallLimitCheck();
        check.configured.put("SKU1", 0);
        check.configured.put("SKU2", -1);
        check.skuInfo.put("SKU1", sku("小鸡加饭卡"));
        check.gameCenterBuyMallItem();
        assert Status.count("SKU1") == 0 && Status.count("SKU2") == 0;

        System.out.println("PASS farm mall limit: 加饭卡 capped at 5/day from server or cached name, "
                + "other SKUs keep the configured count, unknown names uncapped");
    }
}
'''

farm_text = (Path(__file__).resolve().parent.parent
             / "app/src/main/java/io/github/aw1y2z/sesame/model/task/antFarm/AntFarm.java").read_text(encoding="utf-8")
limit = farm_text.split("private static final int BIG_EATER_DAILY_LIMIT = ")[1].split(";")[0].strip()
assert limit == "5", limit

name = farm_text.split('private static final String BIG_EATER_NAME = "')[1].split('"')[0]
assert name == "加饭卡", name

# 配置页滑块的上限必须跟业务上限同源，否则「加饭卡最多 5 次」只在执行时成立，
# 页面上还是 0..100 的长量程，停在 2 都很难。
root = Path(__file__).resolve().parent.parent
field = (root / "app/src/main/java/io/github/aw1y2z/sesame/data/modelFieldExt/SelectAndCountModelField.java").read_text(encoding="utf-8")
assert "public float maxForName(" in field
assert "return valueRangeMax;" in field, "未命中关键字的选项必须回落到字段上限"
assert ".limitByName(BIG_EATER_NAME, BIG_EATER_DAILY_LIMIT)" in farm_text
editor = (root / "app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixSelectionEditActivity.kt").read_text(encoding="utf-8")
assert "f?.maxForName(opt.name) ?: 100f" in editor, "滑块上限必须按选项取"
assert "valueRange = optMin..optMax" in editor
assert "coerceIn(optMin, optMax)" in editor, "已存的超限值必须按上限显示"

for placeholder, body in (("@@LOOP@@", loop), ("@@SKU_NAME@@", sku_name),
                          ("@@SKU_LIMIT@@", sku_limit), ("@@LIMIT@@", limit), ("@@NAME@@", name)):
    code = code.replace(placeholder, body)
# 隔离桩是静态类，生产体里的实例调用保持原样即可；仅去掉 private static 常量的重复声明。
code = code.replace("    private static final int BIG_EATER_DAILY_LIMIT = 5;\n", "")
code = code.replace('    private static final String BIG_EATER_NAME = "%s";\n' % name, "")

with tempfile.TemporaryDirectory(prefix="sesame-mall-") as directory:
    path = Path(directory)
    source = path / "MallLimitCheck.java"
    source.write_text(code, encoding="utf-8")
    env = dict(os.environ, JAVA_TOOL_OPTIONS="-Xms16m -Xmx192m")
    subprocess.run(["javac", "-encoding", "UTF-8", "-cp", str(json_jar), "-d", directory, str(source)],
                   check=True, env=env)
    subprocess.run(["java", "-ea", "-cp", directory + os.pathsep + str(json_jar), "MallLimitCheck"],
                   check=True, env=env)
