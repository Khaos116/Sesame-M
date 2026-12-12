# -*- coding: utf-8 -*-
"""Guards the features ported from Sesame-Lovesky 1.5.37-1.5.39.

1. TimeUtil.sleep must sleep in slices and must not leave the interrupt flag set on a
   pooled execution thread: a leftover flag makes every later sleep a no-op, which turns
   the per-task pacing into a burst of requests.
2. The energy collector must cool down before retrying a rate-limited response, and must
   remember per userId that someone is no longer a friend.
3. Golden beans: floating beans and the daily fortune draw run on the farm entry, and also
   when sign-in/popup/task are all off (otherwise they are skipped for the whole day).
4. isEnergyPeakTime has to use the GMT+8 calendar, not the device default (project rule).
"""
from pathlib import Path
import sys

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "app/src/main/java/io/github/aw1y2z/sesame"


def source(relative):
    return (SOURCE / relative).read_text(encoding="utf-8")


def method(relative, signature):
    text = source(relative)
    start = text.index(signature)
    depth = 0
    for i in range(text.index("{", start), len(text)):
        if text[i] == "{":
            depth += 1
        elif text[i] == "}":
            depth -= 1
            if depth == 0:
                return text[start:i + 1]
    raise AssertionError("unbalanced braces after " + signature)


# ---- 1 + 5. segmented sleep, no leaked interrupt flag, GMT+8 peak window ----
sleep = method("util/TimeUtil.java", "    public static void sleep(long millis)")
assert "Math.min(left, 200L)" in sleep, "sleep must wake up every 200ms to re-check the generation"
assert "RunGeneration.isStale()" in sleep, "the slice loop needs the generation checkpoint"
assert "Thread.interrupted()" in sleep, \
    "clear the interrupt flag: execution threads come from a pool and get reused"
assert "if (!RunGeneration.isStale())" in sleep and "Thread.currentThread().interrupt()" in sleep, \
    "callers with no generation bound (the dispatcher) only see cancellation via the flag"
peak = method("util/TimeUtil.java", "    public static boolean isEnergyPeakTime(long timeMillis)")
assert "getNow()" in peak and "Calendar.getInstance()" not in peak, \
    "business calendars use GMT+8, never the device default (docs/MyFix.md)"
print("PASS: TimeUtil.sleep slices its wait and leaves no interrupt flag behind")


# ---- 2. energy collector: rate-limit cooldown + non-friend memory ----
energy = source("model/task/antForest/AntForestEnergy.java")
assert "isEnergyPeakTime()" in energy and "限流提示" in energy, \
    "a rate-limited response needs a cooldown before the retry"
retry_branch = energy.split("if (tryCount < host.tryCountInt)")[-1]
assert "TimeUtil.sleep(coolDown)" in retry_branch, \
    "the cooldown belongs inside the retry branch: with the retries spent, waiting is pure idling"
assert "(coolDown / 1000)" not in energy, \
    "integer division truncates the logged seconds; log the raw milliseconds"
mark = method("model/task/antForest/AntForestEnergy.java",
              "    private void markNotFriend(String userId, JSONObject userHomeObject)")
assert '"302".equals(code)' in mark and "NOT_FRIEND" in mark and "非好友" in mark, \
    "all three shapes of the not-a-friend answer have to be recognised"
assert "Status.flagToday(NOT_FRIEND_FLAG + userId)" in mark, "the skip has to survive the whole day"
home = method("model/task/antForest/AntForestEnergy.java",
              "    JSONObject queryFriendHome(String userId)")
assert "markNotFriend(userId, userHomeObject)" in home, \
    "queryFriendHome returns null on a failed response, so the flag has to be written here"
friend = method("model/task/antForest/AntForestEnergy.java",
                "    JSONObject collectFriendEnergy(String userId, String getType)")
assert "Status.hasFlagToday(NOT_FRIEND_FLAG + userId)" in friend, \
    "honour the flag before opening the friend's home page, or nothing is saved"
print("PASS: energy collector cools down on rate limits and skips deleted friends for the day")


# ---- 3. golden beans: floating beans + fortune draw ----
rpc = source("model/task/goldenbeans/goldenbeansRpcCall.java")
assert "com.alipay.goldenbean.collect" in rpc and "com.alipay.goldenbean.fortuneDraw" in rpc, \
    "both new golden bean RPCs must exist"
assert "MyUtils.newJSONObject()" in rpc, "request bodies are built with MyUtils (project rule)"
entry = method("model/task/goldenbeans/GoldenBeansTasks.java",
               "    public boolean processEntry(GoldenBeansEntry entry, int interval,")
assert "collectFloatingBeans(interval)" in entry and "fortuneDraw(indexJo, interval)" in entry, \
    "the farm entry has to run both steps"
assert "entry == GoldenBeansEntry.FARM" in entry, "the alchemy entry has neither feature"
assert "farmDaily" in entry and "&& !farmDaily) return true;" in entry, \
    "do not return early while the farm's two daily flags are still missing"
assert entry.index("boolean farmDaily") < entry.index("&& !farmDaily) return true;"), \
    "the farm check has to be computed before the early return reads it"
daily = method("model/task/goldenbeans/GoldenBeansTasks.java",
               "    public void processDailyEntry(GoldenBeansEntry entry, int interval)")
assert "collectFloatingBeans(interval)" in daily and "fortuneDraw(indexJo, interval)" in daily, \
    "the light-weight entry exists precisely to run these two"
main = source("model/task/goldenbeans/goldenbeans.java")
assert "tasks.processDailyEntry(GoldenBeansEntry.FARM, interval)" in main, \
    "with sign-in/popup/task all off these two would otherwise be skipped all day"
floating = method("model/task/goldenbeans/GoldenBeansTasks.java",
                  "    private void collectFloatingBeans(int interval)")
assert 'optJSONArray("floatingBeans")' in floating and 'optString("assetId")' in floating, \
    "read the sync payload with opt* and no bare get* (project rule)"
assert "if (failed == 0) {" in floating and floating.index("if (failed == 0) {") < floating.index("Status.flagToday(FLOATING_BEANS_FLAG)"), \
    "a transient failure must not flag the day as done: the timed beans expire unclaimed"
print("PASS: golden beans collect floating beans and draw the daily fortune")

print("All Lovesky port guards passed")
