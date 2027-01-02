package com.zhouyp.justdid.data.theme

import com.google.gson.*
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Reject duplicate members before constructing a JSON tree. No lenient Gson parsing. */
object StrictJson {
    const val MAX_BYTES = 256 * 1024
    fun decode(bytes: ByteArray): String {
        require(bytes.size <= MAX_BYTES) { "JSON 超限" }
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }
    fun parse(bytes: ByteArray): JsonElement = parse(decode(bytes))
    fun parse(text: String): JsonElement {
        require(text.toByteArray(StandardCharsets.UTF_8).size <= MAX_BYTES) { "JSON 超限" }
        JsonReader(StringReader(text)).use { r ->
            r.strictness = Strictness.STRICT
            var count = 0
            fun read(depth: Int): JsonElement {
                require(depth <= 64 && ++count <= 20000) { "JSON 嵌套或元素超限" }
                return when (r.peek()) {
                    JsonToken.BEGIN_OBJECT -> JsonObject().also { obj ->
                        r.beginObject()
                        while (r.hasNext()) {
                            val name = r.nextName()
                            require(!obj.has(name)) { "JSON 属性重复" }
                            obj.add(name, read(depth + 1))
                        }
                        r.endObject()
                    }
                    JsonToken.BEGIN_ARRAY -> JsonArray().also { arr ->
                        r.beginArray(); while (r.hasNext()) arr.add(read(depth + 1)); r.endArray()
                    }
                    JsonToken.STRING -> JsonPrimitive(r.nextString())
                    JsonToken.BOOLEAN -> JsonPrimitive(r.nextBoolean())
                    JsonToken.NULL -> { r.nextNull(); JsonNull.INSTANCE }
                    JsonToken.NUMBER -> {
                        val raw = r.nextString()
                        require(raw.length <= 64) { "数字超限" }
                        val number = BigDecimal(raw)
                        require(number.scale() in -1000..1000) { "数字范围超限" }
                        JsonPrimitive(number)
                    }
                    else -> error("非法 JSON")
                }
            }
            return read(0).also { require(r.peek() == JsonToken.END_DOCUMENT) { "JSON 包含额外内容" } }
        }
    }
}


/** One strictly parsed document. Never expose the retained mutable Gson tree.
 * Consumers may transform their own deep copy without affecting other
 * validators, appearances, rendering sessions or the snapshot's raw bytes. */
internal class ThemeJsonDocument private constructor(private val root: JsonElement) {
    fun copyRoot(): JsonElement = root.deepCopy()

    companion object {
        fun parse(raw: String): ThemeJsonDocument = ThemeJsonDocument(StrictJson.parse(raw))
    }
}

/** All payload documents owned by one exact snapshot. The manifest is verified
 * independently; this object contains no signature or authorization state. */
internal class ThemeParsedDocuments(
    val global: ThemeJsonDocument,
    val home: ThemeJsonDocument,
    val dayHeader: ThemeJsonDocument?,
    val entry: ThemeJsonDocument?
) {
    val parsedCount: Int get() = 2 + (if(dayHeader != null) 1 else 0) + (if(entry != null) 1 else 0)
}
