package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.aw1y2z.sesame.data.AppConfig
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.ui.HostBridge
import io.github.aw1y2z.sesame.util.FileUtil
import io.github.aw1y2z.sesame.util.ToastUtil
import io.github.aw1y2z.sesame.util.WebDavBackup
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonLocation
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.concurrent.Executors

class MiuixWebDavActivity : MiuixBaseActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var client: WebDavBackup? = null
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set

    /** 结果既写进页面也弹一次 Toast：页面是可滚动的长表单，底部那行文字常常在屏幕外 */
    private fun finish(status: String, toast: String = status) {
        message = status
        busy = false
        client = null
        ToastUtil.show(this, toast)
    }
    var backups by mutableStateOf<List<String>>(emptyList())
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // WebDavBackup 在 util 层，拿不到 data.ModelFields：拉取/恢复前的字段反序列化校验由这里注入，
        // 与设置页本地导入同一道。不注入就只有形态校验，坏配置会覆盖本地并触发 load() 的重置兜底。
        WebDavBackup.setConfigCheck { json -> ConfigV2.requireFieldsDeserializable(json) }
        setAppContent { WebDavScreen(this) }
    }

    fun clearBackups() { backups = emptyList() }
    fun cancelTransfer() { client?.cancel() }

    /** 整机同步：push = 本地覆盖云端，pull = 云端覆盖本地。两者都不删除对方多出来的账号。 */
    fun sync(url: String, username: String, password: String, allowHttp: Boolean, push: Boolean) {
        if (busy) return
        val dav = try { WebDavBackup(url, username, password, allowHttp) }
        catch (e: Exception) { message = e.message ?: "WebDAV 地址无效"; return }
        client = dav
        busy = true
        message = "处理中…"
        worker.execute {
            val status = try {
                val root = FileUtil.MAIN_DIRECTORY_FILE
                val scopes = if (push) dav.pushAll(root) else dav.pullAll(root)
                // 一个账号一行：十几个账号挤在一行里读不出来哪个成功了
                val label = scopes.joinToString("\n") { "· " + scopeLabel(it) }
                if (push) "已用本地配置覆盖云端（${scopes.size} 项）：\n$label\n云端其它账号未改动。"
                else {
                    notifyHost(scopes)
                    "已用云端配置覆盖本地（${scopes.size} 项）：\n$label\n若支付宝正在运行，配置已通知其重载。"
                }
            } catch (e: Exception) {
                // 拉取在写盘阶段失败时前面的范围已经被覆盖，补发一次全量重载（重载是幂等的），
                // 不然这些账号要等下次重启支付宝才生效。
                if (!push) reloadLocal()
                e.message ?: "同步失败"
            }
            runOnUiThread { if (!isDestroyed) finish(status, status.lineSequence().first()) }
        }
    }

    /**
     * 通知宿主重载。走 `HostBridge`（带令牌的受控通道）——宿主早已不注册裸广播
     * `...sesame.restart`，直接 sendBroadcast 是死代码。
     *
     * 整机拉取会覆盖多个账号，但 `restart` 有 10 秒频控，循环连发只有第一条生效，
     * 所以业务配置只发一次不带 userId 的 `restart`（宿主对当前账号重载）；
     * 全局设置另发一次 `reloadConfig`（两者各自计时，互不挤占）。
     */
    private fun notifyHost(scopes: List<String>) {
        if (scopes.contains("app")) {
            AppConfig.load()
            HostBridge.send(applicationContext, "reloadConfig", null, null, false)
        }
        if (scopes.any { it != "app" }) {
            HostBridge.send(applicationContext, "restart", null, null, false)
        }
    }

    /** 拉取写盘阶段失败时前面的范围已被覆盖：按本机实际存在的范围补发一次通知 */
    private fun reloadLocal() {
        try {
            notifyHost(WebDavBackup.localScopes(FileUtil.MAIN_DIRECTORY_FILE))
        } catch (ignored: Exception) {
        }
    }

    /** 测试 WebDAV 配置是否可用：只发一次 PROPFIND，不上传也不覆盖任何配置。 */
    fun probe(url: String, username: String, password: String, allowHttp: Boolean) {
        if (busy) return
        val dav = try { WebDavBackup(url, username, password, allowHttp) }
        catch (e: Exception) { message = e.message ?: "WebDAV 地址无效"; return }
        client = dav
        busy = true
        message = "测试中…"
        worker.execute {
            val status = try {
                "连接成功：目录可访问，当前有 ${dav.probe()} 个文件。"
            } catch (e: Exception) { "连接失败：" + (e.message ?: "请检查地址、用户名和密码") }
            runOnUiThread { if (!isDestroyed) finish(status) }
        }
    }

    fun transfer(url: String, username: String, password: String, allowHttp: Boolean, scope: String, restore: String? = null, upload: Boolean = false) {
        if (busy) return
        val dav = try { WebDavBackup(url, username, password, allowHttp) }
        catch (e: Exception) { message = e.message ?: "WebDAV 地址无效"; return }
        client = dav
        busy = true
        message = "处理中…"
        worker.execute {
            var result: List<String>? = null
            val status = try {
                when {
                    upload -> "备份成功：${dav.upload(FileUtil.MAIN_DIRECTORY_FILE, scope)}"
                    restore != null -> {
                        val previous = dav.restore(FileUtil.MAIN_DIRECTORY_FILE, scope, restore)
                        if (scope == "app") {
                            AppConfig.load()
                            HostBridge.send(applicationContext, "reloadConfig", null, null, false)
                        } else {
                            HostBridge.send(applicationContext, "restart",
                                if (scope == "default") "" else scope, null, false)
                        }
                        if (previous == null) "恢复成功；此前没有本地配置。"
                        else "恢复成功；原配置保存在 ${previous.name}。"
                    }
                    else -> {
                        result = dav.list(scope)
                        if (result.isNullOrEmpty()) "所选范围没有远程备份" else "请选择需要恢复的备份"
                    }
                }
            } catch (e: Exception) { e.message ?: "操作失败" }
            runOnUiThread {
                if (!isDestroyed) {
                    result?.let { backups = it }
                    finish(status, status.lineSequence().first())
                }
            }
        }
    }

    override fun onDestroy() {
        client?.cancel()
        worker.shutdownNow()
        super.onDestroy()
    }
}

