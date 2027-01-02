package com.zhouyp.justdid.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.domain.repository.SettingsRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Actual OkHttp /health against disposable loopback servers. The settings
 * repository is in-memory; no installed app preferences or diary are modified. */
@RunWith(AndroidJUnit4::class)
class ConnectionStartupIntegrationTest {
    private class Settings(initial:String?):SettingsRepository {
        @Volatile var url=initial
        override suspend fun getMasterRootUrl()=url
        override suspend fun setMasterRootUrl(url:String){this.url=url}
    }

    private class HealthServer(private val code:Int,hold:Boolean=false):AutoCloseable {
        private val server=ServerSocket(0,8,InetAddress.getByName("127.0.0.1"))
        val url="http://127.0.0.1:${server.localPort}"
        val received=CountDownLatch(1)
        val released=CountDownLatch(if(hold)1 else 0)
        val answered=CountDownLatch(1)
        @Volatile var requestLine:String?=null
        private val worker=thread(isDaemon=true,name="test-health-${server.localPort}"){
            try{
                server.accept().use{socket->
                    socket.soTimeout=4000
                    val input=socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    requestLine=input.readLine()
                    while(!input.readLine().isNullOrEmpty()){}
                    received.countDown()
                    released.await(4,TimeUnit.SECONDS)
                    val reason=if(code==200)"OK" else "Unavailable"
                    socket.getOutputStream().write("HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    socket.getOutputStream().flush()
                }
            }catch(_:Exception) {
                // A cancelled or timed-out health check may close its test socket.
            }finally{answered.countDown()}
        }
        override fun close(){released.countDown();server.close();worker.join(1000)}
    }

    @Test fun startupSuccessAndExplicitFailureUseRealHealthChecks()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        HealthServer(200).use{ok->
            HealthServer(503).use{bad->
                val settings=Settings(ok.url)
                val repo=ConnectionRepositoryImpl(settings,context)
                try{
                    withTimeout(10_000){repo.isConnected.first{it}}
                    assertEquals("GET /health HTTP/1.1",ok.requestLine)
                    assertFalse(repo.connectToMaster("not-a-url"))
                    assertTrue(repo.isConnected.value)
                    assertEquals(ok.url,settings.url)
                    assertFalse(repo.connectToMaster(bad.url))
                    assertEquals("GET /health HTTP/1.1",bad.requestLine)
                    assertFalse(repo.isConnected.value)
                    assertEquals(bad.url,settings.url)
                }finally{repo.stopPolling()}
            }
        }
    }

    @Test fun lateCachedFailureCannotOverwriteNewSuccessfulManualHealthCheck()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        HealthServer(503,true).use{old->
            HealthServer(200).use{fresh->
                val settings=Settings(old.url)
                val repo=ConnectionRepositoryImpl(settings,context)
                try{
                    assertTrue(withContext(Dispatchers.IO){old.received.await(10,TimeUnit.SECONDS)})
                    assertTrue(repo.connectToMaster(fresh.url))
                    assertEquals("GET /health HTTP/1.1",fresh.requestLine)
                    old.released.countDown()
                    assertTrue(withContext(Dispatchers.IO){old.answered.await(5,TimeUnit.SECONDS)})
                    delay(300)
                    assertTrue(repo.isConnected.value)
                    assertEquals(fresh.url,settings.url)
                }finally{old.released.countDown();repo.stopPolling()}
            }
        }
    }
}
