package com.zhouyp.justdid.ui.theme

import android.os.Build
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.view.WindowInsetsControllerCompat
import com.zhouyp.justdid.ui.home.HomeSlotVisual
import com.zhouyp.justdid.ui.home.HomeVisualStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Host-owned opaque strip colors; never a downloaded system UI command. */
internal data class BarEdge(val colors:List<Color>,val darkIcons:Boolean)
internal data class BarPalette(val top:BarEdge,val bottom:BarEdge)
internal class SystemBarChromeState {
    var palette by mutableStateOf<BarPalette?>(null)
}
internal val LocalSystemBarChrome=staticCompositionLocalOf<SystemBarChromeState?>{null}

private fun contrast(a:Color,b:Color):Float{
    val x=a.luminance();val y=b.luminance()
    return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)
}

/** Choose independent foregrounds using the weakest contrast across each edge.
 * Only extreme cross-luminance gradients receive a minimal opaque protection tint. */
internal fun protectedBarEdge(samples:List<Color>):BarEdge {
    require(samples.isNotEmpty())
    val darkMin=samples.minOf{contrast(it,Color.Black)}
    val lightMin=samples.minOf{contrast(it,Color.White)}
    val dark=darkMin>=lightMin
    val icon=if(dark)Color.Black else Color.White
    if(maxOf(darkMin,lightMin)>=4.5f)return BarEdge(samples,dark)
    val tint=if(dark)Color.White else Color.Black
    for(step in 1..20){
        val protected=samples.map{lerp(it,tint,step*.05f)}
        if(protected.minOf{contrast(it,icon)}>=4.5f)return BarEdge(protected,dark)
    }
    return BarEdge(listOf(tint),dark)
}
internal fun solidBarPalette(background:Color):BarPalette {
    val edge=protectedBarEdge(listOf(background))
    return BarPalette(edge,edge)
}

/** Match the visualFrame linear gradient's projection onto the adjacent edge.
 * Horizontal gradients are preserved exactly; angled gradients use the
 * slot's normal height approximation rather than a disconnected global fill. */
internal fun slotBarSamples(
    style:HomeSlotVisual,
    fallback:Color,
    widthDp:Float,
    slotHeightDp:Float,
    top:Boolean
):List<Color> {
    val stops=style.gradient.map{Color(it)}
    if(stops.size<2)return listOf(style.color("background",fallback))
    val angle=style.number("gradient_angle",90)*Math.PI/180.0
    val dx=cos(angle);val dy=sin(angle)
    val width=widthDp.coerceAtLeast(1f).toDouble()
    val height=slotHeightDp.coerceAtLeast(1f).toDouble()
    val span=(abs(dx)*width+abs(dy)*height).coerceAtLeast(1.0)
    // Equal samples preserve direction and intermediate stops across the inset.
    return (0..8).map{i->
        val x=width*(i/8.0-.5)
        val y=if(top)-height/2 else height/2
        val t=(.5+(dx*x+dy*y)/span).coerceIn(0.0,1.0)*(stops.size-1)
        val lower=floor(t).toInt().coerceIn(0,stops.lastIndex)
        lerp(stops[lower],stops[(lower+1).coerceAtMost(stops.lastIndex)],(t-lower).toFloat())
    }
}
internal fun resolveSystemBarPalette(
    visual:HomeVisualStyle?,
    background:Color,
    surface:Color,
    widthDp:Float
):BarPalette {
    if(visual==null)return solidBarPalette(background)
    val top=protectedBarEdge(slotBarSamples(visual.topbar,background,widthDp,56f,true))
    val bottom=protectedBarEdge(slotBarSamples(visual.composer,surface,widthDp,68f,false))
    return BarPalette(top,bottom)
}

/** Draw only actual status/navigation inset strips, after the page's background.
 * API 35 edge-to-edge stays enabled; content geometry and system controls are unchanged. */
@Composable
internal fun SystemBarBackdrop(
    window:Window?,
    background:Color,
    palette:BarPalette,
    content:@Composable ()->Unit
){
    val density=LocalDensity.current
    val direction=LocalLayoutDirection.current
    val status=WindowInsets.statusBars
    val navigation=WindowInsets.navigationBars
    val top=status.getTop(density).toFloat()
    val bottom=navigation.getBottom(density).toFloat()
    val left=navigation.getLeft(density,direction).toFloat()
    val right=navigation.getRight(density,direction).toFloat()
    SideEffect{
        window?.let{
            it.decorView.setBackgroundColor(background.toArgb())
            WindowInsetsControllerCompat(it,it.decorView).apply{
                isAppearanceLightStatusBars=palette.top.darkIcons
                isAppearanceLightNavigationBars=palette.bottom.darkIcons
            }
            // This host fully paints both opaque protection areas; the Android
            // default three-button contrast scrim is now redundant.
            if(Build.VERSION.SDK_INT>=29)it.isNavigationBarContrastEnforced=false
        }
    }
    Box(Modifier.fillMaxSize().background(background).drawWithContent{
        drawContent()
        fun paint(edge:BarEdge,origin:Offset,area:Size){
            if(area.width<=0f||area.height<=0f)return
            if(edge.colors.size==1)drawRect(edge.colors.first(),topLeft=origin,size=area)
            else drawRect(Brush.horizontalGradient(edge.colors,startX=origin.x,endX=origin.x+area.width),
                topLeft=origin,size=area)
        }
        val h=size.height;val w=size.width
        if(top>0f)paint(palette.top,Offset.Zero,Size(w,top.coerceAtMost(h)))
        if(bottom>0f)paint(palette.bottom,Offset(0f,(h-bottom).coerceAtLeast(0f)),Size(w,bottom.coerceAtMost(h)))
        // Landscape three-button navigation may instead occupy a side inset.
        if(left>0f)paint(palette.bottom,Offset.Zero,Size(left.coerceAtMost(w),h))
        if(right>0f)paint(palette.bottom,Offset((w-right).coerceAtLeast(0f),0f),Size(right.coerceAtMost(w),h))
    }){content()}
}