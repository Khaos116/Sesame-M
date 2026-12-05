package io.github.aw1y2z.sesame.util;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 账号配置整包：导出/导入不只带 {@code config_v2.json}，还带上「选项名称映射」这类旁挂 JSON，
 * 否则换设备或重装后，{@code SELECT*} 字段里按 id 存的选项（如小鸡乐园兑奖的加饭卡/篱笆卡、
 * 好友列表、各模块任务黑名单）在配置页里查不到名字，表现为"勾选没恢复"。
 *
 * <p>收录范围只认「顶层对象，值是字符串或一层扁平对象」这一形态：字符串覆盖全部 idMap /
 * 任务清单缓存，一层对象覆盖好友表 {@code friend.json}（值是 {@code UserEntity}，含昵称备注），
 * 又天然排除 {@code status.json}、{@code statistics.json} 这类更深的当日状态；
 * 另有 {@link #RUNTIME_NAMES} 显式拒收虽然形态合格但属于设备/当日状态的文件。
 *
 * <p>导入只写本次所选账号的目录与共享缓存，共享缓存按「磁盘已有键优先」合并，
 * 不删除、不覆盖其它账号的任何文件：多设备各管不同账号时互不影响。
 */
public final class ConfigBundle {

    /** 单个条目上限，与 WebDAV 的配置上限一致 */
    public static final int MAX_ENTRY_BYTES = 2 * 1024 * 1024;
    public static final int MAX_TOTAL_BYTES = 16 * 1024 * 1024;
    public static final int MAX_ENTRIES = 300;

    public static final String CONFIG_ENTRY = "config_v2.json";
    private static final String SHARED_PREFIX = "shared/";
    private static final String ACCOUNT_PREFIX = "account/";

    /** 条目名允许的字符：不含路径分隔符与 {@code ..}，避免解压越界 */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.-]{1,64}\\.json");

    /** 扁平但不是配置：设备状态、当日状态、自动拉黑日期账本、账号序号 */
    private static final Set<String> RUNTIME_NAMES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "status.json", "statistics.json", "runtimeInfo.json", "friendWatch.json",
            "AutoBlackList.json", "accountIndex.json", "appConfig.json", "current_log_user.json",
            // 本机登录账号自身的身份信息，换设备/换账号后由登录流程重建，跨设备合并反而会写错账号
            "self.json")));

    /** 写盘入口：生产传 {@code AtomicConfigFile::write}，隔离回归传普通写入 */
    public interface Writer {
        void write(String content, File target) throws IOException;
    }

    /** 导入结果，供界面提示 */
    public static final class Result {
        public final int accountFiles;
        public final int sharedFiles;
        /** 整包里是否带了 config_v2.json */
        public final boolean config;

        Result(int accountFiles, int sharedFiles, boolean config) {
            this.accountFiles = accountFiles;
            this.sharedFiles = sharedFiles;
            this.config = config;
        }
    }

    private ConfigBundle() {
    }

    /** ZIP 魔数：旧版导出的单个 config_v2.json 仍要能导入，调用方据此分流 */
    public static boolean isBundle(byte[] bytes) {
        return bytes != null && bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K'
                && (bytes[2] == 3 || bytes[2] == 5 || bytes[2] == 7);
    }

    /**
     * 打包导出。
     *
     * @param root       {@code sesame-M} 主目录（共享缓存所在）
     * @param accountDir 所选账号的数据目录；「默认」配置时与 root 相同，此时只产出 shared/
     * @param configFile 所选账号的 config_v2.json
     */
    public static void write(OutputStream output, File root, File accountDir, File configFile) throws IOException {
        // 账号目录可能只有名称映射还没有 config_v2.json（新账号首轮）：照样整包带走，不能整个跳过
        String config = configFile.isFile() ? decode(readFile(configFile)) : null;
        if (config != null) requireConfigV2(config);
        boolean separateAccount = !sameDir(accountDir, root);
        Map<String, String> shared = collect(root, configFile);
        Map<String, String> account = separateAccount ? collect(accountDir, configFile) : Collections.emptyMap();
        // 0 条目的空 Zip 自己也导不回来（read() 会报「整包是空的」），不如当场失败
        if (config == null && shared.isEmpty() && account.isEmpty()) throw new IOException("没有可导出的配置");
        try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            if (config != null) put(zip, CONFIG_ENTRY, config);
            for (Map.Entry<String, String> entry : shared.entrySet()) {
                put(zip, SHARED_PREFIX + entry.getKey(), entry.getValue());
            }
            for (Map.Entry<String, String> entry : account.entrySet()) {
                put(zip, ACCOUNT_PREFIX + entry.getKey(), entry.getValue());
            }
        }
    }

    /**
     * 解包导入：先全部校验再落盘，任一条目不合法即整包拒绝，不留半套配置。
     * 共享缓存合并时磁盘已有的键优先，只补本机没有的名字。
     */
    public static Result read(byte[] bundle, File root, File accountDir, File configFile, Writer writer) throws IOException {
        Map<String, String> entries = unzip(bundle);
        String config = check(entries);
        Map<File, String> pending = new LinkedHashMap<>();
        int accountFiles = 0;
        int sharedFiles = 0;
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            String name = entry.getKey();
            boolean shared = name.startsWith(SHARED_PREFIX);
            File directory = shared ? root : accountDir;
            String fileName = name.substring((shared ? SHARED_PREFIX : ACCOUNT_PREFIX).length());
            Map<String, JsonNode> incoming = requireNameMap(entry.getValue(), name);
            File target = new File(directory, fileName);
            if (shared) {
                // 多设备各管不同账号：本机已有的条目不被远端/旧包改写，只补缺。
                Map<String, JsonNode> merged = new TreeMap<>(incoming);
                if (target.isFile()) {
                    merged.putAll(requireNameMap(decode(readFile(target)), fileName));
                }
                pending.put(target, MAPPER.writeValueAsString(merged));
                sharedFiles++;
            } else {
                pending.put(target, MAPPER.writeValueAsString(new TreeMap<>(incoming)));
                accountFiles++;
            }
        }
        if (config != null) writer.write(config, configFile);
        for (Map.Entry<File, String> entry : pending.entrySet()) {
            File target = entry.getKey();
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("无法创建目录 " + parent.getName());
            }
            writer.write(entry.getValue(), target);
        }
        return new Result(accountFiles, sharedFiles, config != null);
    }

    /**
     * 只校验不落盘：整机拉取要先把所有范围都验过再统一写，
     * 否则排在坏整包前面的账号已经被覆盖，界面还得不到重载通知。
     */
    public static void validate(byte[] bundle) throws IOException {
        check(unzip(bundle));
    }

    /** 校验整包并取出 config_v2.json（会从 entries 里移除）；映射条目逐个验形态 */
    private static String check(Map<String, String> entries) throws IOException {
        String config = entries.remove(CONFIG_ENTRY);
        if (config != null) requireConfigV2(config);
        else if (entries.isEmpty()) throw new IOException("整包是空的");
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            requireNameMap(entry.getValue(), entry.getKey());
        }
        return config;
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 目录下直属的扁平 string→string JSON，按文件名排序；配置文件与运行期状态排除 */
    private static Map<String, String> collect(File directory, File configFile) throws IOException {
        Map<String, String> found = new TreeMap<>();
        File[] files = directory.listFiles();
        if (files == null) return found;
        List<File> sorted = new ArrayList<>(Arrays.asList(files));
        Collections.sort(sorted, (left, right) -> left.getName().compareTo(right.getName()));
        for (File file : sorted) {
            String name = file.getName();
            if (!file.isFile() || !NAME.matcher(name).matches()) continue;
            if (RUNTIME_NAMES.contains(name) || name.equals(CONFIG_ENTRY)) continue;
            if (sameFile(file, configFile) || file.length() > MAX_ENTRY_BYTES) continue;
            String text;
            try {
                text = decode(readFile(file));
            } catch (IOException ignored) {
                continue;
            }
            if (nameMap(text) == null) continue;
            found.put(name, text);
        }
        return found;
    }

    private static Map<String, String> unzip(byte[] bundle) throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bundle), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (!validEntryName(name)) throw new IOException("整包条目名无效：" + sanitize(name));
                if (entries.size() >= MAX_ENTRIES) throw new IOException("整包条目过多");
                if (entries.containsKey(name)) throw new IOException("整包条目重复：" + sanitize(name));
                byte[] bytes = readBounded(zip, MAX_ENTRY_BYTES);
                total += bytes.length;
                if (total > MAX_TOTAL_BYTES) throw new IOException("整包超过大小限制");
                entries.put(name, decode(bytes));
            }
        }
        return entries;
    }

    private static boolean validEntryName(String name) {
        if (name == null) return false;
        if (name.equals(CONFIG_ENTRY)) return true;
        if (!name.startsWith(SHARED_PREFIX) && !name.startsWith(ACCOUNT_PREFIX)) return false;
        String tail = name.substring(name.indexOf('/') + 1);
        return NAME.matcher(tail).matches() && !RUNTIME_NAMES.contains(tail) && !tail.equals(CONFIG_ENTRY);
    }

    /** 条目名会进提示，去掉控制字符与过长内容 */
    private static String sanitize(String name) {
        if (name == null) return "(空)";
        String cleaned = name.replaceAll("[\\p{Cntrl}]", "");
        return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
    }

    /**
     * 整包里的 config_v2.json 原文；没带配置时返回 null。
     * <p>给调用方做「字段能否反序列化」这类深度校验用：那需要 {@code data} 层的 ModelFields，
     * 整包本身不依赖它（{@code JsonUtil} 带 Android 与 org.json，独立进程与隔离回归都不该被拖进来）。
     */
    public static String configOf(byte[] bundle) throws IOException {
        return unzip(bundle).get(CONFIG_ENTRY);
    }

    private static void requireConfigV2(String text) throws IOException {
        JsonNode node;
        try {
            node = MAPPER.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text);
        } catch (Exception e) {
            throw new IOException("配置 JSON 无效");
        }
        if (node == null || !node.isObject() || !node.path("modelFieldsMap").isObject()) {
            throw new IOException("不是 M 的 config_v2 配置");
        }
    }

    private static Map<String, JsonNode> requireNameMap(String text, String name) throws IOException {
        Map<String, JsonNode> map = nameMap(text);
        if (map == null) throw new IOException("整包条目不是名称映射：" + sanitize(name));
        return map;
    }

    /**
     * 名称映射的形态：顶层是对象，每个值要么是字符串（idMap / 任务清单），
     * 要么是一层扁平对象（好友表 {@code friend.json} 的 {@code UserEntity}）。
     * 更深的嵌套、数组、顶层数字/布尔都返回 null（属于当日状态或统计，不进整包）。
     */
    private static Map<String, JsonNode> nameMap(String text) {
        try {
            JsonNode node = MAPPER.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text);
            if (node == null || !node.isObject()) return null;
            Map<String, JsonNode> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                JsonNode value = field.getValue();
                if (!value.isTextual() && !flatObject(value)) return null;
                map.put(field.getKey(), value);
            }
            return map;
        } catch (Exception e) {
            return null;
        }
    }

    /** 一层扁平对象：自身是对象，值全是标量 */
    private static boolean flatObject(JsonNode node) {
        if (!node.isObject()) return false;
        for (Map.Entry<String, JsonNode> field : node.properties()) {
            JsonNode value = field.getValue();
            if (value.isObject() || value.isArray()) return false;
        }
        return true;
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_ENTRY_BYTES) throw new IOException("配置条目超过大小限制：" + sanitize(name));
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0L);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    private static boolean sameDir(File left, File right) throws IOException {
        return left.getCanonicalFile().equals(right.getCanonicalFile());
    }

    private static boolean sameFile(File left, File right) {
        try {
            return left.getCanonicalFile().equals(right.getCanonicalFile());
        } catch (IOException e) {
            return false;
        }
    }

    private static byte[] readFile(File file) throws IOException {
        if (!file.isFile() || file.length() > MAX_ENTRY_BYTES) throw new IOException("配置不存在或超过 2 MiB");
        try (InputStream input = Files.newInputStream(file.toPath())) {
            return readBounded(input, MAX_ENTRY_BYTES);
        }
    }

    private static String decode(byte[] bytes) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new IOException("配置必须使用 UTF-8");
        }
    }

    private static byte[] readBounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int size;
        while ((size = input.read(buffer)) != -1) {
            if (output.size() + size > limit) throw new IOException("配置条目超过大小限制");
            output.write(buffer, 0, size);
        }
        return output.toByteArray();
    }
}
