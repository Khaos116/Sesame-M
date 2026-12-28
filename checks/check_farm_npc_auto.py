"""Replays the production auto special-chicken flow against a stateful farm: tries each NPC, swaps at most one
friend worker a day, keeps any NPC already present, and never evicts for recently rejected ones."""
from pathlib import Path
import os, subprocess, sys, tempfile
sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method, SOURCE
farm = "model/task/antFarm/AntFarm.java"
code = r'''
import org.json.*;import java.util.*;
public class NpcAutoCheck {
 static class System{static long now=1791676800000L;static long currentTimeMillis(){return now;}static final java.io.PrintStream out=java.lang.System.out;}
 static final String TAG="t";
 @@CONFIG@@
 static class TaskCancelledException extends RuntimeException{}
 static class Log{static List<String> l=new ArrayList<>();static void record(String s){l.add(s);}static void farm(String s){l.add(s);}static void err(String t,String s,Throwable e){throw new AssertionError(s,e);}}
 static class TimeUtil{static boolean cancel;static void sleep(long n){if(cancel)throw new TaskCancelledException();}}
 static class MyUtils{static JSONObject newJSONObject(String s){return new JSONObject(s);}}
 static class UserIdMap{static String getMaskName(String s){return s;}}
 static class Status{static Set<String> f=new HashSet<>();static boolean hasFlagToday(String s){return f.contains(s);}static void flagToday(String s){f.add(s);}static void clearFlag(String s){f.remove(s);}}
 static class RpcRequestGuard{static boolean isFailure(JSONObject j){return Boolean.FALSE.equals(j.opt("success"));}static String errorMessage(JSONObject j){return j.toString();}static boolean isBusy(String s){return s.contains("系统繁忙");}}
 static class RuntimeInfo{static RuntimeInfo i=new RuntimeInfo();Map<String,String> m=new HashMap<>();static RuntimeInfo getInstance(){return i;}String getString(String k){return m.getOrDefault(k,"");}boolean putVerified(String k,String v){if(v==null)m.remove(k);else m.put(k,v);return true;}}
 static class Field{int n=5;int getValue(){return n;}}
 Field farmNpcType=new Field();String ownerFarmId="self";
 static List<JSONObject> animals=new ArrayList<>();static Set<String> usable=new HashSet<>();static List<String> hires=new ArrayList<>(),sent=new ArrayList<>();static boolean stuck,timeout,pigeonTask,busy,prepared=true;static int pigeon,renewed;
 static void add(String id,String type,long end){animals.add(new JSONObject().put("animalId",id).put("subAnimalType",type).put("masterFarmId","farm"+id).put("currentFarmId","self").put("beHiredEndTime",end).put("npcBizReward",1).put("reachNpcBizRewardLimit",false));}
 static class AntFarmRpcCall{
  static String farmId2UserId(String s){return s;}
  static String sendBackAnimal(String way,String id,String cur,String master){assert way.equals("NORMAL")&&cur.equals("self")&&master.equals("farm"+id);sent.add(id);if(!stuck)animals.removeIf(a->a.optString("animalId").equals(id));return "{\"memo\":\"SUCCESS\"}";}
  static String sendBackNpcAnimal(String a,String b,String c){throw new AssertionError("NPC with time left must not be sent back");}
  static String npcVisitAnimalReport(String a,String b){return "{\"memo\":\"SUCCESS\"}";}
  static String hireNpcAnimal(String id,String src){hires.add(id);if(timeout)return "{\"error\":\"1009\"}";if(busy)return "{\"resultCode\":\"BUSY\",\"success\":false,\"memo\":\"系统繁忙\"}";if(!usable.contains(id))return "{\"resultCode\":\"NPC_OFFLINE\",\"success\":false}";assert animals.size()<3;add(id,"NPC",System.now+99*3600000L);return "{\"memo\":\"SUCCESS\"}";}}
 JSONObject queryNpcFarm(){return new JSONObject().put("animals",new JSONArray(animals));}
 static void expireUnboundPigeonReceipt(){}boolean collectPigeonReceipt(){return true;}boolean prepareTaojinbiHire(String s){return prepared;}JSONObject queryPigeonAlchemyTask(){return pigeonTask?new JSONObject():null;}
 void manageZhimaPigeon(){pigeon++;}
 static boolean canRenewFarmNpc(JSONObject a,boolean f){renewed++;return false;}static boolean beginFarmNpcDay(boolean b){return true;}
 @@METHODS@@
 static void reset(int workers){Status.f.clear();animals.clear();usable.clear();hires.clear();sent.clear();stuck=timeout=pigeonTask=busy=false;prepared=true;pigeon=renewed=0;add("own","NORMAL",0);for(int i=0;i<workers;i++)add("w"+i,"WORK",System.now+(9-i)*3600000L);}
 static long count(String type){return animals.stream().filter(a->type.equals(a.optString("subAnimalType"))).count();}
 public static void main(String[] x){NpcAutoCheck f=new NpcAutoCheck();
  reset(2);usable.add(FARM_NPC_IDS[2]);f.manageFarmNpc();
  assert sent.equals(List.of("w1")):"only the friend leaving soonest is swapped "+sent;assert hires.equals(List.of(FARM_NPC_IDS[1],FARM_NPC_IDS[2]))&&count("NPC")==1&&count("WORK")==1:"falls through to the usable NPC";
  f.manageFarmNpc();assert hires.size()==2&&sent.size()==1&&renewed==1:"present NPC goes through normal renewal only";
  reset(0);usable.add(FARM_NPC_IDS[4]);f.manageFarmNpc();assert sent.isEmpty()&&count("NPC")==1:"free slot needs no eviction";
  RuntimeInfo.i.m.clear();reset(2);f.manageFarmNpc();assert sent.size()==1&&hires.size()==3&&pigeon==1&&count("WORK")==1:"all rejected: one friend at most";
  f.manageFarmNpc();assert hires.size()==3:"no repeat on the same day";
  reset(2);f.manageFarmNpc();assert sent.isEmpty()&&hires.isEmpty()&&pigeon==0:"recently rejected NPCs must not cost a friend";
  reset(1);f.manageFarmNpc();assert hires.size()==3&&sent.isEmpty():"free slot still retries daily";
  System.now+=8*86400000L;reset(2);usable.add(FARM_NPC_IDS[1]);f.manageFarmNpc();assert count("NPC")==1&&sent.size()==1:"retry after a week";
  RuntimeInfo.i.m.clear();reset(2);stuck=true;f.manageFarmNpc();f.manageFarmNpc();assert sent.size()==1&&hires.isEmpty():"unconfirmed departure stops";
  reset(1);timeout=true;f.manageFarmNpc();f.manageFarmNpc();assert hires.size()==1&&Status.f.contains("farm::npcActionUnconfirmed"):"unknown result must not move on";
  reset(1);add("other","NPC",System.now);f.manageFarmNpc();assert hires.isEmpty()&&sent.isEmpty():"unknown NPC is kept";
  RuntimeInfo.i.m.clear();reset(1);prepared=false;usable.add(FARM_NPC_IDS[4]);f.manageFarmNpc();assert count("NPC")==0;prepared=true;f.manageFarmNpc();assert count("NPC")==1:"a skipped preparation is retried the same day";
  RuntimeInfo.i.m.clear();reset(1);busy=true;f.manageFarmNpc();assert RuntimeInfo.i.m.keySet().stream().noneMatch(k->k.contains("Rejected")):"busy is not a rejection";busy=false;usable.add(FARM_NPC_IDS[1]);f.manageFarmNpc();assert count("NPC")==1:"retried after busy";
  RuntimeInfo.i.m.clear();reset(2);usable.add(FARM_NPC_IDS[1]);animals.get(2).put("beHiredEndTime",System.now-1000);f.manageFarmNpc();assert sent.isEmpty()&&!Status.f.contains("farm::npcAutoSentBack"):"an expired worker leaves by itself";animals.remove(2);f.manageFarmNpc();assert count("NPC")==1&&sent.isEmpty();
  reset(2);TimeUtil.cancel=true;try{f.manageFarmNpc();throw new AssertionError("cancel swallowed");}catch(TaskCancelledException e){}assert sent.isEmpty();
  System.out.println("PASS auto NPC fallthrough, single friend swap, rejection memory, present/unknown kept, uncertainty and cancellation");
 }
}
'''
source = (SOURCE / farm).read_text(encoding="utf-8")
config = "\n".join(line.strip().replace("private ", "") for line in source.splitlines()
                   if "private static final" in line and ("FARM_NPC_" in line or "PIGEON_RECEIPT_KEY" in line))
code = code.replace("@@CONFIG@@", config).replace("@@METHODS@@", "\n".join(method(farm, s) for s in (
    "private void manageFarmNpc()", "private void manageAutoNpc()", "private static int presentNpcType(", "private static boolean npcRecentlyRejected(",
    "private boolean sendBackFriendWorker(", "private void manageFarmNpc(int type)", "private boolean releaseRejectedNpc(", "private static boolean restoreSkippedNpcAction(",
    "private static boolean farmFeatureOk(", "private static JSONObject findFarmNpc(", "private static int npcOccupiedSlots(",
    "private static double npcRewardValue(", "private static long npcTaskNumber(")))
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/org.json/json"
jar = next(p for p in cache.glob("*/*/json-*.jar") if not p.name.endswith(("-sources.jar", "-javadoc.jar")))
with tempfile.TemporaryDirectory(prefix="sesame-npc-auto-") as tmp:
    file = Path(tmp) / "NpcAutoCheck.java"
    file.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-J-Duser.language=en", "-encoding", "UTF-8", "-cp", str(jar), "-d", tmp, str(file)], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp + os.pathsep + str(jar), "NpcAutoCheck"], check=True, timeout=60)
