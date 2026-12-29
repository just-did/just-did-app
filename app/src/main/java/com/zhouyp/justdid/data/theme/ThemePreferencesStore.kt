package com.zhouyp.justdid.data.theme

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.preferencesDataStore
import com.zhouyp.justdid.domain.theme.AppearanceMode
import com.zhouyp.justdid.domain.theme.ThemeKey
import kotlinx.coroutines.flow.first

private val Context.themeSettings by preferencesDataStore(name="theme_settings")
class ThemePreferencesStore(context:Context,private val dataStore:DataStore<Preferences> = context.themeSettings) {
    companion object {
        private val ACTIVE_ID=stringPreferencesKey("activeId")
        private val ACTIVE_VERSION=intPreferencesKey("activeVersion")
        private val GOOD=stringPreferencesKey("lastKnownGood")
        private val PENDING=stringPreferencesKey("pendingActivation")
        private val STARTED=booleanPreferencesKey("pendingRenderStarted")
        private val MODE=stringPreferencesKey("appearanceMode")
    }
    data class State(val active:ThemeKey,val lastKnownGood:ThemeKey?,val pending:ThemeKey?,val mode:AppearanceMode,val pendingRenderStarted:Boolean=false)
    private fun encode(key:ThemeKey)="${key.id}:${key.version}"
    private fun decode(value:String?):ThemeKey? {
        val parts=value?.split(':')?:return null
        if(parts.size!=2||!ThemePackageVerifier.ID.matches(parts[0]))return null
        val v=parts[1].toIntOrNull()?.takeIf{it>0}?:return null
        return ThemeKey(parts[0],v)
    }
    suspend fun read():State {
        val p=dataStore.data.first()
        return State(decode(p[ACTIVE_ID]?.let { id->"$id:${p[ACTIVE_VERSION] ?: 0}" })?:ThemeKey.Builtin,decode(p[GOOD]),decode(p[PENDING]),runCatching{AppearanceMode.valueOf(p[MODE]?: "SYSTEM")}.getOrDefault(AppearanceMode.SYSTEM),p[PENDING]!=null&&(p[STARTED]?:true))
    }
    suspend fun pending(key:ThemeKey){dataStore.edit{it[PENDING]=encode(key);it[STARTED]=false}}
    suspend fun beginPending(key:ThemeKey):Boolean{
        var matched=false
        dataStore.edit{if(decode(it[PENDING])==key){it[STARTED]=true;matched=true}}
        return matched
    }
    suspend fun cancelPending(){dataStore.edit{it.remove(PENDING);it.remove(STARTED)}}
    suspend fun activate(key:ThemeKey){dataStore.edit{it[ACTIVE_ID]=key.id;it[ACTIVE_VERSION]=key.version;it[GOOD]=encode(key);it.remove(PENDING);it.remove(STARTED)}}
    suspend fun fallback(){dataStore.edit{it[ACTIVE_ID]=ThemeKey.Builtin.id;it[ACTIVE_VERSION]=ThemeKey.Builtin.version;it.remove(PENDING);it.remove(STARTED)}}
    suspend fun removed(key:ThemeKey){dataStore.edit{if(decode(it[GOOD])==key)it.remove(GOOD)}}
    suspend fun mode(mode:AppearanceMode){dataStore.edit{it[MODE]=mode.name}}
}
