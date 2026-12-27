package pw.digga.relevance.data


// Descriptions are kept as HTML. On the phone they are written with a few signs instead: **bold**, *italic*, - list.

private fun String.escaped() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private val ENTITY = Regex("&(#x?[0-9a-fA-F]+|\\w+);")
fun unescape(s: String): String = ENTITY.replace(s) { m ->
    when (val e = m.groupValues[1]) {
        "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
        else -> (if (e.startsWith("#x")) e.drop(2).toIntOrNull(16) else if (e.startsWith("#")) e.drop(1).toIntOrNull() else null)
            ?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: m.value
    }
}

/** The text of a description with the signs instead of tags. Tags without a sign are left out. */
fun toMarkup(html: String): String {
    val out = StringBuilder()
    val links = ArrayDeque<String>()
    val lists = ArrayDeque<Int>() // -1 without numbers, otherwise the last number
    var at = 0
    var quote = false
    fun line(n: Int) { while (out.isNotEmpty() && out.last() == ' ') out.setLength(out.length - 1); if (out.isNotEmpty()) { val have = out.takeLastWhile { it == '\n' }.length; repeat(n - have) { out.append('\n') } } }
    for (m in Regex("<(/?)(\\w+)([^>]*)>").findAll(html)) {
        fun text(s: String) { val t = unescape(s.replace(Regex("\\s+"), " ")); out.append(if (out.isEmpty() || out.last() == '\n') t.trimStart() else t) }
        text(html.substring(at, m.range.first))
        at = m.range.last + 1
        val end = m.groupValues[1] == "/"
        when (m.groupValues[2].lowercase()) {
            "b", "strong" -> out.append("**")
            "i", "em" -> out.append("*")
            "s", "strike", "del" -> out.append("~~")
            "code" -> out.append("`")
            "br" -> out.append('\n').also { if (quote) out.append("> ") }
            "p", "div" -> if (!quote && lists.isEmpty()) line(2)
            "h1", "h2", "h3", "h4" -> { line(2); if (!end) out.append("### ") }
            "blockquote" -> { line(2); quote = !end; if (!end) out.append("> ") }
            "ul" -> if (end) { lists.removeLastOrNull(); line(2) } else { line(if (lists.isEmpty()) 2 else 1); lists += -1 }
            "ol" -> if (end) { lists.removeLastOrNull(); line(2) } else { line(if (lists.isEmpty()) 2 else 1); lists += 0 }
            "li" -> if (!end) {
                line(1)
                val n = lists.removeLastOrNull() ?: -1
                lists += if (n < 0) n else n + 1
                out.append(if (n < 0) "- " else "${n + 1}. ")
            }
            "a" -> if (!end) {
                links += Regex("href\\s*=\\s*[\"']([^\"']*)").find(m.groupValues[3])?.groupValues?.get(1).orEmpty()
                if (links.last().isNotEmpty()) out.append('[')
            } else links.removeLastOrNull()?.takeIf { it.isNotEmpty() }?.let { out.append("](").append(unescape(it)).append(')') }
        }
    }
    out.append(unescape(html.substring(at).replace(Regex("\\s+"), " ")))
    return out.toString().trim()
}

private fun inline(s: String): String {
    // code and addresses first, so that signs in them stay as they are
    val kept = mutableListOf<String>()
    fun keep(x: String) = "\u0001${kept.size}\u0002".also { kept += x }
    var t = s.escaped()
    t = Regex("`([^`]+)`").replace(t) { keep("<code>${it.groupValues[1]}</code>") }
    t = Regex("\\[([^\\]]+)]\\((https?://[^\\s)]+)\\)").replace(t) { keep("<a href=\"${it.groupValues[2]}\">") + it.groupValues[1] + "</a>" }
    t = Regex("\\*\\*(.+?)\\*\\*").replace(t, "<b>$1</b>")
    t = Regex("(?<![\\w*])\\*(?=\\S)([^*]+?)(?<=\\S)\\*(?![\\w*])").replace(t, "<i>$1</i>")
    t = Regex("~~(.+?)~~").replace(t, "<s>$1</s>")
    return Regex("\u0001(\\d+)\u0002").replace(t) { kept[it.groupValues[1].toInt()] }
}

fun toHtml(markup: String): String {
    val out = StringBuilder()
    for (block in markup.trim().split(Regex("\n[ \t]*\n+"))) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var i = 0
        fun take(p: Regex): List<String> { val from = i; while (i < lines.size && p.containsMatchIn(lines[i])) i++; return lines.subList(from, i).map { inline(it.replace(p, "")) } }
        while (i < lines.size) {
            val l = lines[i]
            when {
                l.startsWith("### ") -> { out.append("<h3>").append(inline(l.drop(4))).append("</h3>"); i++ }
                BULLET.containsMatchIn(l) -> out.append(take(BULLET).joinToString("", "<ul>", "</ul>") { "<li>$it</li>" })
                NUMBER.containsMatchIn(l) -> out.append(take(NUMBER).joinToString("", "<ol>", "</ol>") { "<li>$it</li>" })
                QUOTE.containsMatchIn(l) -> out.append(take(QUOTE).joinToString("<br>", "<blockquote>", "</blockquote>"))
                else -> {
                    val from = i++
                    while (i < lines.size && !lines[i].startsWith("### ") && listOf(BULLET, NUMBER, QUOTE).none { it.containsMatchIn(lines[i]) }) i++
                    out.append(lines.subList(from, i).joinToString("<br>", "<p>", "</p>") { inline(it) })
                }
            }
        }
    }
    return out.toString()
}
private val BULLET = Regex("^[-•] ")
private val NUMBER = Regex("^\\d+\\. ")
private val QUOTE = Regex("^> ?")
