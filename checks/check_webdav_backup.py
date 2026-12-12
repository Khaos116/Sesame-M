"""Compile production DAV/atomic-file/bundle code and JSON mapper setup; use only a loopback server.

Scope: per-scope timestamped backup/list/restore (bundle + legacy single JSON), whole-device
"本地覆盖云端" / "云端覆盖本地" sync over fixed per-account names (never deletes the accounts
another device backed up), shared name-map merge, and the usual URL/path/XML/size/auth rejections.
"""
from pathlib import Path
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util"
CACHE = Path.home() / ".gradle/caches/modules-2/files-2.1"


def jar(group, artifact, version=None):
    """Resolve from the Gradle cache; version=None takes the newest installed so dependency
    bumps in app/build.gradle do not break this check."""
    root = CACHE / group / artifact
    assert root.is_dir(), f"Missing installed dependency: {artifact}"
    def jars(name):
        return [path for path in (root / name).glob("*/*.jar")
                if not re.search(r"-(sources|javadoc)\.", path.name)]

    def order(name):
        return [int(part) if part.isdigit() else -1 for part in name.split(".")]

    if version is None:
        # 取最新的**带 jar**的版本：缓存里可能只解析过某个版本的 .pom/.module 而没下 jar
        # （Gradle 同步探测依赖时会留下这种目录），按目录名直接取最新会指向一个空版本。
        candidates = sorted((path.name for path in root.iterdir() if path.is_dir()),
                            key=order, reverse=True)
        version = next((name for name in candidates if jars(name)), None)
        assert version, f"Missing installed dependency: {artifact} (no jar in cache)"
    paths = jars(version)
    assert paths, f"Missing installed dependency: {artifact} {version}"
    return paths[0]


dependencies = [jar("com.squareup.okhttp3", "okhttp"), jar("com.squareup.okio", "okio-jvm")]
dependencies += [jar("com.fasterxml.jackson.core", name) for name in ("jackson-core", "jackson-databind", "jackson-annotations")]
kotlin = sorted((CACHE / "org.jetbrains.kotlin/kotlin-stdlib").glob("*/*/kotlin-stdlib-*.jar"), reverse=True)
dependencies.append(next(path for path in kotlin if "sources" not in path.name and "javadoc" not in path.name))

# 恢复/同步后的重载必须走带令牌的受控通道：宿主早已不注册裸广播 ...sesame.restart
webdav_ui = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixWebDavActivity.kt").read_text(encoding="utf-8")
assert "sendBroadcast(" not in webdav_ui, "裸 restart 广播已无接收器，必须走 HostBridge"
assert 'HostBridge.send(applicationContext, "reloadConfig", null, null, false)' in webdav_ui
assert 'HostBridge.send(applicationContext, "restart", null, null, false)' in webdav_ui
# restart 有 10 秒频控：整机拉取只能发一次，不能按账号循环发
assert "forEach { reload(" not in webdav_ui
assert webdav_ui.count('"restart"') == 2, "单范围恢复 + 整机同步各一处 restart"
assert "ApplicationHook" not in webdav_ui
assert "fun probe(" in webdav_ui

# 账号目录名的字符集与长度必须和 AccountFolderName.isValidUid 一致，否则长 uid 的账号永远不同步
import re as _re
folder = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/AccountFolderName.java").read_text(encoding="utf-8")
dav_src = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java").read_text(encoding="utf-8")
uid_pattern = _re.search(r'isValidUid\(String uid\)\s*\{\s*return[^;]*matches\("([^"]+)"\)', folder).group(1)
assert f'matches("{uid_pattern}")' in dav_src,     f"WebDavBackup.isAccountId 的正则与 AccountFolderName.isValidUid ({uid_pattern}) 不一致"

