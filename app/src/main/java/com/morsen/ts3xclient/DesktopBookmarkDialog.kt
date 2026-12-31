package com.morsen.ts3xclient

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class BookmarkPlan(
    val batch: BookmarkBatch,
    val preview: BookmarkPreview,
    val uids: List<String>
)

@Composable
internal fun DesktopBookmarkDialog(
    backend: Ts3jBackend,
    store: ServerProfileStore,
    onDismiss: () -> Unit,
    onImported: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // No address text, document URI or migration choices belong in saved instance state.
    var text by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf<BookmarkPlan?>(null) }
    var uid by remember { mutableStateOf("") }
    var bindExisting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val current = plan
    val scroll = remember(current) { LazyListState() }
    val changes = (current?.preview?.added ?: 0) +
        (if (bindExisting && uid.isNotEmpty()) current?.preview?.bindable ?: 0 else 0)

    fun preview(source: () -> Result<BookmarkBatch>) {
        if (busy || plan != null) return
        busy = true
        error = null
        scope.launch {
            try {
                val batch = withContext(Dispatchers.IO) { source() }.getOrElse {
                    error = it.message ?: "无法解析收藏，请检查地址格式。"
                    return@launch
                }
                plan = withContext(Dispatchers.IO) {
                    val existing = store.list()
                    check(store.lastError == null)
                    BookmarkPlan(batch, DesktopBookmarks.preview(batch, existing), backend.identityUids())
                }
                uid = ""
                bindExisting = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "无法读取收藏。请检查文件格式，并确认手机已解锁。"
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            text = ""
            preview {
                require(uri.scheme == "content")
                checkNotNull(context.contentResolver.openInputStream(uri)).use { DesktopBookmarks.read(it) }
            }
        }
    }

    fun confirm(selection: BookmarkPlan) {
        if (busy || changes == 0) return
        busy = true
        error = null
        val chosen = uid
        val attach = bindExisting && chosen.isNotEmpty()
        scope.launch {
            try {
                val result: Result<BookmarkImportResult> = withContext(Dispatchers.IO) {
                    if (chosen.isNotEmpty() && chosen !in backend.identityUids()) {
                        Result.failure(IllegalStateException("所选身份已不可用。请检查身份后重新预览。"))
                    } else {
                        store.importBookmarks(selection.batch, chosen, attach)
                    }
                }
                val summary = result.getOrElse {
                    error = it.message ?: "导入失败，请检查设备存储。"
                    return@launch
                }
                text = ""
                Toast.makeText(context,
                    "新增 ${summary.added} 条，补绑身份 ${summary.bound} 条，跳过 ${summary.skipped} 条已有收藏。",
                    Toast.LENGTH_LONG).show()
                onImported()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "无法完成导入，请检查手机存储后重试。"
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy || current == null) onDismiss() },
        title = { Text(if (current == null) "导入电脑收藏" else "确认收藏与身份") },
        text = {
            LazyColumn(
                state = scroll,
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (current == null) {
                    item {
                        Text("在电脑 TS3 中同步后导出身份，在手机应用的「设置」中导入身份 INI 文件，再按身份分批导入收藏。")
                    }
                    item {
                        Text("仅在本机导入名称、地址和端口，不支持 TS3 账号登录或云同步。请勿粘贴密码、私钥或身份文件。",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    item {
                        OutlinedButton(
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                runCatching { picker.launch(arrayOf("text/*")) }
                                    .onFailure { error = "无法打开文件选择器，请改用粘贴。" }
                            }
                        ) { Text("选择 UTF-8 文本文件") }
                    }
                    item {
                        OutlinedTextField(
                            value = text,
                            enabled = !busy,
                            onValueChange = { input ->
                                error = when {
                                    input.length > DesktopBookmarks.MAX_BYTES ||
                                        input.toByteArray(Charsets.UTF_8).size > DesktopBookmarks.MAX_BYTES ->
                                        "内容过长，请拆成多个小文件。"
                                    DesktopBookmarks.containsSecrets(input) ->
                                        "已拒绝含凭据或不支持参数的内容。请只粘贴服务器地址和名称。"
                                    else -> null
                                }
                                text = if (error == null) input else ""
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            label = { Text("或粘贴地址，每行一条") },
                            placeholder = { Text("voice.example.org:9987\nts3server://ts.example.org") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 5
                        )
                    }
                    item {
                        Text("可在地址前加名称，用 Tab 键分隔。默认端口为 9987。TS3 链接只支持 port 参数。每批最多 ${DesktopBookmarks.MAX_ENTRIES} 条、${DesktopBookmarks.MAX_BYTES / 1024} KiB。",
                            style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    val stats = current.preview
                    val batch = current.batch
                    item {
                        Text("新增 ${stats.added} 条 · 已收藏 ${stats.existing} 条 · 批内重复 ${batch.duplicateCount} 条",
                            style = MaterialTheme.typography.titleSmall)
                        Text("重复地址保留第一条。默认跳过已收藏的地址，保留原名称、密码和身份。",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (batch.invalidLines.isNotEmpty()) {
                        item {
                            val lines = batch.invalidLines.joinToString("、", limit = 10, truncated = "…")
                            Text("将跳过 ${batch.invalidLines.size} 条无效地址（第 ${lines} 行）。",
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    item {
                        IdentityChoice(current.uids, uid, enabled = !busy, allowDefault = true) {
                            uid = it
                            bindExisting = false
                        }
                        Text(
                            if (uid.isEmpty()) "本批只导入地址。要沿用电脑端权限，请先导入并选择原身份。"
                            else "请核对电脑端 UID 是否为 $uid。服务器按身份分配权限，导入不会切换默认身份。",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (stats.bindable > 0) {
                        item {
                            val enabled = uid.isNotEmpty() && !busy
                            Row(
                                modifier = Modifier.fillMaxWidth().toggleable(
                                    value = bindExisting, enabled = enabled, role = Role.Checkbox,
                                    onValueChange = { bindExisting = it }
                                ).padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = bindExisting, onCheckedChange = null, enabled = enabled)
                                Text("为 ${stats.bindable} 条尚未绑定的已有收藏补上所选身份",
                                    modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    item {
                        HorizontalDivider()
                        Text("去重后的地址（${batch.entries.size}）", modifier = Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.titleSmall)
                    }
                    items(batch.entries) { entry ->
                        val host = if (':' in entry.host) "[${entry.host}]" else entry.host
                        Column {
                            if (entry.name.isNotBlank()) Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$host:${entry.port}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                TextButton(
                    enabled = !busy && if (current == null) text.isNotBlank() else changes > 0,
                    onClick = {
                        if (current == null) {
                            val pasted = text
                            preview { DesktopBookmarks.parse(pasted) }
                        } else confirm(current)
                    }
                ) {
                    Text(when {
                        busy -> "处理中…"
                        current == null -> "预览"
                        changes == 0 -> "没有可导入的收藏"
                        else -> "确认导入 $changes 条"
                    })
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy || current == null,
                onClick = {
                    if (current == null) onDismiss()
                    else {
                        plan = null
                        error = null
                    }
                }
            ) { Text(if (current == null) "取消" else "返回") }
        }
    )
}
