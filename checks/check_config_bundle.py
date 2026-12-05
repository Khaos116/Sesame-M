"""Compile production ConfigBundle/AtomicConfigFile and replay settings-page export/import:
account + shared name maps travel with config_v2.json, an account folder that has maps but no
config_v2.json yet is still packed and restored, shared maps merge without clobbering other
accounts, and malformed bundles are rejected whole. No Android, no network."""
from pathlib import Path
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util"
CACHE = Path.home() / ".gradle/caches/modules-2/files-2.1"


def jar(group, artifact):
    root = CACHE / group / artifact
    assert root.is_dir(), f"Missing installed dependency: {artifact}"
    version = max((path.name for path in root.iterdir() if path.is_dir()),
                  key=lambda name: [int(part) if part.isdigit() else -1 for part in name.split(".")])
    paths = [path for path in (root / version).glob("*/*.jar")
             if not re.search(r"-(sources|javadoc)\.", path.name)]
    assert paths, f"Missing installed dependency: {artifact} {version}"
    return paths[0]


dependencies = [jar("com.fasterxml.jackson.core", name)
                for name in ("jackson-core", "jackson-databind", "jackson-annotations")]

# 设置页的导出/导入必须走整包，并且仍能吃下旧版单个 config_v2.json。
settings = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/ui/miuix/MiuixSettingsActivity.kt").read_text(encoding="utf-8")
assert "ConfigBundle.write(stream, FileUtil.MAIN_DIRECTORY_FILE" in settings
assert "ConfigBundle.read(bytes, FileUtil.MAIN_DIRECTORY_FILE" in settings
assert "ConfigBundle.isBundle(bytes)" in settings
# 整包里的 config_v2.json 必须和旧版单文件走同一套字段反序列化校验，否则坏配置落盘后被 load() 重置兜底冲掉
assert "ConfigBundle.configOf(bytes)" in settings
assert "ModelFields" in settings
# 写盘已经开始后失败不能再提示「原配置未修改」
assert "var touched = false" in settings
assert "touched -> " in settings
# 落盘标记必须逐个文件记，不能在整包开始前就置 true：单文件导入是一次原子替换，失败即原样
assert "if (started && !written && !touched) SettingsIo.restoreUnchanged(uid)" in settings
assert "touched = true" in settings
assert 'onReady("[$name]-config.zip")' in settings
# 整包写盘入口改成 lambda（要逐个文件记落盘标记），单文件仍直接调原子写
assert "AtomicConfigFile.write(content, target)" in settings
assert "FileUtil.backupConfigV2BeforeWrite" in settings
assert "ApplicationHook" not in settings

