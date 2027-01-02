package com.zhouyp.justdid.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography as MaterialTypography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** Fixed host-native page geometry. Theme font family, weight, tracking and
 * the rest of the text style remain intact; no effect on the dynamic home. */
internal fun nativePageTypography(theme:MaterialTypography):MaterialTypography {
    fun TextStyle.metrics(size:Int,line:Int)=copy(fontSize=size.sp,lineHeight=line.sp)
    return theme.copy(
        // Material3 AlertDialog titles use headlineSmall rather than titleLarge.
        headlineSmall=theme.headlineSmall.metrics(22,28),
        titleLarge=theme.titleLarge.metrics(22,28),
        titleMedium=theme.titleMedium.metrics(16,24),
        titleSmall=theme.titleSmall.metrics(16,24),
        bodyLarge=theme.bodyLarge.metrics(16,24),
        bodyMedium=theme.bodyMedium.metrics(16,24),
        bodySmall=theme.bodySmall.metrics(12,16),
        labelLarge=theme.labelLarge.metrics(14,20),
        labelMedium=theme.labelMedium.metrics(12,16),
        labelSmall=theme.labelSmall.metrics(11,16)
    )
}

/** Apply only at native destination/dialog boundaries. Do not wrap NavHost,
 * HomeScreen or the privacy gate's accepted content. SP retains fontScale. */
@Composable
internal fun NativePageTypographyScope(content:@Composable ()->Unit){
    val inherited=MaterialTheme.typography
    val fixed=remember(inherited){nativePageTypography(inherited)}
    MaterialTheme(colorScheme=MaterialTheme.colorScheme,typography=fixed,
        shapes=MaterialTheme.shapes,content=content)
}
