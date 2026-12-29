package com.zhouyp.justdid.data.theme
import android.content.Context
import android.content.pm.ApplicationInfo

/** Test public key is shipped only in a debuggable test APK. */
internal object ThemeTestTrust {
    fun permits(context:Context):Boolean = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
}
