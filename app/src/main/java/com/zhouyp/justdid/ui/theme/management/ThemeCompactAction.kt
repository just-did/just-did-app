package com.zhouyp.justdid.ui.theme.management

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal enum class ThemeActionKind { PRIMARY, OUTLINED, TEXT, DANGER, CHOICE }

/** Separate the visible button from its measured, non-overlapping 48dp hit box.
 * In large-font mode the visible content grows naturally instead of clipping. */
@Composable
internal fun ThemeCompactAction(
    label:String,
    onClick:()->Unit,
    modifier:Modifier=Modifier,
    enabled:Boolean=true,
    kind:ThemeActionKind=ThemeActionKind.TEXT,
    isSelected:Boolean?=null,
    visualTag:String?=null
){
    val colors=MaterialTheme.colorScheme
    val shape=MaterialTheme.shapes.small
    val selectedChoice=kind==ThemeActionKind.CHOICE&&isSelected==true
    val fill=when {
        !enabled -> Color.Transparent
        kind==ThemeActionKind.PRIMARY || selectedChoice -> colors.primaryContainer
        else -> Color.Transparent
    }
    val foreground=when {
        !enabled -> colors.onSurfaceVariant.copy(alpha=.65f)
        kind==ThemeActionKind.PRIMARY || selectedChoice -> colors.onPrimaryContainer
        kind==ThemeActionKind.DANGER -> colors.error
        kind==ThemeActionKind.CHOICE -> colors.onSurfaceVariant
        else -> colors.primary
    }
    val border=if(enabled&&kind==ThemeActionKind.OUTLINED)colors.primary.copy(alpha=.75f) else Color.Transparent
    Box(modifier.sizeIn(minWidth=48.dp,minHeight=48.dp)
        .clip(shape)
        .then(if(isSelected!=null)Modifier.semantics{selected=isSelected}else Modifier)
        .clickable(enabled=enabled,role=if(isSelected!=null)Role.Tab else Role.Button,onClick=onClick),
        contentAlignment=Alignment.Center){
        Box(Modifier
            .then(if(visualTag!=null)Modifier.testTag(visualTag)else Modifier)
            .heightIn(min=34.dp)
            .background(fill,shape)
            .then(if(border!=Color.Transparent)Modifier.border(1.dp,border,shape)else Modifier)
            .padding(horizontal=if(kind==ThemeActionKind.PRIMARY)14.dp else 9.dp,vertical=5.dp),
            contentAlignment=Alignment.Center){
            Text(label,color=foreground,style=MaterialTheme.typography.labelLarge,
                fontWeight=if(kind==ThemeActionKind.PRIMARY||selectedChoice)FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}