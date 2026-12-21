package com.zhouyp.justdid.data.remote

import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopConnectionFailureTest {
    @Test
    fun recognizedLanFailuresShowNetworkAdvice() {
        listOf(ConnectException(), NoRouteToHostException(), SocketException(), SocketTimeoutException(), UnknownHostException())
            .forEach { assertTrue(it.javaClass.simpleName, it.isDesktopConnectionFailure()) }
    }

    @Test
    fun diskProtocolAndTlsFailuresKeepTheirOwnAdvice() {
        listOf(FileNotFoundException(), IOException("disk full"), ProtocolException(), SSLHandshakeException("mismatch"), IllegalArgumentException())
            .forEach { assertFalse(it.javaClass.simpleName, it.isDesktopConnectionFailure()) }
    }
}
