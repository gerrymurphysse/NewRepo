package org.iphonerestore.restore

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Minimal Apple XML property list reader/writer.
 * dict -> Map<String, Any>, array -> List<Any>, integer -> Long, real -> Double,
 * true/false -> Boolean, data -> ByteArray, string/date -> String.
 */
object Plist {
    fun parse(xml: ByteArray): Any {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = false
        f.isValidating = false
        runCatching { f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        val doc = f.newDocumentBuilder().parse(ByteArrayInputStream(xml))
        val root = doc.documentElement
        val first = root.children().firstOrNull() ?: error("empty plist")
        return read(first)
    }

    private fun Element.children(): List<Element> {
        val out = ArrayList<Element>()
        val nl = childNodes
        for (i in 0 until nl.length) {
            val n = nl.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) out.add(n as Element)
        }
        return out
    }

    private fun read(e: Element): Any = when (e.tagName) {
        "dict" -> {
            val m = LinkedHashMap<String, Any>()
            val kids = e.children()
            var i = 0
            while (i + 1 < kids.size) {
                m[kids[i].textContent] = read(kids[i + 1])
                i += 2
            }
            m
        }
        "array" -> e.children().map { read(it) }
        "string", "date" -> e.textContent
        "integer" -> e.textContent.trim().let { t ->
            if (t.startsWith("-")) t.toLong() else t.toULong().toLong()
        }
        "real" -> e.textContent.trim().toDouble()
        "true" -> true
        "false" -> false
        "data" -> Base64.getMimeDecoder().decode(e.textContent.trim())
        else -> error("unsupported plist element <${e.tagName}>")
    }

    fun write(value: Any): ByteArray {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n")
        sb.append("<plist version=\"1.0\">\n")
        writeValue(sb, value, 0)
        sb.append("</plist>\n")
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun writeValue(sb: StringBuilder, v: Any, depth: Int) {
        val ind = "\t".repeat(depth)
        when (v) {
            is Map<*, *> -> {
                sb.append(ind).append("<dict>\n")
                for ((k, x) in v) {
                    sb.append(ind).append("\t<key>").append(esc(k.toString())).append("</key>\n")
                    writeValue(sb, x!!, depth + 1)
                }
                sb.append(ind).append("</dict>\n")
            }
            is List<*> -> {
                sb.append(ind).append("<array>\n")
                v.forEach { writeValue(sb, it!!, depth + 1) }
                sb.append(ind).append("</array>\n")
            }
            is String -> sb.append(ind).append("<string>").append(esc(v)).append("</string>\n")
            is Boolean -> sb.append(ind).append(if (v) "<true/>" else "<false/>").append('\n')
            is Long -> sb.append(ind).append("<integer>").append(v.toULong()).append("</integer>\n")
            is Int -> sb.append(ind).append("<integer>").append(v).append("</integer>\n")
            is Double -> sb.append(ind).append("<real>").append(v).append("</real>\n")
            is ByteArray -> sb.append(ind).append("<data>").append(Base64.getEncoder().encodeToString(v)).append("</data>\n")
            else -> error("can't write ${v::class}")
        }
    }
}

@Suppress("UNCHECKED_CAST")
internal fun Any?.asDict(): Map<String, Any> = this as? Map<String, Any> ?: emptyMap()

@Suppress("UNCHECKED_CAST")
internal fun Any?.asList(): List<Any> = this as? List<Any> ?: emptyList()

/** Manifest numbers are stored as strings like "0x0C". */
internal fun Any?.asHexOrLong(): Long? = when (this) {
    is Long -> this
    is String -> if (startsWith("0x") || startsWith("0X")) substring(2).toULong(16).toLong() else toLongOrNull()
    else -> null
}
