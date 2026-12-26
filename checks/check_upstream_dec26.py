"""Production replays for the 2026-12-26 upstream selection: ocean quiz match, rescue-quota wait, medical energy daily, mall refresh."""
from pathlib import Path
import os, subprocess, sys, tempfile
sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method, SOURCE

code = r'''
import java.util.*;import org.json.*;
public class Dec26Check {
 static final String TAG="t",SLJYD_FLAG="sljyd",SLJYD_WAIT_FLAG="wait";
 static class TaskCancelledException extends RuntimeException {}
 static class Log {static void err(String t,String s,Throwable e){throw new AssertionError(s,e);}static void forest(String s){}}
 static class MyUtils {static JSONObject newJSONObject(){return new JSONObject();}static JSONObject newJSONObject(String s){try{return new JSONObject(s);}catch(Exception e){return new JSONObject();}}}
 static class TimeUtil {static long slept;static void sleep(long ms){slept+=ms;}}
 static class Status {static Set<String> flags=new HashSet<>();static boolean hasFlagToday(String s){return flags.contains(s);}static void flagToday(String s){flags.add(s);}}
 static class MessageUtil {static boolean checkResultCode(String t,JSONObject j){return "SUCCESS".equals(j.optString("resultCode"));}static boolean checkSuccess(String t,JSONObject j){return j.optBoolean("success");}}
 static class UserIdMap {static String getMaskName(String s){return s;}static String getCurrentUid(){return "self";}}
 static class Host {Host giveEnergyRainList=this,energyHelper=this;Set<String> getValue(){return Set.of();}void finishEnergyRainFlow(){}}
 static int queries,remain,harvests;static boolean harvestOk,report,cancel;static String details;
 static class AntForestRpcCall {static String queryEnergyRainHome(){queries++;return "{resultCode:'SUCCESS',canPlayToday:false}";}static String queryEnergyRainCanGrantList(){return "{}";}static String grantEnergyRainChance(String s){return "{}";}
  static String queryForestEnergy(String s){queries++;return "{resultCode:'SUCCESS',data:{response:{energyGeneratedList:[1]"+(remain<0?remain==-1?"":",remainBubble:null":",remainBubble:"+remain)+"}}}";}}
 static class Rain {Host host=new Host();int drainEnergyRainQuota(){return 0;}
  void checkAndDoEndGameTask(){Status.flagToday(SLJYD_FLAG);if(report)Status.flagToday(SLJYD_WAIT_FLAG);}
  @@RAIN@@
 }
 static class Medical {JSONArray produceForestEnergy(String s){return new JSONArray().put(1);}Boolean harvestForestEnergy(String s,JSONArray a){harvests++;return harvestOk;}
  @@MEDICAL@@
 }
 static class GameCenterMallItemMap {static Map<String,String> m=new HashMap<>();static void add(String a,String b){m.put(a,b);}static void save(String u){}}
 static class AntFarmRpcCall {static String getMallItemDetail(String s){if(cancel)throw new TaskCancelledException();assert s.equals("SPU");return details;}}
 enum ItemStatus {REACH_LIMIT,REACH_USER_HOLD_LIMIT,NO_ENOUGH_POINT;String nickName(){return name();}}
 static class AntFarm {static class ItemStatus {static Dec26Check.ItemStatus REACH_LIMIT=Dec26Check.ItemStatus.REACH_LIMIT;static Dec26Check.ItemStatus valueOf(String s){return Dec26Check.ItemStatus.valueOf(s);}}}
 static class Mall {Map<String,JSONObject> skuInfo=new HashMap<>();int buys;void getAllSkuInfo(){}
  Boolean BuyMallItem(String a,String b,String c){buys++;return false;}
  @@SKU@@
  @@BUY@@
 }
 @@OCEAN@@
 static void rain(boolean done,boolean waiting,boolean willReport,int expected){Status.flags.clear();if(done)Status.flagToday(SLJYD_FLAG);if(waiting)Status.flagToday(SLJYD_WAIT_FLAG);report=willReport;queries=0;TimeUtil.slept=0;
  new Rain().energyRain();assert queries==expected:queries+" expected "+expected;assert expected>1||TimeUtil.slept<1000:"idle wait without pending quota";}
 public static void main(String[] args)throws Exception{
  assert isOceanAnswerTask("x","每日任务：答题学海洋知识","")&&isOceanAnswerTask("ANTOCEAN_DATI_PINTU_2","新文案","")&&isOceanAnswerTask("x","新文案","https://r?a=ANTOCEAN_DATI_PINTU")&&!isOceanAnswerTask("DAOLIU_GUGONG","随机任务：逛一逛","");
  rain(true,false,false,1);rain(false,false,false,1);rain(false,false,true,4);rain(true,true,false,4);
  Medical m=new Medical();Status.flags.clear();queries=harvests=0;remain=2;harvestOk=true;m.queryForestEnergy("FEEDS");m.queryForestEnergy("FEEDS");
  assert queries==1&&harvests==3:"completed scene must not be queried again";m.queryForestEnergy("BILL");assert queries==2:"scenes are independent";
  for(int r:new int[]{2,0,-1,-2}){Status.flags.clear();remain=r;harvestOk=r<0;m.queryForestEnergy("FEEDS");assert Status.flags.isEmpty():"failed or incomplete round must stay retryable";}
  Mall mall=new Mall();mall.skuInfo.put("K",new JSONObject("{skuId:'K',spuId:'SPU',skuName:'n',itemStatusList:[]}"));
  details="{success:true,mallItemDetail:{mallSubItemDetailList:[{skuId:'K',skuName:'n',itemStatusList:['REACH_LIMIT']}]}}";
  assert !mall.BuyMallItem("K")&&!mall.BuyMallItem("K")&&mall.buys==1:"failed purchase must refresh sku state";assert Status.hasFlagToday("farm::buyLimit::K");
  cancel=true;mall.skuInfo.put("K",new JSONObject("{skuId:'K',spuId:'SPU',itemStatusList:[]}"));
  try{mall.BuyMallItem("K");throw new AssertionError("mall refresh swallowed cancellation");}catch(TaskCancelledException expected){}
  System.out.println("PASS ocean quiz match, no idle rain wait, medical energy once per completed day, mall state refresh");
 }
}
'''.replace("static void forest(String s){}}", "static void forest(String s){}static void record(String s){}}")
farm = "model/task/antFarm/AntFarm.java"
for key, value in {
    "RAIN": method("model/task/antForest/AntForestGame.java", "    void energyRain("),
    "MEDICAL": method("model/task/antForest/AntForestEnergy.java", "    void queryForestEnergy("),
    "SKU": method(farm, "    private boolean getSkuInfoByItemInfoVO("),
    "BUY": method(farm, "    private Boolean BuyMallItem(String skuId)"),
    "OCEAN": method("model/task/antOcean/AntOcean.java", "    private static boolean isOceanAnswerTask("),
}.items():
    code = code.replace("@@" + key + "@@", value)
