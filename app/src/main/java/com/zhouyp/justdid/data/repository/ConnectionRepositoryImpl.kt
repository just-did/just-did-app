package com.zhouyp.justdid.data.repository

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.zhouyp.justdid.data.remote.isDesktopConnectionFailure
import com.zhouyp.justdid.data.remote.withDesktopSwitchAdapterHint
import com.zhouyp.justdid.domain.repository.ConnectionRepository
import com.zhouyp.justdid.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ConnectionRepositoryImpl @Inject constructor(
    private val settingsRepository: SettingsRepository,
    @ApplicationContext private val context: Context
) : ConnectionRepository {

    private val _isConnected = MutableStateFlow(false)
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private val gate = ConnectionAttemptGate()
    private val settingsWrite = Mutex()

    private val healthCheckClient = OkHttpClient.Builder()
        .connectTimeout(1, TimeUnit.SECONDS)
        .readTimeout(1, TimeUnit.SECONDS)
        .build()

    companion object {
        private const val TAG = "ConnectionRepo"
    }

    private enum class HealthCheck { CONNECTED, NETWORK_FAILURE, UNAVAILABLE }

    init {
        // Capture before launching: a user scan can supersede this startup read.
        val ticket = gate.startupTicket()
        scope.launch {
            val health = try {
                val cachedUrl = settingsRepository.getMasterRootUrl()
                if (!gate.isCurrent(ticket)) return@launch
                if(cachedUrl==null) {
                    applyConnection(ticket,false)
                    return@launch
                }
                checkHealth(cachedUrl)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG,"Startup connection settings read failed",e)
                HealthCheck.UNAVAILABLE
            }
            currentCoroutineContext().ensureActive()
            val success=health==HealthCheck.CONNECTED
            if(applyConnection(ticket,success)&&!success) {
                notifyFailure(ConnectionOrigin.STARTUP,health){gate.isCurrent(ticket)}
            }
        }
    }

    override suspend fun connectToMaster(url: String): Boolean {
        if (!isValidUrl(url)) {
            showToast("二维码有误，连接失败")
            return false
        }
        val ticket = synchronized(gate) {
            val next = gate.beginManual()
            _isConnected.value = false
            stopPollingJobLocked()
            next
        }
        try {
            // Ordered writes prevent an older concurrent scan from restoring its URL.
            // Network work never holds this mutex or the short state monitor.
            try {
                settingsWrite.withLock {
                    if (!gate.isCurrent(ticket)) return false
                    settingsRepository.setMasterRootUrl(url)
                }
            } catch(cancelled:CancellationException) {
                throw cancelled
            } catch(e:Exception) {
                Log.e(TAG,"Manual connection settings write failed",e)
                currentCoroutineContext().ensureActive()
                if(applyConnection(ticket,false))notifyFailure(ConnectionOrigin.MANUAL,HealthCheck.UNAVAILABLE){gate.isCurrent(ticket)}
                return false
            }
            if (!gate.isCurrent(ticket)) return false
            val health = checkHealth(url)
            currentCoroutineContext().ensureActive()
            val success = health == HealthCheck.CONNECTED
            val applied = applyConnection(ticket, success)
            if (applied && !success) {
                notifyFailure(ConnectionOrigin.MANUAL,health) { gate.isCurrent(ticket) }
            }
            return applied && success
        } catch (cancelled: CancellationException) {
            // The new URL may already have been persisted; never claim it is connected.
            applyConnection(ticket, false)
            throw cancelled

        }
    }

    private fun applyConnection(ticket:Long, success:Boolean):Boolean = synchronized(gate) {
        if (!gate.completeAttempt(ticket, success)) return@synchronized false
        _isConnected.value = success
        if (success) startPollingInternalLocked() else stopPollingJobLocked()
        true
    }

    override fun startPolling(): Unit = synchronized(gate) {
        gate.resumePolling()
        if (_isConnected.value && pollingJob?.isActive != true) startPollingInternalLocked()
    }

    override fun stopPolling(): Unit = synchronized(gate) {
        gate.pausePolling()
        stopPollingJobLocked()
    }

    private fun stopPollingJobLocked() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun startPollingInternalLocked() {
        stopPollingJobLocked()
        val owner = gate.beginPoll() ?: return
        pollingJob = scope.launch {
            try {
                while (isActive) {
                    delay(60_000)
                    if (!gate.isCurrent(owner)) break
                    val health = try {
                        val url=settingsRepository.getMasterRootUrl() ?: break
                        checkHealth(url)
                    } catch(cancelled:CancellationException) {
                        throw cancelled
                    } catch(e:Exception) {
                        Log.e(TAG,"Polling settings read failed",e)
                        HealthCheck.UNAVAILABLE
                    }
                    currentCoroutineContext().ensureActive()
                    if (health != HealthCheck.CONNECTED) {
                        val applied = synchronized(gate) {
                            if (!gate.completePollFailure(owner)) false
                            else { _isConnected.value = false; true }
                        }
                        if (applied) {
                            notifyFailure(ConnectionOrigin.POLL,health) { gate.isCurrent(owner) }
                        }
                        break
                    }
                }
            } finally {
                synchronized(gate) {
                    // An old cancelled job must not clear a replacement job.
                    if (gate.isCurrent(owner)) pollingJob = null
                }
            }
        }
    }
    private suspend fun checkHealth(url: String): HealthCheck {
        return withContext(Dispatchers.IO) {
            try {
                val fullUrl = "$url/health"
                Log.d(TAG, "健康检查请求: $fullUrl")
                val request = Request.Builder()
                    .url(fullUrl)
                    .get()
                    .build()
                healthCheckClient.newCall(request).execute().use { response ->
                    Log.d(TAG, "健康检查响应: code=${response.code}, message=${response.message}")
                    if (response.isSuccessful) HealthCheck.CONNECTED else HealthCheck.UNAVAILABLE
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG, "健康检查异常: ${e.javaClass.simpleName}: ${e.message}", e)
                if (e.isDesktopConnectionFailure()) HealthCheck.NETWORK_FAILURE else HealthCheck.UNAVAILABLE
            }
        }
    }

    private fun isValidUrl(url: String): Boolean {
        return try {
            URL(url)
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun notifyFailure(origin:ConnectionOrigin,result: HealthCheck, stillCurrent: () -> Boolean) {
        if(!shouldShowConnectionFailure(origin))return
        showToast(
            if (result == HealthCheck.NETWORK_FAILURE) context.withDesktopSwitchAdapterHint("连接失败")
            else "连接失败",
            stillCurrent
        )
    }

    private suspend fun showToast(message: String, stillCurrent: () -> Boolean = { true }) {
        withContext(Dispatchers.Main) {
            if (stillCurrent()) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}

/** One request generation and one poll owner. All mutable results and job changes
 * are committed under the same monitor by the repository; I/O stays outside it.
 */
internal class ConnectionAttemptGate {
    internal data class PollOwner(val attempt:Long,val serial:Long)
    private var generation=0L
    private var pollSerial=0L
    private var allowed=true
    private var connected=false
    private var requestPending=true

    @Synchronized fun startupTicket():Long = generation
    @Synchronized fun beginManual():Long {
        pollSerial++
        requestPending=true
        connected=false
        return ++generation
    }
    @Synchronized fun isCurrent(ticket:Long):Boolean = ticket==generation
    @Synchronized fun completeAttempt(ticket:Long, success:Boolean):Boolean {
        if(ticket!=generation||!requestPending)return false
        connected=success
        requestPending=false
        return true
    }
    @Synchronized fun pausePolling(){allowed=false;pollSerial++}
    @Synchronized fun resumePolling(){allowed=true}
    @Synchronized fun beginPoll():PollOwner? =
        if(allowed&&connected&&!requestPending)PollOwner(generation,++pollSerial)else null
    @Synchronized fun isCurrent(owner:PollOwner):Boolean =
        allowed&&owner.attempt==generation&&owner.serial==pollSerial
    @Synchronized fun completePollFailure(owner:PollOwner):Boolean {
        if(!isCurrent(owner)||!connected)return false
        connected=false
        return true
    }
}
internal enum class ConnectionOrigin { STARTUP, MANUAL, POLL }
internal fun shouldShowConnectionFailure(origin:ConnectionOrigin):Boolean = origin!=ConnectionOrigin.STARTUP
