package io.github.aw1y2z.sesame.util;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import okhttp3.Call;
import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/** Manual transfers of M's exported JSON; remote paths never become local paths. */
public final class WebDavBackup {
    public static final int MAX_CONFIG_BYTES = 2 * 1024 * 1024;

    /**
     * {@code config_v2.json} 的字段反序列化校验。
     * <p>「字段值类型能否还原成 ModelFields」要靠 {@code data} 层，util 不依赖它
     * （独立进程与隔离回归都不该被拖进来），所以由 UI 注入；没注入时只做形态校验。
     * 不做这道校验的后果：坏配置覆盖本地后 {@code ConfigV2.load()} 会走重置兜底，把原配置冲掉。
     */
    public interface ConfigCheck {
        void check(String configJson) throws IOException;
    }

    private static volatile ConfigCheck configCheck;

    public static void setConfigCheck(ConfigCheck check) {
        configCheck = check;
    }

    private static void deepCheck(String configJson) throws IOException {
        ConfigCheck check = configCheck;
        if (check != null && configJson != null) check.check(configJson);
    }

    /** 该范围的传输上限：整包走 ConfigBundle 的 16 MiB，app 范围仍是单个 JSON 的 2 MiB */
    private static int limitOf(String scope) {
        return "app".equals(scope) ? MAX_CONFIG_BYTES : ConfigBundle.MAX_TOTAL_BYTES;
    }
    private final HttpUrl directory;
    private final String authorization;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build();
    private Call active;
    private boolean cancelled;

    public WebDavBackup(String url, String username, String password, boolean allowHttp) throws IOException {
        HttpUrl parsed = HttpUrl.parse(url == null ? "" : url.trim());
        if (parsed == null || (!parsed.isHttps() && !allowHttp) || !parsed.username().isEmpty()
                || !parsed.password().isEmpty() || parsed.query() != null || parsed.fragment() != null) {
            throw new IOException("请输入 HTTPS WebDAV 目录；HTTP 需单独允许，地址不能带账号、查询或片段");
        }
        directory = parsed.newBuilder().encodedPath(parsed.encodedPath().replaceAll("/+$", "") + "/").build();
        String user = username == null ? "" : username;
        String pass = password == null ? "" : password;
        if (user.contains(":") || user.contains("\r") || user.contains("\n")) throw new IOException("用户名无效");
        authorization = user.isEmpty() && pass.isEmpty() ? null : Credentials.basic(user, pass, StandardCharsets.UTF_8);
    }

    public synchronized void cancel() {
        cancelled = true;
        if (active != null) active.cancel();
    }