code = r'''
import io.github.aw1y2z.sesame.util.WebDavBackup;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class WebDavCheck {
    interface Attempt { void run() throws Exception; }
    static void rejected(Attempt work) throws Exception {
        try { work.run(); throw new AssertionError("unexpected success"); } catch (IOException expected) { }
    }
    static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    static String bundleEntry(byte[] packed, String entry) throws Exception {
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new ByteArrayInputStream(packed), StandardCharsets.UTF_8)) {
            java.util.zip.ZipEntry current;
            while ((current = in.getNextEntry()) != null) {
                if (current.getName().equals(entry)) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return null;
    }
    static byte[] bundle(Map<String, String> entries) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));
                zip.write(bytes(entry.getValue())); zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
    static final String OLD = "{\"modelFieldsMap\":{\"BaseModel\":{\"enable\":{\"value\":false}}}}";
    static final String NEW = "{\"modelFieldsMap\":{\"BaseModel\":{\"enable\":{\"value\":true}}}}";
    public static void main(String[] args) throws Exception {
        File root = new File(args[0]);
        File account = WebDavBackup.configFile(root, "2088");
        account.getParentFile().mkdirs(); Files.write(account.toPath(), bytes(OLD));
        // 名称映射与当日状态同目录：映射要进整包，嵌套的状态文件必须被排除
        File accountDir = account.getParentFile();
        Files.write(new File(accountDir, "gameCenterMallItem.json").toPath(), bytes("{\"SKU1\":\"加饭卡\"}"));
        Files.write(new File(accountDir, "status.json").toPath(), bytes("{\"a\":{\"b\":1}}"));
        Files.write(new File(accountDir, "AutoBlackList.json").toPath(), bytes("{\"X|y|z\":\"1;2;3\"}"));
        Files.write(new File(root, "tree.json").toPath(), bytes("{\"T1\":\"古树\"}"));
        File other = WebDavBackup.configFile(root, "3077");
        other.getParentFile().mkdirs(); Files.write(other.toPath(), bytes(NEW));
        rejected(() -> WebDavBackup.configFile(root, "../outside"));
        rejected(() -> WebDavBackup.configFile(root, "2088/other"));
        rejected(() -> new WebDavBackup("file:///tmp", "", "", true));
        rejected(() -> new WebDavBackup("http://localhost/dav", "", "", false));
        rejected(() -> new WebDavBackup("https://u:p@localhost/dav", "", "", false));
        rejected(() -> new WebDavBackup("https://localhost/dav?token=secret", "", "", false));
        rejected(() -> new WebDavBackup("https://localhost/dav#secret", "", "", false));
        rejected(() -> new WebDavBackup("https://localhost/dav", "bad:user", "secret", false));
        Map<String, byte[]> files = new ConcurrentHashMap<>();
        AtomicReference<String> mode = new AtomicReference<>("");
        AtomicInteger requestCount = new AtomicInteger();
        CountDownLatch pending = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService workers = Executors.newCachedThreadPool(); server.setExecutor(workers);
        server.createContext("/dav/", exchange -> {
            requestCount.incrementAndGet();
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            assert "Basic dXNlcjpzZWNyZXQ=".equals(auth);
            assert exchange.getRequestURI().getQuery() == null;
            String name = exchange.getRequestURI().getPath().substring(5);
            byte[] body = new byte[0]; int status = 200;
            try {
                if (mode.get().equals("slow")) { pending.countDown(); Thread.sleep(3000); }
                if (mode.get().equals("failure")) { status = 401; body = bytes("secret should never show"); }
                else if (mode.get().equals("redirect")) { status = 302; exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + server.getAddress().getPort() + "/trap"); }
                else if (exchange.getRequestMethod().equals("PUT")) {
                    // 历史快照必须带 If-None-Match 防覆盖；同步用的固定名必须不带，才能覆盖
                    boolean sync = name.contains("-sync-");
                    assert sync == (exchange.getRequestHeaders().getFirst("If-None-Match") == null);
                    assert sync || "*".equals(exchange.getRequestHeaders().getFirst("If-None-Match"));
                    files.put(name, exchange.getRequestBody().readAllBytes()); status = 201;
                } else if (exchange.getRequestMethod().equals("GET")) body = files.getOrDefault(name, bytes(NEW));
                else {
                    assert exchange.getRequestMethod().equals("PROPFIND");
                    assert "1".equals(exchange.getRequestHeaders().getFirst("Depth"));
                    status = 207;
                    StringBuilder xml = new StringBuilder("<d:multistatus xmlns:d='DAV:'>");
                    for (String n : files.keySet()) xml.append("<d:response><d:href>/dav/").append(n).append("</d:href></d:response>");
                    String good = "Sesame-M-2088-20261007111111111-config_v2.json";
                    xml.append("<d:response><d:href>http://example.com/dav/").append(good).append("</d:href></d:response>");
                    xml.append("<d:response><d:href>/outside/").append(good).append("</d:href></d:response>");
                    xml.append("<d:response><d:href>/dav/../").append(good).append("</d:href></d:response>");
                    xml.append("<d:response><d:href>/dav/").append(good).append("</d:href><d:collection/></d:response>");
                    xml.append("</d:multistatus>");
                    body = bytes(xml.toString());
                    if (mode.get().equals("xxe")) body = bytes("<!DOCTYPE x [<!ENTITY external SYSTEM 'file:///secret'>]><d:multistatus xmlns:d='DAV:'>&external;</d:multistatus>");
                    if (mode.get().equals("xml")) body = bytes("<html/>");
                    if (mode.get().equals("large")) body = new byte[1024 * 1024 + 1];
                    if (mode.get().equals("chunked-large")) { body = new byte[1024 * 1024 + 1]; exchange.sendResponseHeaders(status, 0); exchange.getResponseBody().write(body); return; }
                }
                exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
                if (body.length > 0) exchange.getResponseBody().write(body);
            } catch (Exception ignored) { } finally { exchange.close(); }
        });
        server.createContext("/trap", exchange -> { throw new AssertionError("redirect followed, credentials leaked"); });
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/dav/";
        try {
            WebDavBackup dav = new WebDavBackup(endpoint, "user", "secret", true);
            // 业务配置上传整包：config_v2.json + 名称映射，嵌套状态与运行期账本不在内
            String packedName = dav.upload(root, "2088");
            assert packedName.matches("Sesame-M-2088-[0-9]{17}-config\\.zip");
            byte[] packed = files.get(packedName);
            assert bundleEntry(packed, "config_v2.json").equals(OLD);
            assert bundleEntry(packed, "account/gameCenterMallItem.json").contains("加饭卡");
            assert bundleEntry(packed, "shared/tree.json").contains("古树");
            assert bundleEntry(packed, "account/status.json") == null;
            assert bundleEntry(packed, "account/AutoBlackList.json") == null;
            assert bundleEntry(packed, "account/config_v2.json") == null;
            // 旧版备份（单个 config_v2.json）仍可列出与恢复
            String name = "Sesame-M-2088-20261007111111112-config_v2.json";
            files.put(name, bytes(OLD));
            files.put("Sesame-M-9999-20261007111111111-config_v2.json", bytes(NEW));
            files.put("Sesame-M-app-20261007111111111-appConfig.json", bytes("{\"newUI\":true,\"toastOffsetY\":0,\"agreementVersion\":3,\"agreementAcceptedAt\":1764800000000}"));
            assert new HashSet<>(dav.list("2088")).equals(Set.of(name, packedName));
            assert dav.list("9999").size() == 1 && dav.list("app").size() == 1;
            rejected(() -> dav.restore(root, "2088", "../outside.json"));
            rejected(() -> dav.restore(root, "2088", "Sesame-M-9999-20261007111111111-config_v2.json"));
            assert Files.readString(account.toPath()).equals(OLD);
            files.put(name, bytes(NEW)); File prev = dav.restore(root, "2088", name);
            assert Files.readString(account.toPath()).equals(NEW) && Files.readString(prev.toPath()).equals(OLD);
            for (byte[] invalid : List.of(bytes("{"), bytes("{\"modelFieldsMap\":[]} "), bytes("{\"newUI\":true}"),
                    bytes("{\"modelFieldsMap\":{}} {}"), new byte[]{(byte)0xc3, (byte)0x28}, new byte[WebDavBackup.MAX_CONFIG_BYTES + 1])) {
                files.put(name, invalid); rejected(() -> dav.restore(root, "2088", name));
                assert Files.readString(account.toPath()).equals(NEW) && Files.readString(prev.toPath()).equals(OLD);
            }
            files.put(name, bytes(OLD));
            Files.delete(prev.toPath()); Files.createDirectory(prev.toPath());
            rejected(() -> dav.restore(root, "2088", name)); assert Files.readString(account.toPath()).equals(NEW);
            Files.delete(prev.toPath());
            // 整包恢复：写本账号的配置与映射，共享映射磁盘已有的键优先，其它账号不动
            Files.write(new File(root, "tree.json").toPath(), bytes("{\"T1\":\"本机古树\"}"));
            files.put(packedName, bundle(new LinkedHashMap<>(Map.of(
                    "config_v2.json", OLD,
                    "account/gameCenterMallItem.json", "{\"SKU1\":\"加饭卡\",\"SKU2\":\"篱笆卡\"}",
                    "shared/tree.json", "{\"T1\":\"远端古树\",\"T2\":\"新古树\"}"))));
            File bundlePrev = dav.restore(root, "2088", packedName);
            assert Files.readString(account.toPath()).equals(OLD);
            assert Files.readString(bundlePrev.toPath()).equals(NEW);
            assert Files.readString(new File(accountDir, "gameCenterMallItem.json").toPath()).contains("篱笆卡");
            String tree = Files.readString(new File(root, "tree.json").toPath());
            assert tree.contains("本机古树") && tree.contains("新古树") && !tree.contains("远端古树");
            assert Files.readString(other.toPath()).equals(NEW);
            assert Files.readString(new File(accountDir, "status.json").toPath()).equals("{\"a\":{\"b\":1}}");
            // 整包里的非法条目：整包拒绝，配置与映射都不动
            for (byte[] invalid : List.of(
                    bundle(new LinkedHashMap<>()),
                    bundle(new LinkedHashMap<>(Map.of("config_v2.json", OLD, "../escape.json", "{}"))),
                    bundle(new LinkedHashMap<>(Map.of("config_v2.json", OLD, "shared/a/b.json", "{}"))),
                    bundle(new LinkedHashMap<>(Map.of("config_v2.json", OLD, "shared/status.json", "{}"))),
                    bundle(new LinkedHashMap<>(Map.of("config_v2.json", OLD, "shared/tree.json", "{\"T1\":{\"x\":{\"y\":1}}}"))),
                    bundle(new LinkedHashMap<>(Map.of("config_v2.json", OLD, "shared/tree.json", "{\"T1\":[1]}"))),
                    bundle(new LinkedHashMap<>(Map.of("config_v2.json", "{\"modelFieldsMap\":[]}"))))) {
                files.put(packedName, invalid); rejected(() -> dav.restore(root, "2088", packedName));
                assert Files.readString(account.toPath()).equals(OLD);
                assert Files.readString(new File(root, "tree.json").toPath()).contains("本机古树");
            }
            // 好友表那种一层嵌套（UserEntity）是合法映射，必须能恢复
            files.put(packedName, bundle(new LinkedHashMap<>(Map.of("config_v2.json", OLD,
                    "account/friend.json", "{\"U1\":{\"userId\":\"U1\",\"nickName\":\"小明\"}}"))));
            dav.restore(root, "2088", packedName);
            assert Files.readString(new File(accountDir, "friend.json").toPath()).contains("小明");
            files.put(name, bytes(OLD));
            String app = "Sesame-M-app-20261007111111111-appConfig.json";
            files.put(app, bytes("{\"newUI\":true,\"darkMode\":[]}"));
            rejected(() -> dav.restore(root, "app", app));
            // 真实 appConfig.json：同意过协议就带 agreementVersion/agreementAcceptedAt 两个数值字段，
            // 校验只放过 toastOffsetY 的话上传、恢复、整机同步全都报「全局配置字段类型无效」
            files.put(app, bytes("{\"newUI\":false,\"toastOffsetY\":12,\"agreementVersion\":3,\"agreementAcceptedAt\":1764800000000}"));
            dav.restore(root, "app", app);
            assert Files.readString(WebDavBackup.configFile(root, "app").toPath()).contains("false");
            // 字符串、小数、嵌套仍然拒绝
            for (String bad : List.of("{\"newUI\":true,\"agreementVersion\":\"3\"}",
                    "{\"newUI\":true,\"agreementAcceptedAt\":1.5}",
                    "{\"newUI\":true,\"agreementVersion\":{\"a\":1}}")) {
                files.put(app, bytes(bad)); rejected(() -> dav.restore(root, "app", app));
            }
            for (String failure : List.of("failure", "redirect", "xxe", "xml", "large", "chunked-large")) {
                mode.set(failure); int count = requestCount.get(); rejected(() -> dav.list("2088")); assert requestCount.get() == count + 1;
            }
            // 整机同步：推送只覆盖本机存在的范围，云端别的账号（另一台手机备份的 B）不动
            mode.set("");
            Files.write(account.toPath(), bytes(OLD));
            Files.write(WebDavBackup.configFile(root, "app").toPath(), bytes("{\"newUI\":true,\"toastOffsetY\":0,\"agreementVersion\":3,\"agreementAcceptedAt\":1764800000000}"));
            // 单范围上传同样要吃下带数值字段的真实 appConfig.json（算在 remoteBefore 之前）
            dav.upload(root, "app");
            // 测试连接：只发一次 PROPFIND，不写任何文件
            int probeBefore = files.size();
            assert dav.probe() == files.size();
            assert files.size() == probeBefore;
            for (String failure : List.of("failure", "redirect", "xml")) {
                mode.set(failure); rejected(() -> dav.probe());
            }
            mode.set("");
            files.put(WebDavBackup.syncName("4199"), bundle(new LinkedHashMap<>(Map.of("config_v2.json", NEW))));
            // config/ 下的每个目录都要同步，哪怕还没有 config_v2.json（新账号首轮只有名称映射）
            File mapsOnly = new File(new File(root, "config"), "5120");
            mapsOnly.mkdirs();
            Files.write(new File(mapsOnly, "friend.json").toPath(),
                    bytes("{\"U1\":{\"userId\":\"U1\",\"nickName\":\"小明\",\"friendStatus\":1}}"));
            // 完全空的目录不占云端文件，也不算失败
            new File(new File(root, "config"), "6033").mkdirs();
            int remoteBefore = files.size();
            Set<String> pushed = new HashSet<>(dav.pushAll(root));
            assert pushed.equals(Set.of("app", "2088", "3077", "5120")) : pushed;
            assert files.size() == remoteBefore + 4;
            assert bundleEntry(files.get(WebDavBackup.syncName("5120")), "config_v2.json") == null;
            assert bundleEntry(files.get(WebDavBackup.syncName("5120")), "account/friend.json").contains("小明");
            // 本机没有 4199：推送完全没碰它
            assert bundleEntry(files.get(WebDavBackup.syncName("4199")), "config_v2.json").equals(NEW);
            assert bundleEntry(files.get(WebDavBackup.syncName("4199")), "shared/tree.json") == null;
            assert bundleEntry(files.get(WebDavBackup.syncName("2088")), "config_v2.json").equals(OLD);
            assert bundleEntry(files.get(WebDavBackup.syncName("2088")), "account/gameCenterMallItem.json") != null;
            assert new String(files.get(WebDavBackup.syncName("app")), StandardCharsets.UTF_8).contains("agreementVersion");
            // 固定名可重复覆盖（没有 If-None-Match 拦截），不会越积越多
            Files.write(account.toPath(), bytes(NEW));
            dav.pushAll(root); assert files.size() == remoteBefore + 4;
            assert bundleEntry(files.get(WebDavBackup.syncName("2088")), "config_v2.json").equals(NEW);
            // 拉取覆盖本地：云端多出来的 4199 在本机建出目录，本机原配置留 .prev.json
            Files.write(account.toPath(), bytes(OLD));
            Files.delete(new File(mapsOnly, "friend.json").toPath());
            Set<String> pulled = new HashSet<>(dav.pullAll(root));
            assert pulled.equals(Set.of("app", "2088", "3077", "4199", "5120")) : pulled;
            // 只有映射的整包：映射照样写回，不要求包里有 config_v2.json
            assert Files.readString(new File(mapsOnly, "friend.json").toPath()).contains("小明");
            assert !WebDavBackup.configFile(root, "5120").exists();
            assert Files.readString(account.toPath()).equals(NEW);
            assert Files.readString(new File(accountDir, "config_v2.prev.json").toPath()).equals(OLD);
            assert Files.readString(WebDavBackup.configFile(root, "4199").toPath()).equals(NEW);
            // 拉取是「先全部下载校验，再统一落盘」：某个范围的云端文件坏掉时本地一个字节都不动
            Files.write(account.toPath(), bytes(OLD));
            Files.write(WebDavBackup.configFile(root, "4199").toPath(), bytes(OLD));
            byte[] goodSync = files.get(WebDavBackup.syncName("4199"));
            files.put(WebDavBackup.syncName("4199"), bytes("not a zip"));
            rejected(() -> dav.pullAll(root));
            assert Files.readString(account.toPath()).equals(OLD);
            assert Files.readString(WebDavBackup.configFile(root, "4199").toPath()).equals(OLD);
            files.put(WebDavBackup.syncName("4199"), goodSync);
            // 注入的字段反序列化校验：字段值类型坏掉的整包必须在落盘前被拦住（本地一个字节不动）
            Files.write(account.toPath(), bytes(OLD));
            byte[] good2088 = files.get(WebDavBackup.syncName("2088"));
            files.put(WebDavBackup.syncName("2088"),
                    bundle(new LinkedHashMap<>(Map.of("config_v2.json", "{\"modelFieldsMap\":{\"broken\":42}}"))));
            WebDavBackup.setConfigCheck(json -> {
                if (json.contains("\"broken\":42")) throw new IOException("配置字段类型无效");
            });
            rejected(() -> dav.pullAll(root));
            assert Files.readString(account.toPath()).equals(OLD);
            files.put(packedName, bundle(new LinkedHashMap<>(Map.of("config_v2.json", "{\"modelFieldsMap\":{\"broken\":42}}"))));
            rejected(() -> dav.restore(root, "2088", packedName));
            assert Files.readString(account.toPath()).equals(OLD);
            WebDavBackup.setConfigCheck(null);
            files.put(WebDavBackup.syncName("2088"), good2088);
            Files.write(account.toPath(), bytes(NEW));
            mode.set(""); WebDavBackup cancelled = new WebDavBackup(endpoint, "user", "secret", true);
            cancelled.cancel(); int count = requestCount.get(); rejected(() -> cancelled.upload(root, "2088")); assert requestCount.get() == count;
            mode.set("slow"); WebDavBackup live = new WebDavBackup(endpoint, "user", "secret", true);
            ExecutorService caller = Executors.newSingleThreadExecutor();
            Future<?> task = caller.submit(() -> { try { rejected(() -> live.restore(root, "2088", name)); } catch (Exception e) { throw new RuntimeException(e); } });
            assert pending.await(3, TimeUnit.SECONDS); live.cancel(); task.get(3, TimeUnit.SECONDS); caller.shutdownNow();
            assert Files.readString(account.toPath()).equals(NEW);
            System.out.println("PASS WebDAV: bundle/legacy PUT/list/GET/restore, whole-device push/pull without deleting remote accounts, shared-map merge and account isolation, snapshot failure, scope isolation, invalid URL/path/UTF-8/JSON/XML, response bounds, redirect/auth safety and cancellation");
        } finally { server.stop(0); workers.shutdownNow(); }
    }
}
'''

