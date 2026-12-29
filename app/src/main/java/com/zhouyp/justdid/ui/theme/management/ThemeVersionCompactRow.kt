package com.zhouyp.justdid.ui.theme.management

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.zhouyp.justdid.domain.theme.ThemeVerification
import androidx.compose.ui.unit.dp
import com.zhouyp.justdid.ui.settings.managementDividerColor

/** A compact native installed-version row; only presentation depends on global theme roles. */
@Composable
internal fun ThemeVersionCompactRow(
    name: String,
    detail: String,
    active: Boolean,
    allow: Boolean,
    onChoose: () -> Unit,
    onRemove: (() -> Unit)?,
    pending: Boolean = false,
    verification: ThemeVerification? = null
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("theme-version-row"),
        shape = MaterialTheme.shapes.medium,
        color = colors.surface,
        border = BorderStroke(1.dp, managementDividerColor())
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
            val stacked = LocalDensity.current.fontScale > 1.3f || maxWidth < 224.dp
            val labels: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, color = colors.onSurface,
                        modifier = Modifier.testTag("theme-version-name"))
                    // Keep a compact two-line row where space permits; wrap at large text.
                    val label=verificationLabel(verification)
                    val labelColor=verificationColor(verification)
                    Text(buildAnnotatedString {
                        append(detail)
                        if(label!=null){
                            append(" · ")
                            withStyle(SpanStyle(color=labelColor)){append(label)}
                        }
                    }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        modifier = Modifier.testTag("theme-version-detail"))
                }
            }
            val apply: @Composable (Modifier) -> Unit = { modifier ->
                if (active) {
                    // State, not an available action or another confirmation button.
                    Text(if(pending)"待首页确认" else "正在使用", modifier = modifier.heightIn(min = 48.dp)
                        .padding(vertical = 12.dp).testTag(if(pending)"theme-version-pending" else "theme-version-current"),
                        color = colors.primary, style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold)
                } else {
                    ThemeCompactAction("应用",onChoose,modifier.testTag("theme-version-apply"),
                        enabled=allow,kind=ThemeActionKind.OUTLINED,visualTag="theme-version-apply-visual")
                }
            }
            val remove: @Composable (Modifier) -> Unit = { modifier ->
                onRemove?.let { callback ->
                    ThemeCompactAction("卸载",callback,modifier.testTag("theme-version-remove"),
                        kind=ThemeActionKind.DANGER,visualTag="theme-version-remove-visual")
                }
            }
            if (stacked) {
                // Keep the user font scale, wrapping long names/diagnostics naturally.
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    labels(Modifier.fillMaxWidth())
                    apply(Modifier.fillMaxWidth())
                    if (onRemove != null) remove(Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    labels(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        apply(Modifier)
                        remove(Modifier)
                    }
                }
            }
        }
    }
}