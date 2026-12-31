"""Production replays for the 2026-12-31 upstream selection: 1V1 opponent swap / AI-only quiz, dodo reveal energy, family before special food."""
from pathlib import Path
import os, subprocess, sys, tempfile
sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method, SOURCE

PVP, FARM = "model/task/antForest/AntForestPvp.java", "model/task/antFarm/AntFarm.java"
code = r"""
import java.util.*;import java.util.regex.*;import org.json.*;
public class Dec31Check {
 static final String TAG="t";static final Pattern ENERGY_PRIZE=Pattern.compile("(\\d+)g能量");
 static class TaskCancelledException extends RuntimeException {}
 static class Log {static void err(String t,String s,Throwable e){throw new AssertionError(s,e);}static void forest(String s){}static void record(String s){}}
 static class MyUtils {static int hour=21;static Calendar getInstance(){Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,hour);return c;}
  static JSONObject newJSONObject(String s){try{return new JSONObject(s);}catch(Exception e){return new JSONObject();}}}
 static class TimeUtil {static boolean cancel;static void sleep(long ms){if(cancel)throw new TaskCancelledException();}}
 static class Status {static Set<String> flags=new HashSet<>();static boolean hasFlagToday(String s){return flags.contains(s);}static void flagToday(String s){flags.add(s);}static Map<String,Integer> ints=new HashMap<>();static int getIntFlagToday(String s){return ints.getOrDefault(s,0);}static void setIntFlagToday(String s,int n){ints.put(s,n);}static void clearFlag(String s){flags.remove(s);}static boolean canUseSpecialFoodToday(){return true;}}
 static class MessageUtil {static boolean checkResultCode(String t,JSONObject j){return "SUCCESS".equals(j.optString("resultCode"));}static boolean checkSuccess(String t,JSONObject j){return j.optBoolean("success");}
  static boolean checkMemo(String t,JSONObject j){return checkResultCode(t,j);}static boolean isAlreadyDone(JSONObject j){return j.optString("resultDesc").contains("已领取");}}
 static class UserIdMap {static String getCurrentUid(){return "self";}}
 static class Statistics {enum DataType{COLLECTED}static int sum;static void addData(DataType t,int n){sum+=n;}}
 static class AnswerAI {static boolean on=true;static int pick=1,asked;static boolean isAvailable(){return on;}static int getAiAnswerIndex(String q,List<String> a){asked++;return pick;}}
 static String battle,props,used,quiz,dodo,provided;static int uses,submits,quizQueries,provides;static String answer;
 static class AntForestRpcCall {
  static String queryPvpHomeInfo(){return "{resultCode:'SUCCESS',hasSwitchDefenderEntry:true,currentEnergyPvpBattleRecord:"+battle+"}";}
  static String queryPvpChangeDefenderPropList(){return "{resultCode:'SUCCESS',forestPropVOList:"+props+"}";}
  static String consumePvpChangeDefenderProp(String id){assert id.equals("P1");uses++;return used;}
  static String queryPvpQuizContent(String a,String s){quizQueries++;return quiz;}
  static String submitPvpQuizAnswer(String a,String q,String u){submits++;assert a.equals("A"):a;answer=u;return "{success:true,correct:true,outBizNo:'B'}";}
  static String queryPvpQuizLotteryResult(String b){return "{resultCode:'SUCCESS',combineHandlerVOMap:{queryWelfareLotteryResult:{drawInfoList:[{prizeName:'5g能量',prizeNum:2},{prizeName:'x',prizeNum:0}]}}}";}
 }
 static class AntDodoRpcCall {static String homePage(){return dodo;}static String provideEnergy(String u){assert u.equals("self");provides++;return provided;}}
 @@TEXT@@
 @@CHANGE@@
 @@FIND@@
 @@QUIZ@@
 @@REWARD@@
 @@DODO@@
 enum AnimalInteractStatus{HOME,STEALING}enum AnimalFeedStatus{SLEEPY,EATING}
 static class Animal{String animalInteractStatus="STEALING",animalFeedStatus="EATING";}
 static Animal ownerAnimal=new Animal();static String ownerFarmId="F",synced,feed;static int fed;
 static class AntFarmRpcCall {static String syncAnimalStatus(String f)throws JSONException{return "{resultCode:'SUCCESS',cuisineList:[1]}";}}
 static void parseSyncAnimalStatusResponse(String s){ownerAnimal.animalInteractStatus=synced;ownerAnimal.animalFeedStatus=feed;}
 static void useFarmFood(JSONArray a){fed++;}
 @@FOOD@@
 static void swap(String b,String p,String u,int hour,int expected,boolean flagged){Status.flags.clear();uses=0;battle=b;props=p;used=u;MyUtils.hour=hour;
  changeDefenderIfNeeded(20);changeDefenderIfNeeded(20);assert uses==expected:b+" uses "+uses;assert Status.flags.isEmpty()!=flagged:b;}
 public static void main(String[] x){
  String lose="{battleStatus:'PROGRESSING',defenderId:'d',attackerId:'self',attackerEnergy:1,defenderEnergy:9}",card="[{propGroup:'pvpChangeDefenderCard',holdsNum:2,propIdList:['P1']}]",ok="{resultCode:'SUCCESS'}";
  swap(lose,card,ok,21,1,true);swap(lose,card,ok,19,0,false);swap(lose,card,"{}",21,1,true);
  swap(lose,card,"{error:'RPC_SKIPPED'}",21,2,false);swap(lose,"[]",ok,21,0,false);
  swap(lose.replace("attackerEnergy:1","attackerEnergy:9"),card,ok,21,0,false);swap(lose.replace("defenderEnergy:9","x:1"),card,ok,21,0,false);
  swap(lose.replace("attackerEnergy:1,",""),card,ok,21,0,false);swap(lose.replace("'self'","'other'"),card,ok,21,0,false);swap(lose.replace("attackerId:'self',",""),card,ok,21,0,false);swap(lose,"[{propGroup:'pvpChangeDefenderCard',holdsNum:1,propIdList:[null]}]",ok,21,0,false);swap(lose.replace("PROGRESSING","END"),card,ok,21,0,false);
  TimeUtil.cancel=true;try{swap(lose,card,ok,21,0,false);throw new AssertionError("cancel swallowed");}catch(TaskCancelledException expected){}assert uses==0;TimeUtil.cancel=false;
  JSONObject slot=new JSONObject("{adSlotId:'S',defaultAdId:null,adIdList:['A']}"){public String optString(String k){return has(k)&&isNull(k)?"null":super.optString(k);}};quiz="{success:true,content:{adId:'',questionId:'Q',questionText:'q',answers:[{answerId:'1',text:'a'},{answerId:'2',text:'b'}]}}";
  Status.flags.clear();AnswerAI.on=false;answerRecycleQuiz(slot);assert quizQueries==0;AnswerAI.on=true;AnswerAI.pick=-1;answerRecycleQuiz(slot);assert submits==0&&Status.flags.isEmpty():"must not guess";
  for(int i=0;i<4;i++)answerRecycleQuiz(slot);assert AnswerAI.asked==3&&submits==0:"AI calls must be capped";Status.ints.clear();
  AnswerAI.pick=1;answerRecycleQuiz(slot);answerRecycleQuiz(slot);answerRecycleQuiz(null);assert submits==1&&answer.equals("2")&&Statistics.sum==10;
  Status.flags.clear();dodo="{resultCode:'SUCCESS',data:{combination:{revealStatus:'WAIT'}}}";claimComboRevealEnergy();assert provides==0&&Status.flags.isEmpty();
  dodo=dodo.replace("WAIT","CLAIMABLE");provided="{}";claimComboRevealEnergy();assert provides==1&&Status.flags.isEmpty();
  provided="{resultCode:'SUCCESS',data:{energyValue:20}}";claimComboRevealEnergy();claimComboRevealEnergy();assert provides==2&&Status.flags.size()==1;
  synced="STEALING";feed="EATING";useSpecialFood();assert fed==0;synced="HOME";feed="SLEEPY";useSpecialFood();assert fed==0;feed="EATING";useSpecialFood();assert fed==1:"fresh state must be used";
  System.out.println("PASS 1V1 swap once per day, quiz never guesses, dodo reveal energy, special food uses fresh state");
 }
}
"""
for key, value in {
    "TEXT": method(PVP, "    private static String text("),
    "CHANGE": method(PVP, "    static void changeDefenderIfNeeded("),
    "FIND": method(PVP, "    private static String findChangeDefenderPropId("),
    "QUIZ": method(PVP, "    private static void answerRecycleQuiz("),
    "REWARD": method(PVP, "    private static void recordQuizReward("),
    "DODO": method("model/task/antDodo/AntDodo.java", "    private void claimComboRevealEnergy(").replace("private void", "static void"),
    "FOOD": method(FARM, "    private void useSpecialFood()").replace("private void", "static void"),
}.items():
    code = code.replace("@@" + key + "@@", value)