ui = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixWebDavActivity.kt").read_text(encoding="utf-8")
assert "ApplicationHook" not in ui and "Xposed" not in ui
# 密码按用户要求存本机私有 SharedPreferences（"webdav"），不能进业务配置文件或整包。
assert 'putString("password", c.password)' in ui and 'getString("password", "")' in ui
assert 'remove("password")' in ui, "必须留一个清除已保存密码的入口"
# 纯展示体必须能脱离 Activity 预览：状态走参数，动作走 WebDavActions 的默认空实现
assert "private fun WebDavBody(" in ui and "class WebDavActions(" in ui
assert "@Preview(" in ui and "actions = WebDavActions())" in ui
# 操作期间表单不许整段消失：结果卡片在表单上方，按钮只是禁用
assert "if (busy) {" in ui and "enabled = !busy" in ui
assert "if (!busy) {" not in ui, "表单不能再按 busy 整段换掉，否则操作完滚动位置回到顶部"
assert ui.index("if (message.isNotEmpty())") < ui.index("label = \"已存在的 WebDAV 目录 URL\""), "结果要显示在表单上方"
assert "PasswordVisualTransformation()" in ui
assert 'getSharedPreferences("webdav"' in ui
field = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java").read_text(encoding="utf-8")
assert "SharedPreferences" not in field, "客户端不碰 SharedPreferences，密码只由页面保存"
# 整包的上限由 ConfigBundle 决定（16 MiB）：卡在单文件时期的 2 MiB 会让好友表大的账号整机上传中断
assert "ConfigBundle.MAX_TOTAL_BYTES" in field and "超过 2 MiB：" not in field, \
    "整包传输上限必须跟 ConfigBundle 一致，不能沿用单文件的 2 MiB"
