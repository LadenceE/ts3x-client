package com.morsen.ts3xclient

import com.github.manevolent.ts3j.protocol.socket.client.HandshakeRejectedException
import com.github.manevolent.ts3j.protocol.socket.client.HandshakeRejectedException.Reason
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException

/** Only the category and reviewed copy may cross the boundary to the UI or diagnostics. */
internal enum class ConnectionIssue(val title: String, val advice: String) {
    ADDRESS("无法解析服务器地址", "请核对域名，检查 DNS 或 VPN 设置。也可以尝试输入服务器 IP 和语音端口。"),
    UNREACHABLE("无法访问服务器", "请检查手机网络、VPN 和服务器地址，确认服务器已开启并允许 UDP 语音连接。"),
    TIMEOUT("连接超时", "未能及时完成连接。请核对服务器地址和 UDP 语音端口，或切换 Wi-Fi 与移动网络后重试。"),
    INTERRUPTED("连接中断", "连接在进入服务器前断开了。请检查网络和服务器状态后重试。"),
    PASSWORD("服务器密码错误", "请在收藏列表中编辑此服务器，更新服务器密码后重试。"),
    IDENTITY("服务器拒绝了当前身份", "请检查所选身份和服务器要求的身份安全等级，或导入有权限的电脑端 TS3 身份。"),
    MISSING_IDENTITY("所选身份不可用", "请重新导入此身份，或在服务器收藏中选择其他身份后重试。"),
    IDENTITY_STORE("无法读取或保存身份", "请解锁手机，检查可用存储空间后重试。如仍失败，请在设置中检查身份或重新导入备份。"),
    VERSION("服务器要求更高的客户端版本", "请更新客户端，或联系管理员确认服务器支持的 TS3 版本。"),
    FULL("服务器已满", "请等待其他成员离开后重试，或联系服务器管理员。"),
    BANNED("访问已被服务器封禁", "请联系服务器管理员确认封禁原因和解除时间。"),
    NICKNAME("服务器不接受此昵称", "请在设置中更换昵称，避免重名、特殊字符或过长的名称。"),
    THROTTLED("连接请求过于频繁", "请稍等片刻再试，避免连续点击连接。"),
    PERMISSION("服务器拒绝访问", "请确认此服务器选用了有权限的身份，或联系管理员检查权限。"),
    REJECTED("服务器拒绝了连接", "服务器没有给出可识别的原因。请联系管理员检查连接记录和客户端兼容性。"),
    UNKNOWN("连接失败", "无法确定失败原因。请检查服务器地址、语音端口和网络后重试。")
}

internal class ConnectionFailure(val issue: ConnectionIssue) : IOException(issue.name)

/** Keep local identity failures distinct from a remote refusal, even for I/O errors. */
internal fun <T> readingConnectionIdentity(load: () -> T): T =
    try {
        load()
    } catch (error: Exception) {
        val issue = generateSequence<Throwable>(error) { it.cause }.take(12).firstNotNullOfOrNull(::identityIssue)
        throw ConnectionFailure(issue ?: ConnectionIssue.IDENTITY_STORE)
    }

private fun identityIssue(error: Throwable): ConnectionIssue? = when (error.message) {
    "Saved identity unavailable. Import it again or choose another identity for this server." ->
        ConnectionIssue.MISSING_IDENTITY
    "Cannot read saved identities. Check device storage and unlock the device." ->
        ConnectionIssue.IDENTITY_STORE
    else -> null
}

internal fun connectionIssue(error: Throwable?): ConnectionIssue {
    if (error == null) return ConnectionIssue.INTERRUPTED
    val causes = generateSequence(error) { it.cause }.take(12).toList()
    causes.filterIsInstance<ConnectionFailure>().firstOrNull()?.let { return it.issue }
    causes.firstNotNullOfOrNull(::identityIssue)?.let { return it }
    val rejection = causes.filterIsInstance<HandshakeRejectedException>().firstOrNull()
    if (rejection != null) return when (rejection.reason) {
        Reason.PASSWORD -> ConnectionIssue.PASSWORD
        Reason.IDENTITY -> ConnectionIssue.IDENTITY
        Reason.VERSION -> ConnectionIssue.VERSION
        Reason.FULL -> ConnectionIssue.FULL
        Reason.BANNED -> ConnectionIssue.BANNED
        Reason.NICKNAME -> ConnectionIssue.NICKNAME
        Reason.THROTTLED -> ConnectionIssue.THROTTLED
        Reason.PERMISSION -> ConnectionIssue.PERMISSION
        else -> ConnectionIssue.REJECTED
    }
    return when {
        causes.any { it is UnknownHostException } -> ConnectionIssue.ADDRESS
        causes.any { it is TimeoutException || it is SocketTimeoutException } -> ConnectionIssue.TIMEOUT
        causes.any { it is SocketException } -> ConnectionIssue.UNREACHABLE
        causes.any { it is IOException } -> ConnectionIssue.INTERRUPTED
        else -> ConnectionIssue.UNKNOWN
    }
}
