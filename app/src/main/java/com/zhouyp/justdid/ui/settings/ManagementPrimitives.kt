package com.zhouyp.justdid.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Fixed native management-page primitives. Only global theme tokens influence these views. */
@Composable
internal fun ManagementHeader(title:String,onBack:()->Unit,modifier:Modifier=Modifier) {
    val colors=MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().background(colors.background).heightIn(min=56.dp),
        verticalAlignment=Alignment.CenterVertically) {
        IconButton(onClick=onBack,modifier=Modifier.size(48.dp).semantics{contentDescription="返回"}) {
            ManagementIcon("back",colors.onBackground,23)
        }
        Text(title,Modifier.weight(1f).padding(end=16.dp),
            style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,color=colors.onBackground)
    }
}
@Composable
internal fun ManagementFrame(title:String,onBack:()->Unit,
                             content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .windowInsetsPadding(WindowInsets.safeDrawing).testTag("management-page-root")) {
        ManagementHeader(title,onBack,Modifier.padding(horizontal=6.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,bottom=16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}
@Composable
internal fun managementDividerColor():Color {
    val colors=MaterialTheme.colorScheme
    return lerp(colors.surface,colors.outlineVariant,.27f)
}
@Composable
internal fun ManagementCard(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    Surface(modifier.fillMaxWidth(),shape=MaterialTheme.shapes.medium,
        color=MaterialTheme.colorScheme.surface,
        border=BorderStroke(1.dp,managementDividerColor())) {
        BoxWithConstraints {
            val gutter=if(maxWidth<318.dp)11.dp else 14.dp
            Column(Modifier.fillMaxWidth().padding(horizontal=gutter,vertical=8.dp),
                verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
        }
    }
}
@Composable
internal fun ManagementLink(title:String,subtitle:String?,icon:String,onClick:()->Unit,modifier:Modifier=Modifier) {
    val colors=MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().heightIn(min=52.dp).clickable(role=Role.Button,onClick=onClick),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        ManagementIcon(icon,colors.primary,21)
        Column(Modifier.weight(1f)) {
            Text(title,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=colors.onSurface)
            if(subtitle!=null)Text(subtitle,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        }
        ManagementIcon("next",colors.onSurfaceVariant,17)
    }
}
/** Small fixed native line illustrations for real actions, not downloaded drawings. */
@Composable
internal fun ManagementIcon(kind:String,color:Color,side:Int=20) {
    Canvas(Modifier.size(side.dp)) {
        val u=size.width/24f
        val stroke=Stroke(width=1.8f*u,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun line(x1:Float,y1:Float,x2:Float,y2:Float)=drawLine(color,Offset(x1*u,y1*u),Offset(x2*u,y2*u),1.8f*u,cap=StrokeCap.Round)
        fun box(x:Float,y:Float,w:Float,h:Float)=drawRoundRect(color,Offset(x*u,y*u),Size(w*u,h*u),
            androidx.compose.ui.geometry.CornerRadius(1.6f*u),style=stroke)
        fun path(points:List<Pair<Float,Float>>,close:Boolean=false){
            val p=Path()
            points.forEachIndexed{i,(x,y)->if(i==0)p.moveTo(x*u,y*u)else p.lineTo(x*u,y*u)}
            if(close)p.close()
            drawPath(p,color,style=stroke)
        }
        when(kind){
            "back"->{line(19f,12f,5f,12f);line(5f,12f,12f,5f);line(5f,12f,12f,19f)}
            "desktop"->{box(3f,4f,18f,13f);line(12f,17f,12f,21f);line(8f,21f,16f,21f)}
            "scan"->{path(listOf(3f to 8f,3f to 4f,8f to 4f));path(listOf(16f to 4f,21f to 4f,21f to 8f))
                path(listOf(3f to 16f,3f to 20f,8f to 20f));path(listOf(16f to 20f,21f to 20f,21f to 16f));line(3f,12f,21f,12f)}
            "refresh"->{drawArc(color,40f,290f,false,Offset(4f*u,4f*u),Size(16f*u,16f*u),style=stroke)
                line(20f,4f,20f,10f);line(14f,10f,20f,10f)}
            "download"->{line(12f,3f,12f,15f);path(listOf(7f to 10f,12f to 15f,17f to 10f));path(listOf(4f to 15f,4f to 20f,20f to 20f,20f to 15f))}
            "trash"->{line(3f,6f,21f,6f);path(listOf(9f to 6f,9f to 3f,15f to 3f,15f to 6f));path(listOf(5f to 6f,6f to 21f,18f to 21f,19f to 6f));line(10f,10f,10f,17f);line(14f,10f,14f,17f)}
            "previous"->path(listOf(15f to 6f,9f to 12f,15f to 18f))
            "next"->path(listOf(9f to 6f,15f to 12f,9f to 18f))
            "down"->path(listOf(6f to 9f,12f to 15f,18f to 9f))
            "transfer"->{line(3f,7f,20f,7f);path(listOf(15f to 2f,20f to 7f,15f to 12f));line(21f,17f,4f,17f);path(listOf(9f to 12f,4f to 17f,9f to 22f))}
            "privacy"->{path(listOf(12f to 2f,4f to 5f,4f to 11f,6f to 17f,12f to 22f,18f to 17f,20f to 11f,20f to 5f),true);path(listOf(8f to 12f,11f to 15f,16f to 9f))}
            "theme"->{box(3f,3f,18f,18f);line(3f,9f,21f,9f);line(9f,9f,9f,21f)}
        }
    }
}