    private synchronized void checkCancelled() throws IOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
    }

    /**
     * 账号目录名是否合法。字符集与长度必须与 {@code AccountFolderName.isValidUid}（1..128）一致：
     * 收窄过的话，长度在 81..128 的目录在磁盘上是合法账号，却会被 {@code localScopes} 静默跳过，
     * 这个账号在云端永远是空的。
     */
    public static boolean isAccountId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,128}") && !id.equals("default") && !id.equals("app");
    }

    private static void requireScope(String scope) throws IOException {
        if (!"app".equals(scope) && !"default".equals(scope) && !isAccountId(scope)) throw new IOException("账号范围无效");
    }

    public static File configFile(File root, String scope) throws IOException {
        requireScope(scope);
        root = root.getCanonicalFile();
        File target = "app".equals(scope) ? new File(root, "appConfig.json")
                : "default".equals(scope) ? new File(root, "config_v2.json")
                : new File(new File(new File(root, "config"), scope), "config_v2.json");
        if (!target.getCanonicalFile().equals(target.getAbsoluteFile())) throw new IOException("配置路径无效");
        return target;
    }

    /** 业务配置上传整包（config_v2.json + 选项名称映射）；全局 App 设置仍是单个 JSON */
    private static String suffix(String scope) {
        return "app".equals(scope) ? "appConfig.json" : "config.zip";
    }

    /** 2026-12 前的备份只有 config_v2.json，列表与恢复仍要认它 */
    private static String legacySuffix(String scope) {
        return "app".equals(scope) ? "appConfig.json" : "config_v2.json";
    }

    private static boolean matches(String name, String scope) {
        String prefix = "Sesame-M-" + java.util.regex.Pattern.quote(scope) + "-[0-9]{17}-";
        return name.matches(prefix + java.util.regex.Pattern.quote(suffix(scope)))
                || name.matches(prefix + java.util.regex.Pattern.quote(legacySuffix(scope)));
    }

    /** 账号数据目录：名称映射与 config_v2.json 同级；「默认」配置落在主目录 */
    private static File accountDirectory(File root, String scope) throws IOException {
        requireScope(scope);
        root = root.getCanonicalFile();
        File directory = "app".equals(scope) || "default".equals(scope) ? root
                : new File(new File(root, "config"), scope);
        if (!directory.getCanonicalFile().equals(directory.getAbsoluteFile())) throw new IOException("配置路径无效");
        return directory;
    }

    public String upload(File root, String scope) throws IOException {
        checkCancelled();
        byte[] bytes = pack(root, scope);
        SimpleDateFormat timestamp = new SimpleDateFormat("yyyyMMddHHmmssSSS", Locale.ROOT);
        timestamp.setTimeZone(TimeZone.getTimeZone("GMT+8"));
        String name = "Sesame-M-" + scope + "-" + timestamp.format(new Date()) + "-" + suffix(scope);
        exchange("PUT", directory.newBuilder().addPathSegment(name).build(), bytes, limitOf(scope));
        return name;
    }

    /** 同步用的固定文件名：一个账号一个文件，推送即覆盖同名文件，不动其它文件 */
    public static String syncName(String scope) throws IOException {
        requireScope(scope);
        return "Sesame-M-" + scope + "-sync-" + suffix(scope);
    }

    private static String syncScope(String name) {
        if (name == null || !name.startsWith("Sesame-M-") || !name.contains("-sync-")) return null;
        String middle = name.substring("Sesame-M-".length(), name.lastIndexOf("-sync-"));
        String tail = name.substring(name.lastIndexOf("-sync-") + "-sync-".length());
        if (middle.isEmpty() || !middle.equals(middle.trim())) return null;
        if (!"app".equals(middle) && !"default".equals(middle) && !isAccountId(middle)) return null;
        return tail.equals(suffix(middle)) ? middle : null;
    }

    /**
     * 本机实际存在的范围：全局 App 设置、「默认」配置，以及 {@code config/} 下的每一个账号目录。
     * <p>账号目录只要存在就算，哪怕里面还没有 {@code config_v2.json}（新账号首轮只有名称映射），
     * 否则这个账号在云端永远是空的。
     */
    public static List<String> localScopes(File root) throws IOException {
        List<String> scopes = new ArrayList<>();
        if (configFile(root, "app").isFile()) scopes.add("app");
        if (configFile(root, "default").isFile()) scopes.add("default");
        File[] accounts = new File(root.getCanonicalFile(), "config").listFiles();
        if (accounts != null) {
            List<String> ids = new ArrayList<>();
            for (File account : accounts) {
                if (account.isDirectory() && isAccountId(account.getName())) ids.add(account.getName());
            }
            Collections.sort(ids);
            scopes.addAll(ids);
        }
        return scopes;
    }

    /**
     * 本地配置覆盖到云端：只上传本机存在的范围，一个范围一个固定名文件，整体覆盖同名文件。
     * 云端有、本机没有的账号（例如另一台手机备份的 B）原封不动，全程不发 DELETE。
     */
    public List<String> pushAll(File root) throws IOException {
        checkCancelled();
        List<String> scopes = localScopes(root);
        if (scopes.isEmpty()) throw new IOException("本机没有可上传的配置");
        List<String> done = new ArrayList<>();
        for (String scope : scopes) {
            checkCancelled();
            if (!hasContent(root, scope)) continue;
            byte[] bytes = pack(root, scope);
            exchange("PUT", directory.newBuilder().addPathSegment(syncName(scope)).build(),
                    bytes, limitOf(scope), true);
            done.add(scope);
        }
        if (done.isEmpty()) throw new IOException("本机没有可上传的配置");
        return done;
    }

    /**
     * 拉取云端配置覆盖本地：按云端固定名文件逐个落盘，本机缺的账号目录会建出来。
     * 覆盖前仍对每个 config_v2.json 留 .prev.json 快照。
     */
    public List<String> pullAll(File root) throws IOException {
        List<String> scopes = new ArrayList<>();
        for (String name : listAll()) {
            String scope = syncScope(name);
            if (scope != null && !scopes.contains(scope)) scopes.add(scope);
        }
        if (scopes.isEmpty()) throw new IOException("云端没有同步文件，请先在任一设备上传");
        Collections.sort(scopes);
        // 先把所有范围下载并校验完再统一落盘：中途网络断开或某个范围格式不对时，
        // 本地还是原样，不会留下「一半账号被覆盖、一半没覆盖」的状态。
        java.util.LinkedHashMap<String, byte[]> payloads = new java.util.LinkedHashMap<>();
        for (String scope : scopes) {
            checkCancelled();
            byte[] bytes = exchange("GET", directory.newBuilder().addPathSegment(syncName(scope)).build(),
                    null, limitOf(scope));
            if ("app".equals(scope)) validate(bytes, scope);
            else {
                // 只看 PK 魔数不够：内部 JSON 坏掉要在落盘前就发现，否则前面的账号已经被覆盖
                if (!ConfigBundle.isBundle(bytes)) throw new IOException("云端 " + scope + " 的同步文件格式无效");
                ConfigBundle.validate(bytes);
                // 字段值类型损坏也要在落盘前拦住，与设置页本地导入同一套校验
                deepCheck(ConfigBundle.configOf(bytes));
            }
            payloads.put(scope, bytes);
        }
        List<String> done = new ArrayList<>();
        for (java.util.Map.Entry<String, byte[]> entry : payloads.entrySet()) {
            String scope = entry.getKey();
            File target = configFile(root, scope);
            File parent = target.getParentFile();
            try {
                // 取消也要走下面的 catch：前面的范围已经落盘，提示里必须带上都有谁
                checkCancelled();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("无法创建账号目录 " + scope);
                }
                if ("app".equals(scope)) commit(target, validate(entry.getValue(), scope));
                else commitBundle(entry.getValue(), root, scope, target);
            } catch (IOException e) {
                // 写盘阶段失败：前面的范围已经覆盖了，必须让调用方知道都有谁，否则界面会漏发重载。
                if (done.isEmpty()) throw e;
                throw new IOException(e.getMessage() + "；已覆盖本地：" + join(done) + "，请重启支付宝");
            }
            done.add(scope);
        }
        return done;
    }

    private static String join(List<String> scopes) {
        StringBuilder text = new StringBuilder();
        for (String scope : scopes) {
            if (text.length() > 0) text.append("、");
            text.append(scope);
        }
        return text.toString();
    }

    /** 打包一个范围的上传内容 */
    private byte[] pack(File root, String scope) throws IOException {
        if ("app".equals(scope)) {
            byte[] bytes = readFile(configFile(root, scope));
            validate(bytes, scope);
            return bytes;
        }
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        ConfigBundle.write(packed, root.getCanonicalFile(), accountDirectory(root, scope), configFile(root, scope));
        byte[] bytes = packed.toByteArray();
        if (bytes.length > ConfigBundle.MAX_TOTAL_BYTES) {
            throw new IOException("配置整包超过 16 MiB：" + scope);
        }
        return bytes;
    }

    /** 这个范围本机有没有东西可传：空目录不占云端文件，也不算失败 */
    private boolean hasContent(File root, String scope) throws IOException {
        if ("app".equals(scope)) return configFile(root, scope).isFile();
        if (configFile(root, scope).isFile()) return true;
        File[] files = accountDirectory(root, scope).listFiles();
        if (files == null) return false;
        for (File file : files) {
            if (file.isFile() && file.getName().endsWith(".json")) return true;
        }
        return false;
    }

    /**
     * 测试连接：只对目录发一次 PROPFIND，不读写任何配置文件。
     * 返回目录里的文件数——能数出来就说明地址、认证、HTTPS 和目录存在性都没问题。
     */
    public int probe() throws IOException {
        return listAll().size();
    }

    public List<String> list(String scope) throws IOException {
        requireScope(scope);
        List<String> names = new ArrayList<>();
        for (String name : listAll()) {
            if (matches(name, scope) && !names.contains(name)) names.add(name);
        }
        Collections.sort(names, Collections.reverseOrder());
        return names;
    }

    /** 目录里所有「就在本目录下的普通文件」的名字；不做范围过滤 */
    private List<String> listAll() throws IOException {
        byte[] xml = exchange("PROPFIND", directory, ("<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\">"
                + "<d:prop><d:resourcetype/></d:prop></d:propfind>").getBytes(StandardCharsets.UTF_8), 1024 * 1024);
        List<String> names = new ArrayList<>();
        try {
            String text = decode(xml);
            if (text.toUpperCase(Locale.ROOT).contains("<!DOCTYPE") || text.toUpperCase(Locale.ROOT).contains("<!ENTITY")) {
                throw new IOException("WebDAV 列表包含不安全 XML");
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setExpandEntityReferences(false);
            javax.xml.parsers.DocumentBuilder parser = factory.newDocumentBuilder();
            parser.setEntityResolver((publicId, systemId) -> new InputSource(new java.io.StringReader("")));
            org.w3c.dom.Document doc = parser.parse(new InputSource(new java.io.StringReader(text)));
            if (!"multistatus".equals(doc.getDocumentElement().getLocalName())
                    || !"DAV:".equals(doc.getDocumentElement().getNamespaceURI())) throw new IOException("WebDAV 列表格式无效");
            NodeList responses = doc.getElementsByTagNameNS("DAV:", "response");
            // 同一目录长期用「上传备份」会累积带时间戳的增量文件，1000 太容易撞到，
            // 撞到后 pullAll/probe/list 全都用不了；上限只为挡住异常大的响应。
            if (responses.getLength() > 5000) throw new IOException("WebDAV 文件过多");
            for (int i = 0; i < responses.getLength(); i++) {
                Element response = (Element) responses.item(i);
                NodeList hrefs = response.getElementsByTagNameNS("DAV:", "href");
                if (hrefs.getLength() != 1 || response.getElementsByTagNameNS("DAV:", "collection").getLength() != 0) continue;
                HttpUrl href = directory.resolve(hrefs.item(0).getTextContent().trim());
                if (href == null || !href.scheme().equals(directory.scheme()) || !href.host().equals(directory.host())
                        || href.port() != directory.port() || !href.username().isEmpty() || !href.password().isEmpty()
                        || href.query() != null || href.fragment() != null) continue;
                List<String> parts = href.pathSegments();
                String name = parts.get(parts.size() - 1);
                if (href.equals(directory.newBuilder().addPathSegment(name).build()) && !names.contains(name)) names.add(name);
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("WebDAV 列表格式无效");
        }
        checkCancelled();
        return names;
    }

    public File restore(File root, String scope, String name) throws IOException {
        requireScope(scope);
        if (name == null || !matches(name, scope)) throw new IOException("备份文件与所选范围不符");
        byte[] bytes = exchange("GET", directory.newBuilder().addPathSegment(name).build(), null,
                name.endsWith(".zip") ? ConfigBundle.MAX_TOTAL_BYTES : MAX_CONFIG_BYTES);
        File target = configFile(root, scope);
        if (!name.endsWith(".zip")) {
            // 旧备份：单个 JSON，语义保持不变
            String text = validate(bytes, scope);
            if (!"app".equals(scope)) deepCheck(text);
            return commit(target, text);
        }
        if (!ConfigBundle.isBundle(bytes)) throw new IOException("备份整包格式无效");
        deepCheck(ConfigBundle.configOf(bytes));
        return commitBundle(bytes, root, scope, target);
    }

    /**
     * 整包恢复：先对 config_v2.json 留本地快照（失败必须中止，与单文件恢复一致），
     * 再按所选账号落盘。只写该账号目录与共享名称映射，不删除、不改写其它账号的配置。
     */
    private synchronized File commitBundle(byte[] bytes, File root, String scope, File target) throws IOException {
        checkCancelled();
        File previous = new File(target.getParentFile(), target.getName().replace(".json", ".prev.json"));
        boolean existed = target.exists();
        if (existed) AtomicConfigFile.write(decode(readFile(target)), previous);
        ConfigBundle.read(bytes, root.getCanonicalFile(), accountDirectory(root, scope), target, AtomicConfigFile::write);
        return existed ? previous : null;
    }

    private synchronized File commit(File target, String text) throws IOException {
        checkCancelled();
        File previous = new File(target.getParentFile(), target.getName().replace(".json", ".prev.json"));
        boolean existed = target.exists();
        // Unlike the legacy best-effort backup, a failed snapshot must stop a remote restore.
        if (existed) AtomicConfigFile.write(decode(readFile(target)), previous);
        AtomicConfigFile.write(text, target);
        return existed ? previous : null;
    }

    private static byte[] readFile(File file) throws IOException {
        if (!file.isFile() || file.length() > MAX_CONFIG_BYTES) throw new IOException("配置不存在或超过 2 MiB");
        try (InputStream input = Files.newInputStream(file.toPath())) { return readBounded(input, MAX_CONFIG_BYTES); }
    }

    private static String validate(byte[] bytes, String scope) throws IOException {
        String text = decode(bytes);
        JsonNode node;
        try {
            node = JsonUtil.copyMapper().reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text);
        } catch (Exception e) { throw new IOException("备份 JSON 无效"); }
        if (node == null || !node.isObject() || ("app".equals(scope)
                ? !node.path("newUI").isBoolean() || node.has("modelFieldsMap")
                : !node.path("modelFieldsMap").isObject())) throw new IOException("备份不是所选范围的 M 配置");
        if ("app".equals(scope)) {
            // AppConfig 的字段是开关与少量数值（toastOffsetY、agreementVersion、agreementAcceptedAt），
            // 按形态校验而不是列白名单：以后新增数值字段不会把上传/恢复整个卡死。
            java.util.Iterator<java.util.Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                JsonNode value = fields.next().getValue();
                if (!value.isNull() && !value.isBoolean()
                        && !(value.isIntegralNumber() && value.canConvertToLong())) {
                    throw new IOException("全局配置字段类型无效");
                }
            }
        }
        return text;
    }

    private static String decode(byte[] bytes) throws IOException {
        try { return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString(); }
        catch (CharacterCodingException e) { throw new IOException("备份必须使用 UTF-8"); }
    }

    private byte[] exchange(String method, HttpUrl url, byte[] content, int limit) throws IOException {
        return exchange(method, url, content, limit, false);
    }

    private byte[] exchange(String method, HttpUrl url, byte[] content, int limit, boolean overwrite) throws IOException {
        checkCancelled();
        Request.Builder builder = new Request.Builder().url(url);
        if (authorization != null) builder.header("Authorization", authorization);
        if ("PROPFIND".equals(method)) builder.header("Depth", "1");
        // 带时间戳的历史备份不许覆盖；同步用的固定名文件必须能覆盖
        if ("PUT".equals(method) && !overwrite) builder.header("If-None-Match", "*");
        String type = "PROPFIND".equals(method) ? "application/xml; charset=utf-8"
                : ConfigBundle.isBundle(content) ? "application/zip" : "application/json; charset=utf-8";
        builder.method(method, content == null ? null : RequestBody.create(content, MediaType.get(type)));
        Call call = http.newCall(builder.build());
        synchronized (this) { checkCancelled(); active = call; }
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) throw new IOException("WebDAV 请求失败 (HTTP " + response.code() + ")");
            if (response.body() == null) return new byte[0];
            if (response.body().contentLength() > limit) throw new IOException("WebDAV 响应超过大小限制");
            byte[] bytes = readBounded(response.body().byteStream(), limit);
            checkCancelled();
            return bytes;
        } catch (IOException e) {
            checkCancelled();
            // Network exceptions can contain the endpoint; keep credentials/addresses out of UI and logs.
            if (e.getMessage() != null && e.getMessage().startsWith("WebDAV")) throw e;
            throw new IOException("WebDAV 连接失败，请检查网络、地址和认证");
        } finally {
            synchronized (this) { active = null; }
        }
    }

    private static byte[] readBounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int size;
        while ((size = input.read(buffer)) != -1) {
            if (output.size() + size > limit) throw new IOException("WebDAV 响应超过大小限制");
            output.write(buffer, 0, size);
        }
        return output.toByteArray();
    }
}