assert 'return "app".equals(scope) ? MAX_CONFIG_BYTES : ConfigBundle.MAX_TOTAL_BYTES;' in field, \
    "app 范围仍是单个 JSON，上限不变"
# 写盘循环里的取消也必须走 IOException 分支，提示里带上已覆盖的范围，否则界面漏发重载
# [1] 是 pushAll，[2] 才是 pullAll 的写盘循环
write_loop = field.split("List<String> done = new ArrayList<>();")[2].split("return done;")[0]
assert write_loop.index("try {") < write_loop.index("checkCancelled()"), \
    "取消检查要放进 try：前面的范围已经落盘，提示必须带「已覆盖本地」"
assert "已覆盖本地：" in write_loop
# 目录里文件多（长期用带时间戳的上传备份）不该把 pullAll/probe/list 全卡死
assert "responses.getLength() > 5000" in field, "1000 太容易撞到，共享目录会直接不可用"
# 字段反序列化校验由 UI 注入：util 层不依赖 data.ModelFields，但拉取/恢复必须调它
assert "interface ConfigCheck" in field and field.count("deepCheck(") >= 4, \
    "pullAll 与 restore 的整包/单文件路径都要过字段校验"
assert "data.ModelFields" not in field and "import io.github.aw1y2z.sesame.data" not in field, \
    "util 层不能依赖 data（独立进程与隔离回归都会被拖进来）"