code = r'''
import io.github.aw1y2z.sesame.util.ConfigBundle;
import io.github.aw1y2z.sesame.util.AtomicConfigFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class ConfigBundleCheck {
    interface Attempt { void run() throws Exception; }
    static void rejected(Attempt work) throws Exception {
        try { work.run(); throw new AssertionError("unexpected success"); } catch (IOException expected) { }
    }
    static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    static final String OLD = "{\"modelFieldsMap\":{\"AntFarm\":{\"gameCenterBuyMallItemList\":{\"value\":{\"SKU1\":2}}}}}";
    static final String NEW = "{\"modelFieldsMap\":{\"AntFarm\":{\"gameCenterBuyMallItemList\":{\"value\":{\"SKU1\":5}}}}}";

    static void write(File file, String text) throws IOException {
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), bytes(text));
    }
    static String read(File file) throws IOException { return Files.readString(file.toPath()); }
    static byte[] pack(File root, File accountDir, File config) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ConfigBundle.write(out, root, accountDir, config);
        return out.toByteArray();
    }
    static String entry(byte[] packed, String name) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(packed), StandardCharsets.UTF_8)) {
            ZipEntry current;
            while ((current = in.getNextEntry()) != null) {
                if (current.getName().equals(name)) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return null;
    }
    static byte[] bundle(String... pairs) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (int i = 0; i < pairs.length; i += 2) {
                zip.putNextEntry(new ZipEntry(pairs[i]));
                zip.write(bytes(pairs[i + 1]));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        File base = new File(args[0]);
        File root = new File(base, "sesame-M");
        File accountDir = new File(new File(root, "config"), "2088");
        File config = new File(accountDir, "config_v2.json");
        write(config, OLD);
        // 账号目录：名称映射进包，当日状态/运行期账本/账号序号不进包
        write(new File(accountDir, "gameCenterMallItem.json"), "{\"SKU1\":\"加饭卡\",\"SKU2\":\"篱笆卡\"}");
        write(new File(accountDir, "friend.json"), "{\"U1\":{\"userId\":\"U1\",\"nickName\":\"小明\",\"remarkName\":\"老王\",\"friendStatus\":1}}");
        // self.json 是本机登录账号自己的身份，跨设备合并会写错账号，不进包
        write(new File(accountDir, "self.json"), "{\"userId\":\"2088\",\"nickName\":\"我\"}");
        write(new File(accountDir, "status.json"), "{\"flags\":{\"a\":1}}");
        write(new File(accountDir, "runtimeInfo.json"), "{\"ForestPauseTime\":\"1\"}");
        write(new File(accountDir, "AutoBlackList.json"), "{\"M|l|t\":\"1;2;3\"}");
        // 共享目录：任务清单/id 映射进包，appConfig 与统计不进包
        write(new File(root, "AntFarmDoFarmTask.json"), "{\"T1\":\"打扫鸡屋\"}");
        write(new File(root, "appConfig.json"), "{\"newUI\":true}");
        write(new File(root, "statistics.json"), "{\"day\":{\"x\":1}}");
        write(new File(root, "accountIndex.json"), "{\"2088\":\"1\"}");

        byte[] packed = pack(root, accountDir, config);
        assert entry(packed, ConfigBundle.CONFIG_ENTRY).equals(OLD);
        assert entry(packed, "account/gameCenterMallItem.json").contains("加饭卡");
        // 好友表的值是嵌套对象（UserEntity），必须照样进包，否则换设备后好友勾选查不到名字
        assert entry(packed, "account/friend.json").contains("小明");
        assert entry(packed, "account/friend.json").contains("老王");
        assert entry(packed, "shared/AntFarmDoFarmTask.json").contains("打扫鸡屋");
        for (String excluded : List.of("account/status.json", "account/runtimeInfo.json", "account/AutoBlackList.json",
                "account/self.json", "account/config_v2.json", "shared/appConfig.json", "shared/statistics.json",
                "shared/accountIndex.json", "shared/config_v2.json")) {
            assert entry(packed, excluded) == null : excluded;
        }
        assert !ConfigBundle.isBundle(bytes(OLD)) && ConfigBundle.isBundle(packed);

        // 换设备导入：目标机器没有这个账号的目录，映射照样恢复
        File fresh = new File(base, "fresh");
        File freshRoot = new File(fresh, "sesame-M");
        File freshAccount = new File(new File(freshRoot, "config"), "2088");
        File freshConfig = new File(freshAccount, "config_v2.json");
        File otherAccount = new File(new File(freshRoot, "config"), "3077");
        write(new File(otherAccount, "config_v2.json"), NEW);
        write(new File(otherAccount, "gameCenterMallItem.json"), "{\"SKU9\":\"别的账号\"}");
        write(new File(freshRoot, "AntFarmDoFarmTask.json"), "{\"T1\":\"本机名字\",\"T2\":\"只有本机\"}");
        freshRoot.mkdirs();
        ConfigBundle.Result result = ConfigBundle.read(packed, freshRoot, freshAccount, freshConfig, AtomicConfigFile::write);
        assert result.accountFiles == 2 && result.sharedFiles == 1 : result.accountFiles + "/" + result.sharedFiles;
        assert result.config;
        assert read(freshConfig).equals(OLD);
        assert read(new File(freshAccount, "gameCenterMallItem.json")).contains("篱笆卡");
        assert read(new File(freshAccount, "friend.json")).contains("老王");
        // 共享映射：本机已有的键不被改写，只补缺
        String tasks = read(new File(freshRoot, "AntFarmDoFarmTask.json"));
        assert tasks.contains("本机名字") && tasks.contains("只有本机") && !tasks.contains("打扫鸡屋");
        // 别的账号一个字节都没动（多设备各管不同账号）
        assert read(new File(otherAccount, "config_v2.json")).equals(NEW);
        assert read(new File(otherAccount, "gameCenterMallItem.json")).contains("别的账号");

        // 新账号首轮：目录里只有名称映射还没有 config_v2.json，整包照样带走并写回
        File mapsOnlyDir = new File(new File(root, "config"), "5120");
        File mapsOnlyConfig = new File(mapsOnlyDir, "config_v2.json");
        write(new File(mapsOnlyDir, "friend.json"), "{\"U1\":{\"userId\":\"U1\",\"nickName\":\"小明\",\"remarkName\":\"老王\",\"friendStatus\":1}}");
        byte[] mapsOnly = pack(root, mapsOnlyDir, mapsOnlyConfig);
        assert entry(mapsOnly, ConfigBundle.CONFIG_ENTRY) == null;
        assert entry(mapsOnly, "account/friend.json").contains("小明");
        File mapsTargetDir = new File(new File(freshRoot, "config"), "5120");
        File mapsTargetConfig = new File(mapsTargetDir, "config_v2.json");
        mapsTargetDir.mkdirs();
        ConfigBundle.Result mapsResult = ConfigBundle.read(mapsOnly, freshRoot, mapsTargetDir, mapsTargetConfig,
                AtomicConfigFile::write);
        assert !mapsResult.config && mapsResult.accountFiles == 1;
        assert read(new File(mapsTargetDir, "friend.json")).contains("老王");
        assert !mapsTargetConfig.exists();

        // 「默认」配置：账号目录就是主目录，全部映射落在 shared/
        File defaultRoot = new File(base, "default/sesame-M");
        File defaultConfig = new File(defaultRoot, "config_v2.json");
        write(defaultConfig, NEW);
        write(new File(defaultRoot, "vitalityBenefit.json"), "{\"V1\":\"权益\"}");
        byte[] defaultPacked = pack(defaultRoot, defaultRoot, defaultConfig);
        assert entry(defaultPacked, "shared/vitalityBenefit.json").contains("权益");
        assert entry(defaultPacked, "account/vitalityBenefit.json") == null;
        File defaultTarget = new File(base, "default2/sesame-M");
        defaultTarget.mkdirs();
        ConfigBundle.read(defaultPacked, defaultTarget, defaultTarget, new File(defaultTarget, "config_v2.json"),
                AtomicConfigFile::write);
        assert read(new File(defaultTarget, "vitalityBenefit.json")).contains("权益");

        // 非法整包整体拒绝：落盘前校验，配置与映射都保持原样
        String before = read(freshConfig);
        String tasksBefore = read(new File(freshRoot, "AntFarmDoFarmTask.json"));
        List<byte[]> invalid = new ArrayList<>(List.of(
                bundle(),                                                             // 空整包
                bundle(ConfigBundle.CONFIG_ENTRY, "{\"modelFieldsMap\":[]}"),         // 不是 config_v2
                bundle(ConfigBundle.CONFIG_ENTRY, "{"),                               // JSON 无效
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "../escape.json", "{}"),       // 越界
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/../tree.json", "{}"),
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "account/sub/dir.json", "{}"),
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "tree.json", "{}"),            // 没有前缀
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/tree.txt", "{}"),
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/status.json", "{}"),   // 运行期状态不许进
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "account/config_v2.json", OLD),
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/tree.json", "{\"T\":1}"),      // 值不是字符串
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/tree.json", "{\"T\":{\"a\":{\"b\":\"c\"}}}"),  // 嵌套超过一层
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/tree.json", "{\"T\":[\"a\"]}"),
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "account/self.json", "{\"userId\":\"x\"}"),
                bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/tree.json", "[]")));
        ByteArrayOutputStream big = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(big, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry(ConfigBundle.CONFIG_ENTRY)); zip.write(bytes(OLD)); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("shared/tree.json"));
            zip.write(new byte[ConfigBundle.MAX_ENTRY_BYTES + 1]); zip.closeEntry();
        }
        invalid.add(big.toByteArray());
        // 非 UTF-8 条目
        ByteArrayOutputStream broken = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(broken, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry(ConfigBundle.CONFIG_ENTRY));
            zip.write(new byte[]{(byte) 0xc3, (byte) 0x28}); zip.closeEntry();
        }
        invalid.add(broken.toByteArray());
        for (byte[] candidate : invalid) {
            rejected(() -> ConfigBundle.read(candidate, freshRoot, freshAccount, freshConfig, AtomicConfigFile::write));
            assert read(freshConfig).equals(before);
            assert read(new File(freshRoot, "AntFarmDoFarmTask.json")).equals(tasksBefore);
        }
        // 一层嵌套（好友表形态）是合法条目
        ConfigBundle.read(bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/tree.json", "{\"T\":{\"a\":\"b\"}}"),
                freshRoot, freshAccount, freshConfig, AtomicConfigFile::write);
        assert read(new File(freshRoot, "tree.json")).contains("\"a\":\"b\"");

        // 只校验不落盘：整机拉取用它在写盘前筛掉坏整包
        String intact = read(freshConfig);
        rejected(() -> ConfigBundle.validate(bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/tree.json", "{\"T\":1}")));
        rejected(() -> ConfigBundle.validate(bundle()));
        ConfigBundle.validate(bundle(ConfigBundle.CONFIG_ENTRY, OLD, "shared/tree.json", "{\"T\":\"x\"}"));
        assert read(freshConfig).equals(intact);

        // 空范围导出当场失败，而不是产出自己都导不回来的 0 条目空 Zip
        File emptyRoot = new File(base, "empty/sesame-M");
        File emptyAccount = new File(new File(emptyRoot, "config"), "9001");
        emptyAccount.mkdirs();
        rejected(() -> pack(emptyRoot, emptyAccount, new File(emptyAccount, "config_v2.json")));

        // 导出也要求 config_v2.json 本身合法
        write(freshConfig, "{\"modelFieldsMap\":[]}");
        rejected(() -> pack(freshRoot, freshAccount, freshConfig));
        write(freshConfig, before);

        System.out.println("PASS ConfigBundle: name maps travel with config_v2.json, shared merge keeps local keys, "
                + "other accounts untouched, runtime state excluded, malformed bundles rejected whole");
    }
}
'''

with tempfile.TemporaryDirectory(prefix="sesame-bundle-") as directory:
    path = Path(directory)
    source = path / "ConfigBundleCheck.java"
    source.write_text(code, encoding="utf-8")
    cp = os.pathsep.join(map(str, dependencies))
    env = dict(os.environ, JAVA_TOOL_OPTIONS="-Xms16m -Xmx192m")
    subprocess.run(["javac", "-encoding", "UTF-8", "-cp", cp, "-d", directory, str(source),
                    *[str(SRC / name) for name in ("ConfigBundle.java", "AtomicConfigFile.java")]],
                   check=True, env=env)
    subprocess.run(["java", "-ea", "-cp", directory + os.pathsep + cp, "ConfigBundleCheck", str(path / "work")],
                   check=True, env=env)
