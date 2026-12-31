package com.morsen.ts3xclient

/** Explicit commands are idempotent even if System UI delivers a double tap. */
internal enum class VoiceAction(val label: String) {
    MUTE("静音"), UNMUTE("开麦"), SILENCE("关闭声音"), LISTEN("打开声音"),
    TALK("开始说话"), RELEASE("停止说话"), LEAVE("断开");

    val opensMicrophone get() = this == TALK || this == UNMUTE
}

/** No server, channel, identity or user-supplied text may appear on the lock screen. */
internal data class VoiceCard(
    val title: String,
    val detail: String,
    val actions: List<VoiceAction>,
    val connecting: Boolean = false
) {
    companion object {
        val pending = VoiceCard("正在连接 TS3", "等待服务器响应", emptyList(), true)

        fun active(stats: AudioStats, microphone: Boolean): VoiceCard {
            val ptt = stats.inputMode == AudioInputMode.PTT
            val talking = ptt && stats.captureActive && !stats.captureFailed
            val primary = when {
                !stats.attached || !microphone -> null
                stats.inputMuted -> VoiceAction.UNMUTE
                talking -> VoiceAction.RELEASE
                ptt -> VoiceAction.TALK
                else -> VoiceAction.MUTE
            }
            val title = when {
                !stats.attached -> "音频不可用"
                !microphone -> "仅收听"
                stats.inputMuted -> "麦克风已静音"
                stats.captureFailed -> "录音失败"
                talking -> "PTT 发言中"
                ptt -> "PTT 待机"
                !stats.captureActive -> "麦克风未启动"
                else -> "语音激活"
            }
            val detail = when {
                !stats.attached -> "请返回应用重连"
                stats.playbackMuted -> "声音已关闭"
                !microphone -> "返回应用检查权限"
                stats.captureFailed && !ptt -> "返回应用重试"
                talking -> "点按停止说话"
                ptt && !stats.inputMuted -> "点按开始说话"
                else -> "TS3 语音通话"
            }
            return VoiceCard(title, detail, buildList {
                if (primary != null) add(primary)
                if (stats.attached) add(if (stats.playbackMuted) VoiceAction.LISTEN else VoiceAction.SILENCE)
                add(VoiceAction.LEAVE)
            })
        }
    }
}
