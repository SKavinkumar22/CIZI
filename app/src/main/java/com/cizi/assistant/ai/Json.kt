package com.cizi.assistant.ai

/** Small dependency-free JSON reader/writer for text-only Gemini REST payloads. */
internal object Json {
    fun quote(value: String): String = buildString {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }

    fun parse(source: String): Any? = Parser(source).parse()

    private class Parser(private val source: String) {
        private var i = 0
        fun parse(): Any? {
            val result = value(); whitespace()
            require(i == source.length) { "Trailing JSON content" }
            return result
        }
        private fun value(): Any? {
            whitespace(); require(i < source.length) { "Missing JSON value" }
            return when (source[i]) {
                '{' -> obj(); '[' -> array(); '"' -> string()
                't' -> literal("true", true); 'f' -> literal("false", false); 'n' -> literal("null", null)
                '-', in '0'..'9' -> number(); else -> error("Invalid JSON value")
            }
        }
        private fun obj(): Map<String, Any?> {
            i++; val out = linkedMapOf<String, Any?>(); whitespace()
            if (take('}')) return out
            while (true) {
                whitespace(); require(i < source.length && source[i] == '"') { "Expected object key" }
                val key = string(); whitespace(); require(take(':')) { "Expected colon" }
                out[key] = value(); whitespace()
                if (take('}')) return out
                require(take(',')) { "Expected comma" }
            }
        }
        private fun array(): List<Any?> {
            i++; val out = mutableListOf<Any?>(); whitespace()
            if (take(']')) return out
            while (true) {
                out += value(); whitespace()
                if (take(']')) return out
                require(take(',')) { "Expected comma" }
            }
        }
        private fun string(): String {
            require(take('"'))
            return buildString {
                while (i < source.length) {
                    val ch = source[i++]
                    when (ch) {
                        '"' -> return@buildString
                        '\\' -> {
                            require(i < source.length) { "Invalid escape" }
                            when (val escaped = source[i++]) {
                                '"', '\\', '/' -> append(escaped)
                                'b' -> append('\b'); 'f' -> append('\u000C'); 'n' -> append('\n')
                                'r' -> append('\r'); 't' -> append('\t')
                                'u' -> {
                                    require(i + 4 <= source.length) { "Invalid unicode escape" }
                                    append(source.substring(i, i + 4).toInt(16).toChar()); i += 4
                                }
                                else -> error("Invalid escape")
                            }
                        }
                        else -> { require(ch.code >= 0x20) { "Control character" }; append(ch) }
                    }
                }
                error("Unterminated string")
            }
        }
        private fun number(): Number {
            val start = i
            if (source[i] == '-') i++
            while (i < source.length && source[i].isDigit()) i++
            if (i < source.length && source[i] == '.') { i++; while (i < source.length && source[i].isDigit()) i++ }
            if (i < source.length && source[i] in "eE") {
                i++; if (i < source.length && source[i] in "+-") i++
                while (i < source.length && source[i].isDigit()) i++
            }
            return source.substring(start, i).toDouble()
        }
        private fun <T> literal(token: String, result: T): T {
            require(source.startsWith(token, i)) { "Invalid literal" }; i += token.length; return result
        }
        private fun whitespace() { while (i < source.length && source[i].isWhitespace()) i++ }
        private fun take(ch: Char): Boolean = if (i < source.length && source[i] == ch) { i++; true } else false
    }
}