private fun scopeLabel(scope: String) = when (scope) {
    "app" -> "全局 App 设置"
    "default" -> "默认业务配置"
    else -> "账号 $scope"
}

/** 页面要用的一组凭据：回调一次带全，省得每个回调四个参数 */
data class WebDavCreds(val url: String, val username: String, val password: String, val allowHttp: Boolean)

/**
 * 页面能发起的动作。默认全是空实现，所以 @Preview 能直接 `WebDavActions()`：
 * 预览里不碰 Activity、不读磁盘、不联网。
 */
class WebDavActions(
    val onSave: (WebDavCreds) -> Unit = {},
    val onClearPassword: () -> Unit = {},
    val onProbe: (WebDavCreds) -> Unit = {},
    val onSync: (WebDavCreds, Boolean) -> Unit = { _, _ -> },
    val onUpload: (WebDavCreds, String) -> Unit = { _, _ -> },
    val onList: (WebDavCreds, String) -> Unit = { _, _ -> },
    val onRestore: (WebDavCreds, String, String) -> Unit = { _, _, _ -> },
    val onResetList: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onBack: () -> Unit = {},
)

@Composable
private fun WebDavScreen(activity: MiuixWebDavActivity) {
    val prefs = remember { activity.getSharedPreferences("webdav", android.content.Context.MODE_PRIVATE) }
    // 密码按用户要求记在本应用私有的 SharedPreferences 里（不进业务配置文件，也不会被配置导出或
    // WebDAV 同步带走），免得每次进来重新输。要清掉用页面上的「清除已保存的密码」。
    val initial = remember {
        WebDavCreds(prefs.getString("url", "") ?: "", prefs.getString("username", "") ?: "",
            prefs.getString("password", "") ?: "", prefs.getBoolean("allowHttp", false))
    }
    // 以 message 为 key 重读：整机拉取可能建出本机原本没有的账号目录，列表要跟着出现
    val accounts = remember(activity.message) {
        FileUtil.CONFIG_DIRECTORY_FILE.listFiles()?.filter { it.isDirectory && WebDavBackup.isAccountId(it.name) }
            ?.map { it.name }?.sorted() ?: emptyList()
    }
    WebDavBody(
        busy = activity.busy,
        message = activity.message,
        accounts = accounts,
        backups = activity.backups,
        initial = initial,
        actions = WebDavActions(
            onSave = { c ->
                prefs.edit().putString("url", c.url).putString("username", c.username)
                    .putString("password", c.password).putBoolean("allowHttp", c.allowHttp).apply()
                ToastUtil.show(activity, "已保存到本机")
            },
            onClearPassword = {
                prefs.edit().remove("password").apply()
                ToastUtil.show(activity, "已清除本机保存的密码")
            },
            onProbe = { c -> activity.probe(c.url, c.username, c.password, c.allowHttp) },
            onSync = { c, push -> activity.sync(c.url, c.username, c.password, c.allowHttp, push) },
            onUpload = { c, scope -> activity.transfer(c.url, c.username, c.password, c.allowHttp, scope, upload = true) },
            onList = { c, scope -> activity.transfer(c.url, c.username, c.password, c.allowHttp, scope) },
            onRestore = { c, scope, name -> activity.transfer(c.url, c.username, c.password, c.allowHttp, scope, restore = name) },
            onResetList = { activity.clearBackups() },
            onCancel = { activity.cancelTransfer() },
            onBack = { activity.finish() }))
}

