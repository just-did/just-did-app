package com.zhouyp.justdid.data.theme
import android.content.Context

/** Release builds never accept the debug trust anchor. */
internal object ThemeTestTrust {
    fun permits(context:Context):Boolean = false
}
