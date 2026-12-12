# ANR 主线程优化代码审查反馈

> 审查范围：工作区未提交的 ANR 主线程卡顿修复改动（涉及 `AppConfig.java`、`PuzzleCaptchaSolver.java`、`ApplicationHook.java`、`MiniProgramHook.java`、`H5RiskTrigger.java`、`CaptchaTriggerStats.java`、`checks/check_anr_main_thread.py`）。

## 一、总体结论

整体方向准确，6 处主线程开销治理均切中 ANR 瓶颈，且不涉及 GMT+8 时区及 JSON 创建/读取三项必查项，现有回归脚本与 Debug 编译均已通过。

但发现 **1 个并发竞态隐患**（建议修复）和 **2 个设计取舍内的边界情况**（供知悉或按需微调）。

---

## 二、需要修复的问题：`Service.onDestroy` 后台拆卸与新服务初始化存在竞态窗口

- **位置**：`app/src/main/java/io/github/aw1y2z/sesame/hook/ApplicationHook.java`（`onDestroy` 后台线程 `Sesame-ServiceDestroy`，约 L666-L685）
- **现状代码**：
  ```java
  if (epoch != serviceEpoch.get()) {
      Log.record("跳过前台服务拆卸：新服务已接管");
      return;
  }
  NotificationUtil.updateStatusText("支付宝前台服务被销毁");
  destroyHandler(true);
  FriendWatch.unload();
  Statistics.unload();
  ...
  if (epoch != serviceEpoch.get()) return;
  restartSelf(true);
  ```
- **问题原因**：
  `epoch` 检查与 `destroyHandler(true)` / `FriendWatch.unload()` / `Statistics.unload()` 之间**没有原子互斥**，且 `runInit(...)`（L954）锁的是实例 `this`，而 `destroyHandler(...)`（L1178）锁的是类对象 `ApplicationHook.class`：
  1. 若 `Sesame-ServiceDestroy` 刚通过第一次 `epoch` 检查、在进入 `destroyHandler(true)` 前被抢占，此时主线程触发新服务的 `Service.onCreate`（`serviceEpoch` 自增并启动 `Sesame-InitHandler` 跑完 `runInit`），随后 `Sesame-ServiceDestroy` 恢复执行 `destroyHandler(true)` 和 `unload()`，会把**新服务刚初始化好的全部状态拆掉**；且末尾第二次 `epoch` 检查又会拦住 `restartSelf(true)`，导致模块停摆。
  2. 若 `Sesame-ServiceDestroy` 刚释放 `destroyHandler(true)` 的锁，新服务的 `initializeHandler` 拿到锁后继续加载 `FriendWatch`/`Statistics`，旧线程随后执行的 `FriendWatch.unload()` / `Statistics.unload()` 仍可能清空新服务刚加载的数据。
- **修复建议**：
  将 `epoch` 二次校验、`destroyHandler(true)`、`FriendWatch.unload()`、`Statistics.unload()` 放入同一个 `synchronized (ApplicationHook.class)` 同步块中，并在进锁后立即再判一次 `if (epoch != serviceEpoch.get()) return;`（`NotificationUtil.updateStatusText` 可放在进锁前或 `epoch` 校验通过后）。
  - 若新服务已 `onCreate`，`serviceEpoch` 已自增，旧拆卸进锁后直接跳过；
  - 若旧拆卸先拿锁，新服务的 `initializeHandler -> destroyHandler(force)` 会等它彻底 `unload` 完毕再开始初始化，彻底消除交叉窗口。

---

## 三、边界情况与已知取舍（不影响主功能）

### 1. `H5RiskTrigger.intentExtras` 的 4096 字符截断上限
- **位置**：`app/src/main/java/io/github/aw1y2z/sesame/hook/H5RiskTrigger.java`（`intentExtras`，L136-L158）
- **现象**：对拼接的 extras 字符串设置了 `MAX_EXTRA_LEN = 512` 和总长 `MAX_EXTRAS_LEN = 4096`。由于 `Bundle` 底层 `ArrayMap` 按 key 字母序遍历，若容器 Intent 前面存在多个较长的字符串参数（每条最多 512 字符）把 4096 额度占满，`break` 可能截断排在后面的 `url=...` 参数。
- **影响**：概率较低，且即便 `startActivity` 漏掉，后续 `WebView.loadUrl` 钩子与 `PuzzleCaptchaSolver.armPassive` 仍会兜底捕获。
- **可选优化**：在 `intentExtras` 遍历字符串字段时，优先或仅拼接包含 `http` / 命中 `isRiskUrl` 的值，可避免无关长参数占满 4096 配额。

### 2. `MiniProgramHook` 的 `ClassLoader.loadClass` 60 秒超时撤下
- **位置**：`app/src/main/java/io/github/aw1y2z/sesame/hook/MiniProgramHook.java`（`DEFERRED_TTL_MS` / `expireDeferredIfStale`，L103、L559-L589）
- **现象**：开启「抓包记录」（默认关闭）后，若宿主进程启动 60 秒内未加载目标小程序网络类，监听会被自动撤下；60 秒后首次打开小程序会抓不到该次小程序网络包（重新开关抓包或重启可恢复）。
- **结论**：属于合理且明确的取舍（抓包仅作诊断用途，避免长期挂载在 `ClassLoader.loadClass` 热路径拖慢宿主导致 ANR）。

---

## 四、其余已确认无问题的改动

1. **前后台状态 200ms 缓存**（`ApplicationHook.java` `RealState` / `realBoolean`）：四个 hook 槽位相互独立，`originalBoolean` 返回 `null` 时不写缓存并走原兜底分支，主线程仍如实返回，无副作用。
2. **拼图开关迁移离主线程**（`AppConfig.java` `autoPuzzleSlider` 加 `volatile`、`PuzzleCaptchaSolver.isEnabled()`）：主线程无锁直读已迁移字段，未迁移时交由 `WORKER` 异步迁移、当次返回 `false`，下次 `arm` 即生效。
3. **`CaptchaTriggerStats.scanActivity()` 提前节流**：仅将原本 `record()` 的 30 秒去重提前到遍历视图树之前，不影响真正的验证码弹窗/滑块处理链路。

---

## 五、本次验证记录

- 回归脚本全部通过：
  - `python checks/check_anr_main_thread.py`
  - `python checks/check_puzzle_passive_scan.py`
  - `python checks/check_startup_threading.py`
  - `python checks/check_host_ui_io.py`
  - `python checks/audit_regressions/run.py`
  - `python checks/check_standalone_no_xposed_class.py`
- Debug 编译通过：
  - `java -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain :app:compileNormalDebugJavaWithJavac :app:compileNormalDebugKotlin --console=plain`（`BUILD SUCCESSFUL`）
- 未进行真机实测。
