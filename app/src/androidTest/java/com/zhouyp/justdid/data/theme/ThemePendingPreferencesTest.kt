package com.zhouyp.justdid.data.theme

import androidx.datastore.preferences.core.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zhouyp.justdid.domain.theme.ThemeKey
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ThemePendingPreferencesTest {
    @Test fun queuedAndStartedPersistAndLegacyPendingIsTreatedAsStarted()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        // Instrumentation runs under target UID. Use ONLY a unique isolated cache file, not theme_settings.
        val file=File(context.cacheDir,"pending-test-${UUID.randomUUID()}.preferences_pb")
        val key=ThemeKey("example.demo",1)
        var scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        fun store()=PreferenceDataStoreFactory.create(scope=scope,produceFile={file})
        var data=store()
        var prefs=ThemePreferencesStore(context,data)
        try{
            prefs.pending(key)
            assertEquals(ThemeKey.Builtin,prefs.read().active)
            assertEquals(key,prefs.read().pending);assertFalse(prefs.read().pendingRenderStarted)
            scope.coroutineContext[Job]!!.cancelAndJoin()
            scope=CoroutineScope(SupervisorJob()+Dispatchers.IO);data=store();prefs=ThemePreferencesStore(context,data)
            assertEquals(key,prefs.read().pending);assertFalse(prefs.read().pendingRenderStarted)
            assertFalse(prefs.beginPending(ThemeKey("example.other",1)))
            assertTrue(prefs.beginPending(key))
            scope.coroutineContext[Job]!!.cancelAndJoin()
            scope=CoroutineScope(SupervisorJob()+Dispatchers.IO);data=store();prefs=ThemePreferencesStore(context,data)
            assertTrue(prefs.read().pendingRenderStarted)
            prefs.cancelPending();assertNull(prefs.read().pending);assertFalse(prefs.read().pendingRenderStarted)
            data.edit{it[stringPreferencesKey("pendingActivation")]="example.demo:1";it.remove(booleanPreferencesKey("pendingRenderStarted"))}
            assertTrue(prefs.read().pendingRenderStarted)
            prefs.fallback();assertNull(prefs.read().pending);assertFalse(prefs.read().pendingRenderStarted)
            prefs.pending(key);assertTrue(prefs.beginPending(key));prefs.activate(key)
            assertEquals(key,prefs.read().active);assertEquals(key,prefs.read().lastKnownGood)
            assertNull(prefs.read().pending);assertFalse(prefs.read().pendingRenderStarted)
        }finally{
            scope.coroutineContext[Job]!!.cancelAndJoin()
            file.delete()
        }
    }
}