assert "WebDavBackup.setConfigCheck" in webdav_ui and "ConfigV2.requireFieldsDeserializable" in webdav_ui, \
    "页面必须注入校验，否则 WebDAV 拉取只有形态校验"
config_v2 = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/data/ConfigV2.java").read_text(encoding="utf-8")
assert "public static void requireFieldsDeserializable(" in config_v2 and "ModelFields>>() {" in config_v2, \
    "字段校验只构造临时 Map，不能动已注册的模型"
assert "setModelFieldsMap" not in config_v2.split("requireFieldsDeserializable(")[1].split("\n    public static synchronized ConfigV2 load(")[0]
bundle = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/ConfigBundle.java").read_text(encoding="utf-8")
assert "webdav" not in bundle, "WebDAV 凭据不得进配置整包"
# 结果既要弹一次 Toast，也要留在页面上（表单上方的卡片里），操作完不清掉
assert "ToastUtil.show" in ui and "private fun finish(" in ui
# 同步结果一个范围一行
assert 'joinToString("' + chr(92) + 'n")' in ui
# 两个整机同步按钮上下排列、各自通栏，不再左右并排
for label in ('"本地配置覆盖到云端"', '"拉取云端配置覆盖本地"', '"测试连接"'):
    index = ui.index("TextButton(text = " + label)
    assert "fillMaxWidth()" in ui[index:index + 260], label
