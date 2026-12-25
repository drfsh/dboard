package com.therafsh.dboard.translate

import com.therafsh.dboard.Lang
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The free MyMemory service (mymemory.translated.net): no key, but a limited number of characters a day for each address.
 * So the text goes piece by piece, and a piece already translated is not sent again. Everything that knows about the
 * service is in this file. [translate] blocks: not for the main thread, and only one thread at a time.
 */
internal class MyMemory {
    /** the free characters of today are used up */
    class Quota : Exception()
    class Failed(message: String) : Exception(message)

    /** in memory only */
    private val known = object : LinkedHashMap<Pair<String, Lang>, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Lang>, String>) = size > 200
    }

    /** line by line, so the line breaks stay. @throws IOException without a connection */
    fun translate(text: String, to: Lang): String =
        text.split('\n').joinToString("\n") { line ->
            pieces(line.trim()).joinToString(" ") { p -> known[p to to] ?: ask(p, to).also { known[p to to] = it } }
        }

    /** Ends of sentences, but not too short a piece; the pieces before the last stay the same while the text grows. */
    private fun pieces(line: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var space = -1
        for (i in line.indices) {
            if (line[i].isWhitespace()) {
                space = i
                if (i - start >= SHORTEST && line[i - 1] in ".!?؟…") { out += line.substring(start, i); start = i + 1 }
            }
            if (i - start >= LONGEST) {
                val end = if (space > start) space else if (line[i].isLowSurrogate()) i - 1 else i
                out += line.substring(start, end)
                start = end
            }
        }
        out += line.substring(start)
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun ask(piece: String, to: Lang): String {
        val from = if (to == Lang.FA) Lang.EN else Lang.FA
        // in the body, not in the address: addresses end up in logs
        val body = "q=" + URLEncoder.encode(piece + MARK, "UTF-8") + "&langpair=" + URLEncoder.encode("${from.code}|${to.code}", "UTF-8")
        val c = URL("https://api.mymemory.translated.net/get").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 6000
            c.readTimeout = 10000
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray()) }
            val http = c.responseCode
            if (http == 429) throw Quota()
            if (http != 200) throw Failed("HTTP $http")
            val answer = try {
                JSONObject(c.inputStream.use { it.readBytes().decodeToString() })
            } catch (e: org.json.JSONException) {
                throw Failed("not JSON")
            }
            val status = answer.optInt("responseStatus")   // a number or a string
            if (status == 429) throw Quota()
            if (status != 200) throw Failed("status $status ${answer.optString("responseDetails")}")
            val text = answer.optJSONObject("responseData")?.optString("translatedText").orEmpty()
            if (text.startsWith("MYMEMORY WARNING")) throw Quota()
            return text.replace(MARK_BACK, "").trim().ifEmpty { throw Failed("empty") }
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        /**
         * A last line that is taken off the answer again. Without it, short texts are answered from a public collection of
         * film subtitles, often with something unrelated; no subtitle has this line, so the machine translates.
         */
        const val MARK = "\n#1 #2 #3"
        val MARK_BACK = Regex("""\s*#[\s#\d\u200E\u200F۰-۹]*$""")
        const val SHORTEST = 60
        /** the service takes 500 characters, but cuts the answers of texts that long */
        const val LONGEST = 280
    }
}
