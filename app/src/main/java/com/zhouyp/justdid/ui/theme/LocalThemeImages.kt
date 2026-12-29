package com.zhouyp.justdid.ui.theme

import android.net.Uri
import coil3.ComponentRegistry
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import com.yandex.div.compose.images.ImageLoaderConfiguration
import java.io.File

/** Reject every request except the private theme asset URI previously created by ThemeLayout. */
internal class LocalThemeImages(private val assetDir:File?):ImageLoaderConfiguration {
    override fun applyComponents(builder:ComponentRegistry.Builder){
        builder.add(object:Interceptor{
            override suspend fun intercept(chain:Interceptor.Chain):ImageResult{
                val root=assetDir?.canonicalFile?:error("主题无本地素材")
                val data=chain.request.data
                val file=if(data is File)data.canonicalFile else {
                    val uri=Uri.parse(data.toString())
                    require(uri.scheme=="file"&&uri.authority.isNullOrEmpty()){"主题网络或外部素材被拒绝"}
                    File(uri.path?:error("非法素材路径")).canonicalFile
                }
                require(file.parentFile==root&&file.isFile&&file.extension in setOf("png","webp")){"主题素材不在当前包内"}
                return chain.proceed()
            }
        })
    }
}