assert "ConfirmDialog(" in ui and 'mutableStateOf<String?>(null)' in ui
assert "不会删除或改写其它账号的配置" in ui
assert "appConfig.json" in ui, "拉取确认弹窗要说明云端 app 范围会覆盖本机全局设置与协议同意记录"
assert '"本地配置覆盖到云端"' in ui and '"拉取云端配置覆盖本地"' in ui
assert "activity.sync(c.url, c.username, c.password, c.allowHttp, push)" in ui
assert "actions.onSync(creds, push)" in ui
assert "syncDirection = null" in ui
with tempfile.TemporaryDirectory(prefix="sesame-webdav-") as directory:
    path = Path(directory)
    source = path / "WebDavCheck.java"
    source.write_text(code, encoding="utf-8")
    original = (SRC / "JsonUtil.java").read_text(encoding="utf-8")
    mapper = original[original.index("    private static final ObjectMapper MAPPER"):original.index("    public static String toJsonString")]
    excerpt = path / "JsonUtil.java"
    excerpt.write_text("package io.github.aw1y2z.sesame.util;\nimport com.fasterxml.jackson.databind.*;\n"
                       "import com.fasterxml.jackson.core.*;\nimport com.fasterxml.jackson.databind.type.TypeFactory;\n"
                       "import com.fasterxml.jackson.annotation.JsonInclude;\nimport java.text.SimpleDateFormat;\n"
                       "import java.util.TimeZone;\npublic class JsonUtil {\n" + mapper + "}\n", encoding="utf-8")
    cp = os.pathsep.join(map(str, dependencies))
    env = dict(os.environ, JAVA_TOOL_OPTIONS="-Xms16m -Xmx192m")
    subprocess.run(["javac", "-encoding", "UTF-8", "-cp", cp, "-d", directory, str(source),
                    str(excerpt), *[str(SRC / name) for name in ("WebDavBackup.java", "AtomicConfigFile.java", "ConfigBundle.java")]], check=True, env=env)
    subprocess.run(["java", "-ea", "-cp", directory + os.pathsep + cp, "WebDavCheck", str(path / "data")], check=True, env=env)
