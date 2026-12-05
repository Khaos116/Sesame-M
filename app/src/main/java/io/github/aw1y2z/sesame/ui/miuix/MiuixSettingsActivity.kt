package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import io.github.aw1y2z.sesame.ui.HostBridge
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.aw1y2z.sesame.data.ConfigPreload
import io.github.aw1y2z.sesame.util.ConfigBundle
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.Model
import io.github.aw1y2z.sesame.data.ModelField
import io.github.aw1y2z.sesame.data.ModelGroup
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.EmptyModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectAndCountOneModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectOneModelField
import io.github.aw1y2z.sesame.entity.IdAndName
import io.github.aw1y2z.sesame.entity.KVNode
import io.github.aw1y2z.sesame.util.FileUtil
import io.github.aw1y2z.sesame.util.JsonUtil
import io.github.aw1y2z.sesame.util.Log
import io.github.aw1y2z.sesame.util.StringUtil
import io.github.aw1y2z.sesame.util.ToastUtil
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixSettingsActivity : MiuixConfigActivity() {

    companion object {
        const val EXTRA_USER_ID = "userId"
    }

    private var userId: String? = null
    internal var fieldsVersion by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = intent.getStringExtra(EXTRA_USER_ID)
        setEditorContent(userId, forceReload = true) {
            SettingsContent(this, userId)
        }
    }

    override fun onBackPressed() {
        saveAndFinish()
    }

    override fun onResume() {
        super.onResume()
        fieldsVersion++
    }

    /** 顶部返回按钮与系统返回统一入口：先保存再退出（与三级/四级保持一致）。 */
    fun saveAndFinish() {
        closeEditor()
    }

    internal fun importConfig(uri: android.net.Uri) {
        if (isDestroyed || isFinishing) return
        if (!canEditConfig()) {
            ToastUtil.show(this, "配置正在处理或账号已变化，请稍后重试")
            return
        }
        val uid = userId
        val resolver = applicationContext.contentResolver
        val context = applicationContext
        var written = false
        var started = false
        // 整包已经写进去过文件：写到一半失败时不能再提示「原配置未修改」
        var touched = false
        var restored = ""
        runEditorIo(reload = true, work = {
            started = true
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalArgumentException("empty config")
            if (bytes.size > ConfigBundle.MAX_TOTAL_BYTES) throw IllegalArgumentException("config too large")
            val bundle = ConfigBundle.isBundle(bytes)
            // 整包与旧版单文件都要能导入；整包先整体校验，任一条目不合法即整包拒绝。
            val text = if (bundle) "" else bytes.toString(Charsets.UTF_8)
            // 整包里的 config_v2.json 与旧版单文件走同一套校验：
            // 内部字段必须能反序列化，否则坏配置落盘后由 load() 的重置兜底冲掉原配置。
            val configText = if (bundle) ConfigBundle.configOf(bytes) else text
            if (configText != null) {
                val node = JsonUtil.toNode(configText) as? com.fasterxml.jackson.databind.JsonNode
                require(node != null && node.isObject && node.path("modelFieldsMap").isObject) { "not a config_v2 json" }
                // 只构造临时字段 Map，不调用会修改注册模型的 ConfigV2.setModelFieldsMap。
                JsonUtil.copyMapper().readValue(node.path("modelFieldsMap").toString(),
                    object : com.fasterxml.jackson.core.type.TypeReference<Map<String, io.github.aw1y2z.sesame.data.ModelFields>>() {})
            }
            FileUtil.backupConfigV2BeforeWrite(uid ?: "")
            FileUtil.backupConfigV2WithRolling(if (uid.isNullOrEmpty()) "默认" else uid)
            if (bundle) {
                // 整包是多个文件，写到第 N 个才失败时前面的已经落盘：逐个记下来，
                // 单文件导入是一次原子替换，失败即原样，不走这条。
                val result = ConfigBundle.read(bytes, FileUtil.MAIN_DIRECTORY_FILE,
                    FileUtil.getUserConfigDirectoryFile(uid), ConfigPreload.getConfigFile(uid),
                    { content, target ->
                        io.github.aw1y2z.sesame.util.AtomicConfigFile.write(content, target)
                        touched = true
                    })
                restored = "，名称映射 ${result.accountFiles + result.sharedFiles} 份"
            } else {
                io.github.aw1y2z.sesame.util.AtomicConfigFile.write(text, ConfigPreload.getConfigFile(uid))
            }
            written = true
            Model.initAllModel()
            ConfigPreload.prepare(uid)
            val success = ConfigV2.INSTANCE.isInit && !ConfigV2.didLastLoadFail()
            if (success && !uid.isNullOrEmpty()) HostBridge.send(context, "restart", uid, null, false)
            success
        }, onSuccess = {
            fieldsVersion++
            ToastUtil.show(this, "导入成功$restored！")
        }, onFailure = {
            if (started && !written && !touched) SettingsIo.restoreUnchanged(uid)
            ToastUtil.show(this, when {
                written -> "文件已导入，但加载失败，请返回重新打开"
                touched -> "导入中断，配置可能已部分写入，请重新导入或用备份恢复"
                else -> "导入失败，原配置未修改"
            })
        })
    }

    internal fun prepareExport(onReady: (String) -> Unit) {
        val uid = userId
        var name = ""
        runEditorIo(work = {
            name = if (uid.isNullOrEmpty()) "默认" else FileUtil.accountLabel(uid)
            true
        }, onSuccess = { onReady("[$name]-config.zip") },
            onFailure = { ToastUtil.show(this, "导出失败，请稍后重试") })
    }

    internal fun exportConfig(uri: android.net.Uri) {
        val uid = userId
        val resolver = applicationContext.contentResolver
        runEditorIo(work = {
            val output = resolver.openOutputStream(uri) ?: throw IllegalStateException("cannot open output")
            // 整包：config_v2.json + 账号目录与共享目录里的选项名称映射，
            // 否则换设备后按 id 存的勾选在配置页里查不到名字。
            output.use { stream ->
                ConfigBundle.write(stream, FileUtil.MAIN_DIRECTORY_FILE,
                    FileUtil.getUserConfigDirectoryFile(uid), ConfigPreload.getConfigFile(uid))
            }
            true
        }, onSuccess = { ToastUtil.show(this, "导出成功！") },
            onFailure = { ToastUtil.show(this, "导出失败！") })
    }

    internal fun deleteConfig() {
        val uid = userId
        runEditorIo(work = { FileUtil.deleteFile(ConfigPreload.getConfigFile(uid)) }, onSuccess = {
            ToastUtil.show(this, "配置删除成功")
            finish()
            SettingsIo.invalidate()
        })
    }

    /** 打开搜索命中：选择型进四级编辑页，其余进三级页并把字段名当搜索词带过去 */
    internal fun openFieldHit(hit: FieldHit) {
        if (!canEditConfig()) return
        if (hit.field.type in SELECTION_FIELD_TYPES) {
            startActivity(
                Intent(this, MiuixSelectionEditActivity::class.java).apply {
                    putExtra(MiuixSelectionEditActivity.EXTRA_USER_ID, userId)
                    putExtra(MiuixSelectionEditActivity.EXTRA_GROUP_CODE, hit.groupCode)
                    putExtra(MiuixSelectionEditActivity.EXTRA_FIELD_CODE, hit.field.code)
                    putExtra(MiuixSelectionEditActivity.EXTRA_MODEL_CODE, hit.modelCode)
                }
            )
        } else {
            startActivity(
                Intent(this, MiuixGroupFieldsActivity::class.java).apply {
                    putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                    putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, hit.groupCode)
                    putExtra(MiuixGroupFieldsActivity.EXTRA_SEARCH_QUERY, hit.field.name ?: hit.field.code)
                }
            )
        }
    }
}