/** 纯展示：状态全从参数来，动作全走 [WebDavActions]，所以能预览。 */
@Composable
private fun WebDavBody(
    busy: Boolean,
    message: String,
    accounts: List<String>,
    backups: List<String>,
    initial: WebDavCreds,
    actions: WebDavActions,
) {
    Scaffold(topBar = { LogTopBar(title = "WebDAV 备份恢复", onBack = actions.onBack) },
        containerColor = MiuixTheme.colorScheme.surface) { padding ->
        // 表单比屏幕长，外面套滚动；预览直接画 WebDavForm，不进这个滚动容器
        // （滚动容器的高度就是预览画布高度，内容更高的部分会被裁掉）。
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
            WebDavForm(busy, message, accounts, backups, initial, actions)
        }
    }
}

/** 纯表单：不带 Scaffold 也不带滚动，所以 `@Preview` 能按内容自然高度完整画出来。 */
@Composable
private fun WebDavForm(
    busy: Boolean,
    message: String,
    accounts: List<String>,
    backups: List<String>,
    initial: WebDavCreds,
    actions: WebDavActions,
) {
    var url by remember { mutableStateOf(initial.url) }
    var username by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    var showPassword by remember { mutableStateOf(false) }
    var allowHttp by remember { mutableStateOf(initial.allowHttp) }
    var scope by remember { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf<String?>(null) }
    var syncDirection by remember { mutableStateOf<Boolean?>(null) }
    val creds = WebDavCreds(url, username, password, allowHttp)
    fun resetList() { actions.onResetList(); restore = null }

    Column(Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("手动上传或恢复 M 配置整包（config_v2.json + 选项名称映射）；不会自动同步。"
                + "每次上传只新增一个带时间戳的文件，恢复只写所选账号，不会删除或改写其它账号的配置。"
                + "请先停止支付宝中的任务，再恢复配置。恢复后会通知支付宝重载配置；若未配对或支付宝未运行，"
                + "重启支付宝即可生效。地址、用户名和密码保存在本机私有目录，不随配置导出，也不上传云端。")
            // 结果固定显示在表单上方：原来操作期间整段表单被「取消」按钮顶掉，
            // 操作完表单重建、滚动位置回到顶部，看着像自己退回去了，而结果那行还在页面最底下。
            if (message.isNotEmpty()) {
                // CardDefaults.InsideMargin 是 PaddingValues(0.dp)，不自己给内边距文字会贴着圆角被裁
                Card(insideMargin = PaddingValues(8.dp)) {
                    Text(message, style = MiuixTheme.textStyles.body1)
                }
            }
            if (busy) {
                TextButton(text = "取消", onClick = actions.onCancel, modifier = Modifier.fillMaxWidth())
            }
            TextField(value = url, onValueChange = { url = it; resetList() },
                label = "已存在的 WebDAV 目录 URL", singleLine = true,
                modifier = Modifier.fillMaxWidth())
            TextField(value = username, onValueChange = { username = it; resetList() },
                label = "用户名", singleLine = true, modifier = Modifier.fillMaxWidth())
            // 密码用 miuix 自己的 TextField（原来用的 BasicTextField 没有边框和标签，看着像没有输入框），
            // 尾部文字切换明文，方便核对手输的长密码。
            TextField(value = password, onValueChange = { password = it; resetList() },
                label = "密码", singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Text(if (showPassword) "隐藏" else "显示",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 12.dp).clickable { showPassword = !showPassword })
                },
                modifier = Modifier.fillMaxWidth())
            SwitchPreference(title = "允许 HTTP", summary = "HTTP 会明文传输配置和认证信息；HTTPS 始终验证证书",
                checked = allowHttp, onCheckedChange = { allowHttp = it; resetList() })
            TextButton(text = "测试连接", onClick = { resetList(); actions.onProbe(creds) },
                modifier = Modifier.fillMaxWidth(), enabled = !busy)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(text = "保存账号密码", onClick = { actions.onSave(creds) },
                    modifier = Modifier.weight(1f), enabled = !busy)
                TextButton(text = "清除已存密码", onClick = {
                    actions.onClearPassword(); password = ""; resetList()
                }, modifier = Modifier.weight(1f), enabled = !busy)
            }
            SmallTitle("整机同步")
            Text("按本机实际存在的账号整体覆盖，云端或本机多出来的账号都不会被删除。",
                style = MiuixTheme.textStyles.body2)
            // 上下两个通栏按钮：原来左右并排时两个按钮的文字长度不同，高度对不齐
            TextButton(text = "本地配置覆盖到云端", onClick = { syncDirection = true },
                modifier = Modifier.fillMaxWidth(), enabled = !busy)
            TextButton(text = "拉取云端配置覆盖本地", onClick = { syncDirection = false },
                modifier = Modifier.fillMaxWidth(), enabled = !busy)
            syncDirection?.let { push ->
                ConfirmDialog(
                    title = if (push) "本地配置覆盖到云端" else "拉取云端配置覆盖本地",
                    text = if (push) "将用本机现有账号的配置覆盖云端同名文件；云端有、本机没有的账号保持原样，不会被删除。"
                    else "将用云端配置覆盖本机同名账号的配置；云端若有全局 App 设置，本机的 appConfig.json（全局开关与协议同意记录）也会被一并覆盖。覆盖前保留本地 .prev.json。确认已停止支付宝任务？",
                    onConfirm = { syncDirection = null; actions.onSync(creds, push) },
                    onDismiss = { syncDirection = null })
            }
            SmallTitle("选择备份 / 恢复范围")
            CardColumn {
                (listOf("default" to "默认业务配置", "app" to "全局 App 设置") + accounts.map { it to "账号：$it" }).forEach { (id, label) ->
                    // 单选钮放到行尾：放在行首时文字的左边距是 16dp 内边距 + 单选钮宽度 + 5dp
                    // + BasicComponent 内部写死的 8dp 间隔，文字会被推到离卡片左边 47dp 开外。
                    // 放到行尾后文字只剩 16dp 内边距，跟上面「允许 HTTP」那类开关行的标题左对齐。
                    // 行高压到 44dp：BasicComponent 自己写死 heightIn(min = 56.dp)，改不了，
                    // 但外层给一个固定高度能把它钳住；再把上下内边距收到 4dp，范围多的时候不至于一屏放不下三行。
                    RadioButtonPreference(title = label, selected = scope == id,
                        onClick = { scope = id; resetList() },
                        radioButtonLocation = RadioButtonLocation.End,
                        modifier = Modifier.height(44.dp),
                        insideMargin = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 4.dp))
                }
            }
            scope?.let { selected ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(text = "上传备份", modifier = Modifier.weight(1f),
                        onClick = { actions.onUpload(creds, selected) }, enabled = !busy)
                    TextButton(text = "列出备份", modifier = Modifier.weight(1f),
                        onClick = { resetList(); actions.onList(creds, selected) }, enabled = !busy)
                }
                CardColumn {
                    backups.forEach { name -> ArrowPreference(title = name, onClick = { restore = name }) }
                }
                restore?.let { name ->
                    ConfirmDialog(title = "恢复所选配置",
                        text = "将用 $name 覆盖当前所选范围，覆盖前保存本地 .prev.json。确认已停止支付宝任务？",
                        onConfirm = { restore = null; actions.onRestore(creds, selected, name) },
                        onDismiss = { restore = null })
            }
        }
    }
}

