"""Production replays for the 2026-12-24 upstream selection: scratch cards, chests, timed tasks, pots, stall awards."""
from pathlib import Path
import os, re, subprocess, sys, tempfile
sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method, SOURCE


def nested(path, name):
    return re.sub(r"^(?:public )?(?:static )?final class", "static final class", method(path, "final class " + name), count=1)


code = r'''
import java.util.*;import java.util.function.*;import org.json.*;
public class Dec24Check {
 static class TaskCancelledException extends RuntimeException {}
 static class Log {static List<String> run=new ArrayList<>(),out=new ArrayList<>();static void record(String s){run.add(s);}
  static void farm(String s){out.add(s);}static void other(String s){out.add(s);}static void goldenBeans(String s){out.add(s);}static void i(String s){}static void i(String t,String s){}
  static void err(String t,String s,Throwable e){throw new AssertionError(s,e);}static void printStackTrace(String t,Throwable e){throw new AssertionError(e);}}
 static class MyUtils {static JSONObject newJSONObject(){return new JSONObject();}static JSONObject newJSONObject(String s){try{return new JSONObject(s);}catch(Exception e){return new JSONObject();}}}
 static class TimeUtil {static long slept;static boolean cancel;static void sleep(long ms){if(cancel)throw new TaskCancelledException();slept+=ms;}}
 static class TaskLifecycle {static class Work implements AutoCloseable {public void close(){}}static Work enter(){return new Work();}}
 static class RpcRequestGuard {static String errorMessage(JSONObject j){return "reason";}static boolean isFailure(JSONObject j){return j.length()==0||Boolean.FALSE.equals(j.opt("success"));}}
 static class Status {static Set<String> flags=new HashSet<>();static boolean hasFlagToday(String s){return flags.contains(s);}static void flagToday(String s){flags.add(s);}}
 static class MessageUtil {static boolean checkSuccess(String t,JSONObject j){return j.optBoolean("success");}static boolean checkResultCode(String t,JSONObject j){return j.optBoolean("success");}}
 static class TaskAlternative {static boolean isTransactionTask(String s){return s.contains("充值");}}
 static class Field<T>{T value;Field(T v){value=v;}T getValue(){return value;}}
 static class GameTaskAction {static int waited;static boolean allow=true;
  static boolean waitCountdown(String k,int s,String l){waited+=s;return allow;}
  @@DURATION@@
  @@SECONDS@@
  @@ACCEPTED@@
 }
 static List<String> calls=new ArrayList<>();static Function<String,String> server;
 static String rpc(String call){calls.add(call);return server.apply(call);}
 static long count(String prefix){return calls.stream().filter(c->c.startsWith(prefix)).count();}
 static void reset(){calls.clear();Log.run.clear();Log.out.clear();Status.flags.clear();TimeUtil.cancel=false;GameTaskAction.waited=0;GameTaskAction.allow=true;}
 static boolean logged(List<String> l,String s){return l.stream().anyMatch(x->x.contains(s));}

 static class AntOrchardRpcCall {
  static String orchardLazyIndex(){return "{success:true,supportAgriInfo:{activity:{periodId:'P'}}}";}
  static String querySupportAgriActivity(String p){return rpc("query:"+p);}static String claimSupportAgriReward(String p,String s){return rpc("claim:"+s);}
  static String enterSupportAgriDraw(String a,String s){return rpc("enter");}static String batchDrawSupportAgri(String a,String s,int n){return rpc("draw:"+n);}
  static String collectManurePot(String n){return rpc("pot:"+n);}
 }
 @@AGRI@@
 static int cards;static boolean claimable;
 static String detail(String status,long end){return new JSONObject().put("success",true).put("activity",new JSONObject().put("periodId","P").put("status",status)
   .put("drawActivityId","A").put("drawScene","S").put("claimEndTime",end)).put("personal",new JSONObject().put("availableDrawTimes",cards)
   .put("stages",new JSONArray().put(new JSONObject().put("stageId","1").put("claimable",claimable)))).toString();}
 static void agri(){
  Function<String,String> normal=c->{if(c.startsWith("query"))return detail("COUNTING",0);if(c.startsWith("claim")){claimable=false;return "{success:true}";}
   if(c.equals("enter"))return "{success:true,drawAsset:{blance:"+cards+"}}";int n=Integer.parseInt(c.substring(5));cards-=n;
   return "{success:true,drawAsset:{blance:"+cards+"},drawResultList:[{prizeVO:{prizeName:'100g肥料',decideAwardCount:'100'}},{prizeVO:{prizeName:'肥料折扣券',decideAwardCount:'1'}}]}";};
  reset();cards=12;claimable=true;server=normal;AntOrchardSupportAgri.run();
  assert cards==0&&count("claim")==1&&count("draw")==3&&calls.contains("draw:2"):calls;
  assert logged(Log.out,"刮开[12张]#获得[300g肥料]#另得[卡券/权益*3]")&&logged(Log.out,"领取成功"):Log.out;
  // 回执丢失且余额没降：只发一次，不重放消耗
  reset();cards=7;claimable=true;server=c->c.startsWith("query")?detail("COUNTING",0):c.equals("enter")?normal.apply(c):"{}";AntOrchardSupportAgri.run();
  assert count("draw")==1&&count("claim")==1&&Log.out.isEmpty()&&logged(Log.run,"本轮停止"):calls;
  // 回执丢失但其实刮掉了：按回查继续
  reset();cards=7;claimable=false;server=c->{String r=normal.apply(c);return c.equals("draw:5")?"{}":r;};AntOrchardSupportAgri.run();assert cards==0&&count("draw")==2&&logged(Log.out,"刮开[7张]");
  reset();cards=5;server=c->c.startsWith("query")?detail("FINISHED",0):normal.apply(c);AntOrchardSupportAgri.run();assert count("draw")==0&&logged(Log.run,"保留5张");
  reset();server=c->detail("ENDING",1);AntOrchardSupportAgri.run();assert calls.equals(List.of("query:P"))&&logged(Log.run,"截止");
  reset();server=c->"{}";AntOrchardSupportAgri.run();assert calls.size()==1&&logged(Log.run,"查询活动失败");
  reset();cards=5;claimable=true;server=normal;TimeUtil.cancel=true;try{AntOrchardSupportAgri.run();throw new AssertionError("cancel swallowed");}catch(TaskCancelledException expected){}
  System.out.println("PASS scratch cards: batching, stage claim, lost receipts never replayed, closed/ended phases, cancellation");
 }
 @@POTS@@
 static void pots(){
  JSONObject list=new JSONObject("{manureFactory:{canCollect:true,manure:{manurePotList:[{manurePotNO:'1',manurePotNum:50},{manurePotNO:'2',manurePotNum:9},{manurePotNO:'3',manurePotNum:0},{manurePotNO:'4',manurePotNum:60}]}}}");
  reset();server=c->c.equals("pot:2")?"{success:false,resultCode:'G03'}":"{success:true,resultCode:'100',collectManurePotNum:50}";collectManurePots(list);
  assert calls.equals(List.of("pot:1","pot:2","pot:4"))&&logged(Log.out,"[2锅]#获得[100g肥料]"):calls;
  reset();server=c->"{success:false,resultCode:'X'}";collectManurePots(list);assert calls.size()==1&&Log.out.isEmpty()&&logged(Log.run,"本轮停止");
  reset();list.optJSONObject("manureFactory").put("canCollect",false);collectManurePots(list);collectManurePots(new JSONObject());assert calls.isEmpty();
  System.out.println("PASS manure factory: threshold pots skipped, other failures stop, closed factory untouched");
 }

 static class AntMemberRpcCall {static String gameCenterHomePage(){return rpc("home");}static String batchReceiveTaskPrize(){return rpc("open");}
  static String completeGameCenterBrowseTask(String s,String e){return rpc("complete:"+e);}}
 static class Member {static final String TAG="m";Field<Set<String>> AntMemberTaskList=new Field<>(new HashSet<>());
  @@BROWSE@@
  @@CHEST@@
 }
 static int chests;static JSONObject browse;
 static String home(boolean limit){JSONObject d=new JSONObject().put("taskModule",new JSONObject().put("reachTaskCertLimit",limit).put("needReceive",chests>0).put("needReceiveTaskCertCnt",chests));
  if(browse!=null)d.put("browseTaskVO",browse);return new JSONObject().put("success",true).put("data",d).toString();}
 static void member(){Member m=new Member();browse=null;
  reset();chests=5;server=c->{if(c.equals("open")){chests=Math.max(0,chests-3);return "{success:true}";}return home(true);};m.gameCenterTaskPrize();
  assert chests==0&&count("open")==2&&logged(Log.out,"[5个]"):"daily limit must not leave earned chests unopened: "+calls;
  reset();chests=4;server=c->c.equals("open")?"{success:false}":home(false);m.gameCenterTaskPrize();assert count("open")==2&&Log.out.isEmpty()&&logged(Log.run,"仍有待领4个"):calls;
  reset();chests=0;server=c->home(true);m.gameCenterTaskPrize();assert calls.equals(List.of("home"));
  reset();server=c->"{}";m.gameCenterTaskPrize();assert calls.size()==1&&logged(Log.run,"首页查询失败");

  Supplier<JSONObject> task=()->new JSONObject().put("taskId","T").put("taskTitle","试玩任意一个游戏60秒，得5积分").put("sceneExtInfo","{\"amount\":5}");
  reset();browse=task.get();server=c->{if(c.startsWith("complete")){browse=null;return "{success:true}";}return home(false);};m.gameCenterBrowseTask();
  assert GameTaskAction.waited==60&&count("complete")==1&&calls.contains("complete:{\"amount\":5}")&&logged(Log.out,"[5积分]"):calls;
  reset();browse=task.get();server=c->c.startsWith("complete")?"{success:true}":home(false);m.gameCenterBrowseTask();m.gameCenterBrowseTask();
  assert count("complete")==1&&Log.out.isEmpty()&&logged(Log.run,"未确认到账"):"unconfirmed submission replayed or reported as done";
  reset();browse=task.get();GameTaskAction.allow=false;m.gameCenterBrowseTask();assert count("complete")==0&&Status.flags.isEmpty();
  reset();browse=task.get().put("taskTitle","试玩得积分");m.gameCenterBrowseTask();assert count("complete")==0&&logged(Log.run,"未写明时长");
  reset();browse=task.get();m.AntMemberTaskList.value.add(browse.optString("taskTitle"));m.gameCenterBrowseTask();assert count("complete")==0;
  System.out.println("PASS game center: chests drained past daily limit, bounded retry, timed trial waits full duration and submits once");
 }

 static class GoldenBeansSupport {static final String TAG="g";static JSONObject parse(String s){return MyUtils.newJSONObject(s);}static boolean ok(JSONObject j){return j!=null&&j.optBoolean("success");}
  static void pause(int i){}static String describe(JSONObject j){return "desc";}}
 static class goldenbeansRpcCall {static String minerHome(){return rpc("miner");}static String finishMinerExtraTask(String t,String s){return rpc("finish:"+t);}}
 @@MINER@@
 static JSONObject extra(String id,String status){return new JSONObject().put("taskId",id).put("bizInfo","{\"title\":\"试玩\",\"desc\":\"玩30s得1次\"}").put("spmExtend",new JSONObject().put("iepTaskTracer","a~taskStatus:"+status));}
 static JSONObject miner(JSONObject... t){return new JSONObject().put("chanceExtraTasks",new JSONArray(Arrays.asList(t)));}
 static void miner()throws Exception{
  String done=new JSONObject().put("success",true).put("minerInfo",miner(extra("A","RECEIVED"))).toString(),todo=new JSONObject().put("success",true).put("minerInfo",miner(extra("A","TODO"))).toString();
  reset();server=c->c.equals("miner")?done:"{success:true,finishAwardResultVO:{deltaAwardCount:1}}";
  assert runExtraTasks(miner(extra("A","TODO"),extra("AD","TODO").put("requiresAdComplete",true),extra("B","TODO"),extra("C","RECEIVED")),0,Set.of("B"));
  assert GameTaskAction.waited==30&&count("finish")==1&&logged(Log.out,"[1]"):calls;
  reset();server=c->c.equals("miner")?todo:"{success:true}";assert !runExtraTasks(miner(extra("A","TODO")),0,null)&&!runExtraTasks(miner(extra("A","TODO")),0,null);
  assert count("finish")==1&&Log.out.isEmpty()&&logged(Log.run,"未确认完成");
  System.out.println("PASS miner extra tasks: real duration, ads/blacklist skipped, one submission per day");
 }

 enum TaskStatus {TODO,FINISHED,RECEIVED}
 static class DailyTask {static boolean skipFlag(String a,String b){return true;}}
 static class AntStallRpcCall {static String taskList(){return "{success:true,taskModels:[{taskStatus:'FINISHED',taskType:'F1',bizInfo:'{\"title\":\"black\"}'},{taskStatus:'TODO',taskType:'T1',bizInfo:'{\"title\":\"black\"}'},{taskStatus:'TODO',taskType:'T2',bizInfo:'{\"title\":\"ok\"}'}]}";}}
 static class Stall {static final String TAG="s";Field<Boolean> doTaskOnce=new Field<>(true);Field<Set<String>> AntStallTaskList=new Field<>(Set.of("black"));List<String> did=new ArrayList<>();
  void signToday(){}Boolean doStallTask(JSONObject t,String title){did.add("do:"+t.optString("taskType"));return true;}void receiveTaskAward(String t,String title){did.add("get:"+t);}
  @@STALL@@
 }
 static void stall(){reset();Stall s=new Stall();s.taskList();assert s.did.equals(List.of("get:F1","do:T2","get:T2")):s.did;
  s.did.clear();s.taskList();assert s.did.equals(List.of("get:F1")):"run-once must still claim finished awards: "+s.did;
  System.out.println("PASS stall blacklist/run-once only block doing, never claiming");}

 public static void main(String[] a)throws Exception{
  assert GameTaskAction.secondsInText("GAME_30s")==30&&GameTaskAction.secondsInText("得5积分","玩60秒")==60&&GameTaskAction.secondsInText("9999秒")==0&&GameTaskAction.secondsInText(null,"3 steps")==0;
  agri();pots();member();miner();stall();
 }
}
'''
MEMBER, MINER, ACTION = "model/task/antMember/AntMember.java", "model/task/goldenbeans/GoldenBeansMiner.java", "model/common/GameTaskAction.java"
for key, value in {
    "DURATION": method(ACTION, "    public static int duration("), "SECONDS": method(ACTION, "    public static int secondsInText("),
    "ACCEPTED": method(ACTION, "    public static boolean accepted("),
    "AGRI": nested("model/task/antOrchard/AntOrchardSupportAgri.java", "AntOrchardSupportAgri"),
    "POTS": method("model/task/antOrchard/AntOrchard.java", "    private static void collectManurePots("),
    "BROWSE": method(MEMBER, "    private void gameCenterBrowseTask("), "CHEST": method(MEMBER, "    public void gameCenterTaskPrize("),
    "MINER": "\n".join(method(MINER, "    private static boolean " + n + "(") for n in ("runExtraTasks", "isExtraTodo", "hasExtraTodo")),
    "STALL": method("model/task/antStall/AntStall.java", "    private void taskList("),
}.items():
    code = code.replace("@@" + key + "@@", value.replace("io.github.aw1y2z.sesame.model.common.", ""))
