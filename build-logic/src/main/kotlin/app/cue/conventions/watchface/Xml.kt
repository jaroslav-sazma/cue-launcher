package app.cue.conventions.watchface

// One element per line without indentation: the face's trees nest deep enough that indenting them
// took a third of the file.
class Xml {
    private val out = StringBuilder()

    fun element(name: String, vararg attributes: Pair<String, Any?>, body: (Xml.() -> Unit)? = null) {
        open(name, attributes)
        if (body == null) {
            out.append("/>\n")
            return
        }
        out.append(">\n")
        body()
        out.append("</").append(name).append(">\n")
    }

    fun textElement(name: String, text: String, vararg attributes: Pair<String, Any?>) {
        open(name, attributes)
        out.append('>').append(text).append("</").append(name).append(">\n")
    }

    fun cdataElement(name: String, text: String, vararg attributes: Pair<String, Any?>) =
        textElement(name, "<![CDATA[$text]]>", *attributes)

    fun template(format: String, vararg parameters: String) {
        out.append("<Template>").append(escape(format))
        parameters.forEach { out.append("<Parameter expression=\"").append(escape(it)).append("\"/>") }
        out.append("</Template>\n")
    }

    override fun toString() = out.toString()

    private fun open(name: String, attributes: Array<out Pair<String, Any?>>) {
        out.append('<').append(name)
        attributes.forEach { (key, value) ->
            if (value != null) out.append(' ').append(key).append("=\"").append(escape(value.toString())).append('"')
        }
    }

    private fun escape(value: String) = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
