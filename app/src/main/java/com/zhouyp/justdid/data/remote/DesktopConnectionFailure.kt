package com.zhouyp.justdid.data.remote

import android.content.Context
import com.zhouyp.justdid.R
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 只识别可明确归因于网络的异常，不把证书、协议或本地文件错误当作断网。 */
internal fun Throwable.isDesktopConnectionFailure(): Boolean =
    this is SocketException || this is SocketTimeoutException || this is UnknownHostException

internal fun Context.withDesktopSwitchAdapterHint(message: String): String {
    val separator = if (message.endsWith('。') || message.endsWith('！') || message.endsWith('？')) "" else "。"
    return message + separator + getString(R.string.desktop_switch_adapter_hint)
}

internal fun Context.desktopConnectionFailureMessage(error: Throwable, message: String): String =
    if (error.isDesktopConnectionFailure()) withDesktopSwitchAdapterHint(message) else message