assert "@@" not in code

# 抓包映射的键可能是模块自己的回调 Proxy：无参方法 args 为 null，且不得触发其 hashCode()
bridge = (SOURCE / "rpc/bridge/NewRpcBridge.java").read_text(encoding="utf-8")
assert len(re.findall(r"(?:args|innerArgs) != null && (?:args|innerArgs)\.length == 1", bridge)) == 2
assert "rpcHookMap = java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>())" in (SOURCE / "hook/ApplicationHook.java").read_text(encoding="utf-8")
# 本次明确不接入：授权码盲试第三方厂商、跨进程授权码文件、伪造游玩行为
for absent in ("util/GameVendorReporter.java", "util/GameEventReporter.java", "hook/AuthCodeBridge.java"):
    assert not (SOURCE / absent).exists(), absent

cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/org.json/json"
jar = next(p for p in cache.glob("*/*/json-*.jar") if not p.name.endswith(("-sources.jar", "-javadoc.jar")))
with tempfile.TemporaryDirectory(prefix="sesame-dec24-") as tmp:
    source = Path(tmp) / "Dec24Check.java"
    source.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", "-cp", str(jar), "-d", tmp, str(source)], check=True)
    subprocess.run(["java", "-ea", "-Dstdout.encoding=UTF-8", "-cp", tmp + os.pathsep + str(jar), "Dec24Check"], check=True, timeout=60)
