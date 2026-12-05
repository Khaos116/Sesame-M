package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.aw1y2z.sesame.data.AppConfig
import io.github.aw1y2z.sesame.ui.HostBridge
import io.github.aw1y2z.sesame.util.FileUtil
import io.github.aw1y2z.sesame.util.WebDavBackup
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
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
    var backups by mutableStateOf<List<String>>(emptyList())
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                val label = scopes.joinToString("、") { scopeLabel(it) }
                if (push) "已用本地配置覆盖云端：$label；云端其它账号未改动。"
                else {
                    notifyHost(scopes)
                    "已用云端配置覆盖本地：$label。若支付宝正在运行，配置已通知其重载。"
                }
            } catch (e: Exception) {
                // 拉取在写盘阶段失败时前面的范围已经被覆盖，补发一次全量重载（重载是幂等的），
                // 不然这些账号要等下次重启支付宝才生效。
                if (!push) reloadLocal()
                e.message ?: "同步失败"
            }
            runOnUiThread {
                if (!isDestroyed) {
                    message = status
                    busy = false
                    client = null
                }
            }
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
            runOnUiThread {
                if (!isDestroyed) {
                    message = status
                    busy = false
                    client = null
                }
            }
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
                    message = status
                    busy = false
                    client = null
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

@Composable
private fun WebDavScreen(activity: MiuixWebDavActivity) {
    val prefs = remember { activity.getSharedPreferences("webdav", android.content.Context.MODE_PRIVATE) }
    var url by remember { mutableStateOf(prefs.getString("url", "") ?: "") }
    var username by remember { mutableStateOf(prefs.getString("username", "") ?: "") }
    var password by remember { mutableStateOf("") }
    var allowHttp by remember { mutableStateOf(false) }
    var scope by remember { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf<String?>(null) }
    var syncDirection by remember { mutableStateOf<Boolean?>(null) }
    // 以 message 为 key 重读：整机拉取可能建出本机原本没有的账号目录，列表要跟着出现
    val accounts = remember(activity.message) {
        FileUtil.CONFIG_DIRECTORY_FILE.listFiles()?.filter { it.isDirectory && WebDavBackup.isAccountId(it.name) }
            ?.map { it.name }?.sorted() ?: emptyList()
    }
    fun resetList() { activity.clearBackups(); restore = null }

    Scaffold(topBar = { LogTopBar(title = "WebDAV 备份恢复", onBack = { activity.finish() }) },
        containerColor = MiuixTheme.colorScheme.surface) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("手动上传或恢复 M 配置整包（config_v2.json + 选项名称映射）；不会自动同步。"
                + "每次上传只新增一个带时间戳的文件，恢复只写所选账号，不会删除或改写其它账号的配置。"
                + "请先停止支付宝中的任务，再恢复配置。恢复后会通知支付宝重载配置；若未配对或支付宝未运行，"
                + "重启支付宝即可生效。")
            if (!activity.busy) {
                TextField(value = url, onValueChange = { url = it; resetList() }, label = "已存在的 WebDAV 目录 URL")
                TextField(value = username, onValueChange = { username = it; resetList() }, label = "用户名")
                Text("密码（仅本次页面使用，不保存）", style = MiuixTheme.textStyles.body2)
                BasicTextField(value = password, onValueChange = { password = it; resetList() }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    textStyle = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(12.dp))
                SwitchPreference(title = "允许 HTTP", summary = "HTTP 会明文传输配置和认证信息；HTTPS 始终验证证书",
                    checked = allowHttp, onCheckedChange = { allowHttp = it; resetList() })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(text = "保存地址和用户名", onClick = {
                        prefs.edit().putString("url", url).putString("username", username).apply()
                    })
                    TextButton(text = "测试连接", onClick = {
                        resetList(); activity.probe(url, username, password, allowHttp)
                    })
                }
                SmallTitle("整机同步")
                Text("按本机实际存在的账号整体覆盖，云端或本机多出来的账号都不会被删除。",
                    style = MiuixTheme.textStyles.body2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(text = "本地配置覆盖到云端", onClick = { syncDirection = true })
                    TextButton(text = "拉取云端配置覆盖本地", onClick = { syncDirection = false })
                }
                syncDirection?.let { push ->
                    ConfirmDialog(
                        title = if (push) "本地配置覆盖到云端" else "拉取云端配置覆盖本地",
                        text = if (push) "将用本机现有账号的配置覆盖云端同名文件；云端有、本机没有的账号保持原样，不会被删除。"
                        else "将用云端配置覆盖本机同名账号的配置，覆盖前保留本地 .prev.json。确认已停止支付宝任务？",
                        onConfirm = {
                            syncDirection = null
                            activity.sync(url, username, password, allowHttp, push)
                        },
                        onDismiss = { syncDirection = null })
                }
                SmallTitle("选择备份 / 恢复范围")
                CardColumn {
                    (listOf("default" to "默认业务配置", "app" to "全局 App 设置") + accounts.map { it to "账号：$it" }).forEach { (id, label) ->
                        RadioButtonPreference(title = label, selected = scope == id, onClick = { scope = id; resetList() })
                    }
                }
                scope?.let { selected ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(text = "上传备份", onClick = { activity.transfer(url, username, password, allowHttp, selected, upload = true) })
                        TextButton(text = "列出备份", onClick = { resetList(); activity.transfer(url, username, password, allowHttp, selected) })
                    }
                    CardColumn {
                        activity.backups.forEach { name -> ArrowPreference(title = name, onClick = { restore = name }) }
                    }
                    restore?.let { name ->
                        ConfirmDialog(title = "恢复所选配置", text = "将用 $name 覆盖当前所选范围，覆盖前保存本地 .prev.json。确认已停止支付宝任务？",
                            onConfirm = { restore = null; activity.transfer(url, username, password, allowHttp, selected, restore = name) },
                            onDismiss = { restore = null })
                    }
                }
            } else TextButton(text = "取消", onClick = { activity.cancelTransfer() })
            if (activity.message.isNotEmpty()) Text(activity.message)
        }
    }
}