farm = (SOURCE / FARM).read_text(encoding="utf-8")
assert farm.index('step("家庭"') < farm.index('step("特殊食品"'), "family feast first"
assert "useFarmFood" not in method(FARM, "    private JSONObject enterFarm()")
forest = (SOURCE / "model/task/antForest/AntForestV2.java").read_text(encoding="utf-8")
for field in ("pvpRecycleQuiz", "pvpChangeDefender"):
    assert f'new BooleanModelField("{field}"' in forest and ', false)' in forest.split(f'new BooleanModelField("{field}"')[1].split("\n")[0], field
for absent in ("util/GameVendorReporter.java", "hook/AuthCodeBridge.java", "model/task/antMember/LegacyMemberTaskRunner.java"):
    assert not (SOURCE / absent).exists(), absent

cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/org.json/json"
jar = next(p for p in cache.glob("*/*/json-*.jar") if not p.name.endswith(("-sources.jar", "-javadoc.jar")))
with tempfile.TemporaryDirectory(prefix="sesame-dec31-") as tmp:
    source = Path(tmp) / "Dec31Check.java"
    source.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-J-Duser.language=en", "-encoding", "UTF-8", "-cp", str(jar), "-d", tmp, str(source)], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp + os.pathsep + str(jar), "Dec31Check"], check=True, timeout=60)
