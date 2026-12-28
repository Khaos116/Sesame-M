"""Replays the production farm hire flow: while the hire task is TODO the server-given candidates are hired first,
the ranking list only fills what is left; exclusions, failures, food and cancellation are respected."""
from pathlib import Path
import os, subprocess, sys, tempfile
sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method, SOURCE
farm, rpc = "model/task/antFarm/AntFarm.java", "model/task/antFarm/AntFarmRpcCall.java"
code = r'''
import org.json.*;import java.util.*;import java.util.concurrent.TimeUnit;
public class HireTaskCheck {
 static final String TAG="t";static final int HIRE_ONE_ANIMAL=50;
 static class TaskCancelledException extends RuntimeException{}
 static class Log{static void record(String s){}static void farm(String s){}static void err(String t,String s,Throwable e){throw new AssertionError(s,e);}}
 static class TimeUtil{static boolean cancel;static void sleep(long n){if(cancel)throw new TaskCancelledException();}}
 static class MyUtils{static JSONObject newJSONObject(){return new JSONObject();}static JSONObject newJSONObject(String s){return new JSONObject(s);}}
 static class UserIdMap{static String getMaskName(String s){return s;}static String getCurrentUid(){return "self";}}
 static class RpcRequestGuard{static boolean isFailure(JSONObject j){return Boolean.FALSE.equals(j.opt("success"));}static String errorMessage(JSONObject j){return j.toString();}}
 static class MessageUtil{static boolean checkMemo(String t,JSONObject j){return "SUCCESS".equals(j.optString("memo"));}}
 enum AnimalFeedStatus{EATING}static class Animal{String animalFeedStatus="EATING";}
 static class HireAnimalType{static final int HIRE=1,NOT_HIRE=2;}
 static class Field{int n=1;int getValue(){return n;}}static class ListField{Set<String> v=new HashSet<>();Set<String> getValue(){return v;}}
 static class ChildModelTask{ChildModelTask(String a,String b,Runnable r,long t){}}
 Field hireAnimalType=new Field();ListField hireAnimalList=new ListField();Animal ownerAnimal=new Animal();Animal[] animals;String ownerFarmId="self";int foodStock=180,feeds,scheduled;
 void syncAnimalStatus(String s){}void autoFeedAnimal(){feeds++;}void autoHireAnimal(){}void addChildTask(ChildModelTask t){scheduled++;}
 static List<String> ranking=new ArrayList<>();Boolean hireAnimalAction(String u){ranking.add(u);return true;}
 static int needed,left=130,listed=180;static boolean reject;static List<JSONObject> hires=new ArrayList<>();
 static class ApplicationHook{static String requestString(String name,String args){JSONObject a=new JSONArray(args).getJSONObject(0);
  if(name.endsWith("hireAnimalTaskList")){JSONArray l=new JSONArray();String[] ids={"low","best","here","self"};int[] food={10,30,99,99};
   for(int i=0;i<4;i++)l.put(new JSONObject().put("friendId",ids[i]).put("rewardFoodNum",food[i]).put("inCurrentFarm",i==2).put("hireActionType","HIRE_IN_FRIEND_FARM"));
   return new JSONObject().put("memo","SUCCESS").put("hireTaskStatus",hires.size()<needed?"TODO":"FINISHED").put("hireAnimalEachCost",50).put("foodStock",listed).put("hireTaskList",l).toString();}
  hires.add(a);return reject?"{\"success\":false,\"resultCode\":\"NO\"}":"{\"memo\":\"SUCCESS\",\"foodStock\":"+left+",\"reduceFoodNum\":50}";}}
 static class AntFarmRpcCall{static String rankingList(int n){return "{\"memo\":\"SUCCESS\",\"rankingList\":[{\"userId\":\"rank\",\"actionTypeList\":[\"can_hire_action\"]}]}";}
  @@RPC@@
 }
 static final int FARM_NPC_AUTO=5;Field farmNpcType=new Field();boolean npcTakesSlot;int npcRuns;void manageFarmNpc(){npcRuns++;if(npcTakesSlot)animals=new Animal[animals.length+1];}
 @@METHODS@@
 static HireTaskCheck run(int present,int need,int type,String... list){needed=need;reject=false;hires.clear();ranking.clear();HireTaskCheck f=new HireTaskCheck();f.animals=new Animal[present];f.hireAnimalType.n=type;f.hireAnimalList.v.addAll(List.of(list));return f;}
 static String who(int i){return hires.get(i).getString("friendUserId");}
 public static void main(String[] x){
  HireTaskCheck f=run(1,1,1,"rank");f.hireAnimal();assert hires.size()==1&&who(0).equals("best")&&ranking.equals(List.of("rank")):"task candidate first, ranking fills the rest";
  assert hires.get(0).getBoolean("isFromHireTaskList")&&!hires.get(0).getBoolean("sendCardChat"):"no chat card to friends";assert f.feeds==2&&f.scheduled==1;
  f=run(2,1,1,"rank");f.hireAnimal();assert hires.size()==1&&ranking.isEmpty():"last slot belongs to the task";
  f=run(1,2,1);f.hireAnimal();assert hires.size()==2&&who(1).equals("low"):"same candidate is not hired twice";
  f=run(1,0,1,"rank");f.hireAnimal();assert hires.isEmpty()&&ranking.size()==1:"finished task uses the ranking list";
  f=run(1,1,2,"best");f.hireAnimal();assert who(0).equals("low"):"excluded friend must not be hired";
  f=run(1,1,1,"rank");reject=true;f.hireAnimal();assert hires.size()==1&&ranking.size()==1:"rejected task hire is not repeated";
  left=20;f=run(1,1,1,"rank");f.hireAnimal();assert hires.size()==1&&ranking.isEmpty():"no friend hire once the task used up the food";left=130;
  listed=20;f=run(1,1,1,"rank");f.hireAnimal();assert hires.isEmpty()&&ranking.isEmpty():"server food figure must stop the friend hire too";listed=180;
  f=run(3,1,1);f.hireAnimal();assert hires.isEmpty();
  f=run(2,1,1,"rank");f.farmNpcType.n=5;f.npcTakesSlot=true;f.refillHireSlot();assert f.npcRuns==1&&hires.isEmpty()&&ranking.isEmpty():"special chicken gets the freed slot first";
  f=run(2,1,1,"rank");f.farmNpcType.n=5;f.refillHireSlot();assert hires.size()==1:"task uses the slot when no special chicken is hired";
  f=run(2,1,1);f.refillHireSlot();assert f.npcRuns==0&&hires.size()==1:"explicit choice unchanged";
  f=run(1,1,1);TimeUtil.cancel=true;try{f.hireAnimal();throw new AssertionError("cancel swallowed");}catch(TaskCancelledException e){}assert hires.isEmpty();
  System.out.println("PASS hire task candidates first, remaining slots from ranking, exclusions, rejection, no chat card and cancellation");
 }
}
'''
code = code.replace("@@RPC@@", "\n".join(method(rpc, "public static String " + s) for s in ("hireAnimalTaskList(", "hireAnimalFromTaskList(")))
code = code.replace("@@METHODS@@", "\n".join(method(farm, s) for s in ("private int hireFromFarmTask(", "private void hireAnimal()", "private void refillHireSlot()", "private static boolean farmFeatureOk(")))
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/org.json/json"
jar = next(p for p in cache.glob("*/*/json-*.jar") if not p.name.endswith(("-sources.jar", "-javadoc.jar")))
with tempfile.TemporaryDirectory(prefix="sesame-hire-task-") as tmp:
    file = Path(tmp) / "HireTaskCheck.java"
    file.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-J-Duser.language=en", "-encoding", "UTF-8", "-cp", str(jar), "-d", tmp, str(file)], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp + os.pathsep + str(jar), "HireTaskCheck"], check=True, timeout=60)
