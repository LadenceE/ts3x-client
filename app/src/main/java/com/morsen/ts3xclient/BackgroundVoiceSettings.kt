package com.morsen.ts3xclient

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private const val VOICE_CHANNEL = "ts3x_connected_voice"
private const val FIRST_TAP_HANDLED = "voice_notification_prompt_handled"

/** Called only on a user's Connect tap. Remember the first tap even if already granted,
 * so disabling notifications later in Android settings cannot trigger another prompt. */
internal fun shouldRequestVoiceNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 33) return false
    return runCatching {
        val prompts = context.getSharedPreferences("ts3x_permission_prompts", Context.MODE_PRIVATE)
        if (prompts.getBoolean(FIRST_TAP_HANDLED, false)) return false
        prompts.edit().putBoolean(FIRST_TAP_HANDLED, true).apply()
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .take(12).filterIsInstance<Activity>().firstOrNull()
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED &&
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) != true
    }.getOrDefault(false)
}

private data class BackgroundVoiceStatus(
    val notificationsEnabled: Boolean?,
    val channelEnabled: Boolean?,
    val power: MonitoringBackgroundStatus?
)

private fun readVoiceStatus(context: Context): BackgroundVoiceStatus {
    val manager = context.getSystemService(NotificationManager::class.java)
    return BackgroundVoiceStatus(
        notificationsEnabled = runCatching { manager?.areNotificationsEnabled() }.getOrNull(),
        channelEnabled = runCatching {
            manager?.getNotificationChannel(VOICE_CHANNEL)?.importance?.let {
                it != NotificationManager.IMPORTANCE_NONE
            }
        }.getOrNull(),
        power = runCatching { monitoringBackgroundStatus(context) }.getOrNull()
    )
}

@Composable
internal fun BackgroundVoiceSettings() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember(context) { mutableStateOf(readVoiceStatus(context)) }
    var unavailable by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state = readVoiceStatus(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    val notificationSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    fun open(vararg choices: Intent) {
        unavailable = choices.none { intent -> runCatching { context.startActivity(intent) }.isSuccess }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("后台语音", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Text(
            "连接后可在后台继续通话。若要在锁屏上使用语音卡片，请开启下方两项通知，并允许系统显示锁屏通知。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        VoiceSettingRow(
            when (state.notificationsEnabled) {
                true -> "应用通知已开启"
                false -> "应用通知已关闭"
                null -> "无法读取通知状态"
            },
            "通知设置"
        ) { open(notificationSettings, appDetails) }
        VoiceSettingRow(
            when (state.channelEnabled) {
                true -> "语音卡片通知已开启"
                false -> "语音卡片通知已关闭"
                null -> "首次连接后可设置语音卡片"
            },
            "卡片设置",
            enabled = state.channelEnabled != null
        ) {
            open(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, VOICE_CHANNEL),
                notificationSettings, appDetails
            )
        }
        val power = state.power
        VoiceSettingRow(
            when {
                power == null -> "无法读取省电限制"
                power.backgroundRestricted -> "系统已限制后台运行"
                power.batteryExempt -> "电池优化已关闭"
                else -> "系统电池优化已开启"
            },
            "应用设置"
        ) { open(appDetails, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        if (power?.needsSetup == true) {
            Text(
                "若锁屏后语音中断，可在应用设置的电池选项中允许后台运行。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (unavailable) Text("请在系统设置中打开此应用的详情。", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun VoiceSettingRow(label: String, action: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(enabled = enabled, onClick = onClick) { Text(action) }
    }
}