// 预览必须给宽高：不给 widthDp 时画布宽度是无界的，Column 的 fillMaxWidth() 不起作用，
// 输入框会缩成最窄宽度、文字疯狂折行，高度也跟着失真。heightDp 给够一屏多的长度，
// 表单本身在真机上是滚动的，画布不可能一次装完全部内容。
@Preview(name = "WebDAV 备份恢复", showBackground = true, widthDp = 360, heightDp = 1400)
@Composable
private fun WebDavFormPreview() {
    MiuixTheme {
        WebDavForm(
            busy = false,
            message = "已用本地配置覆盖云端（3 项）：\n· 全局 App 设置\n· 默认业务配置\n· 账号 C176\n云端其它账号未改动。",
            accounts = listOf("C176", "2088123456789012"),
            backups = listOf("C176-20261205_120000.zip", "C176-20261204_093000.zip"),
            initial = WebDavCreds("https://dav.example.com/sesame/", "user", "secret", false),
            actions = WebDavActions())
    }
}

@Preview(name = "WebDAV 传输中", showBackground = true, widthDp = 360, heightDp = 1400)
@Composable
private fun WebDavFormBusyPreview() {
    MiuixTheme {
        WebDavForm(busy = true, message = "处理中…", accounts = emptyList(), backups = emptyList(),
            initial = WebDavCreds("https://dav.example.com/sesame/", "user", "", false),
            actions = WebDavActions())
    }
}