@Composable
fun SettingsContent(activity: MiuixSettingsActivity, userId: String?) {
    val context = LocalContext.current
    var showDeleteDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) activity.exportConfig(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) activity.importConfig(uri)
    }

    // ============ 二级:分组目录 ============
    Scaffold(
        topBar = {
            LogTopBar(
                title = "配置设置",
                onBack = { activity.saveAndFinish() },
                onImport = { importLauncher.launch("*/*") },
                onExport = { activity.prepareExport { exportLauncher.launch(it) } },
                onClear = { showDeleteDialog = true }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        // 全局字段搜索：搜到任意分组下的配置项，直接跳到可编辑处，
        // 免去「进分组→进三级页→再搜一次」的来回切换（如清理各模块黑名单）
        var searchQuery by remember { mutableStateOf("") }
        val query = searchQuery.trim()
        // 命中项连同归属一起攒好，用于结果行显示与跳转
        val hits = remember(userId, query, activity.fieldsVersion) {
            if (query.isEmpty()) emptyList() else buildFieldHits(query)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 搜索框：与三级/四级页同款
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = "",
                    modifier = Modifier.weight(1f),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "搜索",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            Text(
                                "×",
                                fontSize = 16.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(end = 12.dp).clickable { searchQuery = "" }
                            )
                        }
                    }
                )
            }

            if (query.isNotEmpty()) {
                // ============ 搜索结果 ============
                if (hits.isEmpty()) {
                    SmallTitle(text = "无匹配字段")
                } else {
                    // 标题里已是「分组 | 字段名」，summary 再给模型名，两者合起来足以区分同名字段
                    CardColumn {
                        hits.forEach { hit ->
                            ArrowPreference(
                                title = hit.field.name ?: hit.field.code,
                                summary = hit.modelName,
                                onClick = { activity.openFieldHit(hit) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                // ============ 配置分组目录 ============
                CardColumn {
                    ModelGroup.values().forEach { g ->
                        if (Model.getGroupModelConfig(g).isNotEmpty()) {
                            ArrowPreference(title = g.getName(), onClick = {
                                activity.startActivity(
                                    Intent(activity, MiuixGroupFieldsActivity::class.java).apply {
                                        putExtra(MiuixGroupFieldsActivity.EXTRA_USER_ID, userId)
                                        putExtra(MiuixGroupFieldsActivity.EXTRA_GROUP_CODE, g.name)
                                    }
                                )
                            })
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            if (showDeleteDialog) {
                ConfirmDialog(
                    title = "警告",
                    text = "确认删除该配置？",
                    onConfirm = {
                        showDeleteDialog = false
                        activity.deleteConfig()
                    },
                    onDismiss = { showDeleteDialog = false }
                )
            }
        }
    }

}

/** 可在四级页编辑的字段类型（与三级页的分派保持一致） */
private val SELECTION_FIELD_TYPES = setOf("SELECT", "SELECT_ONE", "SELECT_AND_COUNT", "SELECT_AND_COUNT_ONE")

/** 一条搜索命中：字段本身 + 它所属的分组与模型（跳转与展示都需要） */
internal data class FieldHit(
    val groupCode: String,
    val modelCode: String,
    val modelName: String,
    val field: ModelField<*>
)

/**
 * 在全部模块的可见字段里搜关键字。
 * <p>可见性沿用三级页判据（父字段未激活则不可见），保证搜到的字段点进去能看到。
 */
private fun buildFieldHits(query: String): List<FieldHit> {
    val result = ArrayList<FieldHit>()
    ModelGroup.values().forEach { group ->
        Model.getGroupModelConfig(group).values.forEach { modelConfig ->
            val visible = modelConfig.fields.values.filter { it.isVisible(modelConfig) }
            visible.forEach { field ->
                if (fieldMatchesSearch(query, field)) {
                    result.add(
                        FieldHit(
                            groupCode = group.name,
                            modelCode = modelConfig.getCode(),
                            modelName = modelConfig.name ?: "",
                            field = field
                        )
                    )
                }
            }
        }
    }
    return result
}

/**
 * 配置字段编辑项（原地展开编辑）。变更只调 setObjectValue() 写内存，落盘交给页面退出流程，
 * 否则每次拨开关、每次提交输入都要做一次全量序列化 + 写盘 + 备份检查。
 */
@Composable
fun FieldItem(field: ModelField<*>, onFieldChanged: (() -> Unit)? = null) {
    Column(modifier = Modifier.fillMaxWidth()) {
        FieldItemBody(field, onFieldChanged)
        // 字段说明统一在这里渲染；BOOLEAN 的说明由 SwitchPreference(summary) 承载，不重复
        val description = field.description
        if (field.type != "BOOLEAN" && !description.isNullOrBlank()) {
            Text(
                text = description,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
            )
        }
    }
}

@Composable
private fun FieldItemBody(field: ModelField<*>, onFieldChanged: (() -> Unit)? = null) {
    // 用字段名唯一标识展开状态，避免 LazyColumn 复用导致错位
    val fieldKey = "${field.type}:${field.name}"
    var expanded by remember { mutableStateOf(false) }
    var expandedFieldKey by remember { mutableStateOf<String?>(null) }
    when {
        field.type == "BOOLEAN" -> {
            // 以字段编码为 key：行被复用/重排时不要沿用上一个字段的勾选状态
            var checked by remember(field.code) { mutableStateOf(field.value as? Boolean ?: false) }
            SwitchPreference(
                title = field.name ?: "",
                summary = field.description,
                checked = checked,
                onCheckedChange = {
                    checked = it
                    field.setObjectValue(it)
                    onFieldChanged?.invoke()
                }
            )
        }

        field.type in listOf("INTEGER", "MULTIPLY_INTEGER") -> {
            val context = LocalContext.current
            val imf = field as? IntegerModelField
            val maxLimit = imf?.maxLimit
            val lowerLimit = imf?.minLimit
            val current = field.configValue.toIntOrNull() ?: 0
            val limitHint = when {
                lowerLimit == null && maxLimit == null -> ""
                lowerLimit != null && lowerLimit < 0 -> "（-1 表示按最大额度）"
                lowerLimit != null && maxLimit != null -> "（${lowerLimit}~${maxLimit}）"
                maxLimit != null -> "（上限 ${maxLimit}）"
                else -> "（下限 ${lowerLimit}）"
            }
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = if (limitHint.isEmpty()) current.toString() else "$current$limitHint",
                onClick = {
                    expanded = !expanded
                    expandedFieldKey = fieldKey
                }
            )
            if (expanded) {
                var text by remember { mutableStateOf(current.toString()) }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).padding(horizontal = 16.dp)) {
                    TextField(
                        value = text,
                        onValueChange = { input ->
                            val filtered = input.filterIndexed { index, c -> c.isDigit() || (c == '-' && index == 0) }
                            text = filtered
                            val parsed = filtered.toIntOrNull()
                            val belowMin = lowerLimit != null && (parsed == null || parsed < lowerLimit)
                            val aboveMax = maxLimit != null && (parsed == null || parsed > maxLimit)
                            if (!belowMin && !aboveMax) {
                                field.setConfigValue(parsed.toString())
                                onFieldChanged?.invoke()
                            }
                        },
                        label = "",
                    )
                }
            }
        }

        field.type in listOf("STRING", "TEXT") -> {
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = field.configValue,
                onClick = {
                    expanded = !expanded
                    expandedFieldKey = fieldKey
                }
            )
            if (expanded) {
                var text by remember { mutableStateOf(field.configValue ?: "") }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).padding(horizontal = 16.dp)) {
                    TextField(
                        value = text,
                        onValueChange = {
                            text = it
                            field.setObjectValue(it)
                            onFieldChanged?.invoke()
                        },
                        label = "",
                    )
                }
            }
        }

        field.type == "READ_TEXT" || field.type == "URL_TEXT" -> {
            ArrowPreference(title = field.name ?: "", summary = field.configValue)
        }

        field.type in listOf("SELECT", "SELECT_ONE", "SELECT_AND_COUNT", "SELECT_AND_COUNT_ONE") -> {} // 由 GroupFieldsPage 处理
        field.type == "EMPTY" -> {
            val emf = field as? EmptyModelField
            ArrowPreference(title = field.name ?: "", onClick = { emf?.clickRunner?.run() })
        }

        field.type == "LIST" -> {
            val list = (field.value as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = list.joinToString(","),
                onClick = {
                    expanded = !expanded
                    expandedFieldKey = fieldKey
                }
            )
            if (expanded) {
                var text by remember { mutableStateOf(list.joinToString("\n")) }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp).padding(horizontal = 16.dp)) {
                    TextField(
                        value = text,
                        onValueChange = { input ->
                            text = input
                            field.setObjectValue(input.lines().map { it.trim() }.filter { it.isNotEmpty() })
                            onFieldChanged?.invoke()
                        },
                        label = "",
                        singleLine = false,
                        maxLines = 8,
                    )
                }
            }
        }

        field.type == "CHOICE" -> {
            val cmf = field as? ChoiceModelField
            val choiceArray = cmf?.expandKey ?: emptyArray()
            val current = field.value as? Int ?: 0
            if (expandedFieldKey != fieldKey) {
                expanded = false
                expandedFieldKey = null
            }
            ArrowPreference(
                title = field.name ?: "",
                summary = choiceArray.getOrNull(current),
                onClick = {
                    expanded = !expanded
                    expandedFieldKey = fieldKey
                }
            )
            if (expanded) {
                var sel by remember { mutableStateOf(current) }
                Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    choiceArray.forEachIndexed { index, opt ->
                        // 点选即生效（不再需要保存按钮）
                        RadioButtonPreference(
                            title = opt,
                            selected = sel == index,
                            onClick = {
                                sel = index
                                field.setObjectValue(index)
                                onFieldChanged?.invoke()
                            }
                        )
                    }
                }
            }
        }

        else -> {
            Text(text = field.name ?: "", color = MiuixTheme.colorScheme.onBackground)
        }
    }
}
