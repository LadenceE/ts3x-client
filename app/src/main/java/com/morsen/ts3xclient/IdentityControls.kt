package com.morsen.ts3xclient

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/** Only public UIDs are displayed. An empty binding is pinned on the first successful login. */
@Composable
internal fun IdentityChoice(
    uids: List<String>,
    selected: String,
    enabled: Boolean,
    allowDefault: Boolean,
    onChoose: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val label = when {
        selected.isBlank() && uids.isEmpty() -> "首次连接时创建独立身份"
        selected.isBlank() -> "首次连接时使用默认身份"
        selected !in uids -> "原身份不可用，请重新选择"
        else -> (if (allowDefault) "服务器身份 " else "默认身份 ") + selected.take(12) + "…"
    }
    Box {
        OutlinedButton(
            onClick = { expanded = true }, enabled = enabled && uids.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(label) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (allowDefault) {
                DropdownMenuItem(
                    text = { Text("下次连接使用默认身份并记住") },
                    onClick = { expanded = false; onChoose("") }
                )
            }
            uids.forEach { uid ->
                DropdownMenuItem(
                    text = { Text(if (selected == uid) "✓ $uid" else uid) },
                    onClick = { expanded = false; onChoose(uid) }
                )
            }
        }
    }
}

@Composable
internal fun ConfirmCopyIdentity(
    backend: Ts3jBackend, uid: String, onDismiss: () -> Unit, onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("将身份私钥复制到剪贴板？") },
        text = { Text("要复制的 UID 为 $uid。剪贴板可能被其他应用读取或同步。任何获得副本的人都能使用此身份。请仅在可信设备上操作，用完立即清除剪贴板。") },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                val copied = runCatching {
                    val export = checkNotNull(backend.exportIdentity(uid))
                    val clip = ClipData.newPlainText("TS3 identity", export)
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                    checkNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
                }
                onMessage(if (copied.isSuccess) "已复制，请妥善保管并及时清除剪贴板。" else "复制失败，原身份已保留。")
            }) { Text("确认复制") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