for signature in ("private void gameCenterBuyMallItem()", "private JSONArray getGameCenterMallItemList(", "private boolean getAllSkuInfo()",
                  "public static Boolean BuyMallItem(String spuId, String skuId, String skuName)", "private static Boolean BuyMallItem(String spuId, String skuId)"):
    assert "instanceof TaskCancelledException) throw" in method(farm, "    " + signature), signature
assert "Status.flagToday(SLJYD_WAIT_FLAG)" in method("model/task/antForest/AntForestGame.java", "    public static void checkAndDoEndGameTask(")
# 明确不接入：小游戏厂商动作伪造上报、授权码落盘
for absent in ("util/GameVendorReporter.java", "hook/AuthCodeBridge.java", "model/task/antMember/BaseAntMember.java"):
    assert not (SOURCE / absent).exists(), absent

cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/org.json/json"
jar = next(p for p in cache.glob("*/*/json-*.jar") if not p.name.endswith(("-sources.jar", "-javadoc.jar")))
with tempfile.TemporaryDirectory(prefix="sesame-dec26-") as tmp:
    source = Path(tmp) / "Dec26Check.java"
    source.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-J-Duser.language=en", "-encoding", "UTF-8", "-cp", str(jar), "-d", tmp, str(source)], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp + os.pathsep + str(jar), "Dec26Check"], check=True, timeout=60)
