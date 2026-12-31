"""Forest logs must never print [null]: names missing from the friend map fall back to the home nickname, then the userId."""
from pathlib import Path
import os, subprocess, sys, tempfile
sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method, SOURCE
forest = "model/task/antForest/AntForestEnergy.java"
helper = method(forest, "private static String homeDisplayName(")
# 桌面 org.json 的 optString 遇到 JSON null 返回空串，Android 返回 "null"，只能静态确认先判 isNull
assert 'isNull("displayName")' in helper
collect = method(forest, "JSONObject collectUserEnergy(String userId, JSONObject userHomeObject, String getType)")
assert collect.count("homeDisplayName(userId, userHomeObject)") == 2
assert "UserIdMap.get(id) == null ? null" in (SOURCE / "entity/FriendWatch.java").read_text(encoding="utf-8")
code = r"""
import org.json.*;import java.util.*;
public class NameCheck {
 static class UserEntity{String getMaskName(){return "nick|*x";}}static Map<String,UserEntity> userMap=new HashMap<>();
 @@HELPER@@
 @@MASK@@
 public static void main(String[] a){
  userMap.put("1",new UserEntity());assert getMaskName("1").equals("nick|*x")&&getMaskName("2").equals("2");
  assert homeDisplayName("2",new JSONObject("{\"userBaseInfo\":{\"displayName\":\"abc\"}}")).equals("abc");
  for(String s:new String[]{"{}","{\"userBaseInfo\":{}}","{\"userBaseInfo\":{\"displayName\":null}}","{\"userBaseInfo\":{\"displayName\":\"\"}}"})assert homeDisplayName("2",new JSONObject(s)).equals("2"):s;
  System.out.println("PASS missing names fall back to the home nickname, then userId");
 }
}
""".replace("@@HELPER@@", helper).replace("@@MASK@@", method("util/idMap/UserIdMap.java", "public static String getMaskName("))
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/org.json/json"
jar = next(p for p in cache.glob("*/*/json-*.jar") if not p.name.endswith(("-sources.jar", "-javadoc.jar")))
with tempfile.TemporaryDirectory(prefix="sesame-forest-name-") as tmp:
    file = Path(tmp) / "NameCheck.java"
    file.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-J-Duser.language=en", "-encoding", "UTF-8", "-cp", str(jar), "-d", tmp, str(file)], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp + os.pathsep + str(jar), "NameCheck"], check=True, timeout=60)
