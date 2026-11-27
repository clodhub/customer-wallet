// A small JSON reader for the shared fixtures, so the checks need no library: an object becomes a Map<String, Any?>
// in its order, an array a List<Any?>, a whole number a Long, any other number a Double.
object Json {
    fun parse(text: String): Any? {
        val reader = Reader(text)
        val value = reader.value()
        reader.space()
        require(reader.at == text.length) { "text after the JSON value at ${reader.at}" }
        return value
    }

    private class Reader(val text: String) {
        var at = 0

        fun space() {
            while (at < text.length && text[at] in " \t\r\n") at++
        }

        fun value(): Any? {
            space()
            require(at < text.length) { "JSON ends early" }
            return when (text[at]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        private fun word(word: String, value: Any?): Any? {
            require(text.startsWith(word, at)) { "unexpected text at $at" }
            at += word.length
            return value
        }

        private fun obj(): Map<String, Any?> {
            val result = LinkedHashMap<String, Any?>()
            at++
            space()
            if (text[at] == '}') { at++; return result }
            while (true) {
                space()
                val key = string()
                space()
                require(text[at] == ':') { "expected : at $at" }
                at++
                result[key] = value()
                space()
                when (text[at++]) {
                    ',' -> continue
                    '}' -> return result
                    else -> error("expected , or } at ${at - 1}")
                }
            }
        }

        private fun array(): List<Any?> {
            val result = mutableListOf<Any?>()
            at++
            space()
            if (text[at] == ']') { at++; return result }
            while (true) {
                result.add(value())
                space()
                when (text[at++]) {
                    ',' -> continue
                    ']' -> return result
                    else -> error("expected , or ] at ${at - 1}")
                }
            }
        }

        private fun string(): String {
            require(text[at] == '"') { "expected a string at $at" }
            at++
            val out = StringBuilder()
            while (true) {
                val c = text[at++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        val e = text[at++]
                        when (e) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> { out.append(text.substring(at, at + 4).toInt(16).toChar()); at += 4 }
                            else -> error("bad escape at ${at - 1}")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Any {
            val start = at
            while (at < text.length && text[at] in "+-0123456789.eE") at++
            val raw = text.substring(start, at)
            return raw.toLongOrNull() ?: raw.toDouble()
        }
    }
}
