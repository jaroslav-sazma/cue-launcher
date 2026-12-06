package app.cue.launcher.tv.continuewatching

import app.cue.launcher.tv.R
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

// The texts of the real strings.xml files, picked by the CLDR plural rule of each locale, so a test
// through them fails on a wrong quantity choice and on a wrong translation alike.
internal class XmlText(
    val locale: Locale,
    private val directory: String,
    val quantities: Set<String>,
    private val rule: (Int) -> String,
    private val fallback: XmlText? = null,
    omitted: Set<String> = emptySet(),
) : TextResources {
    private val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File(MODULE_ROOT, "src/main/res/$directory/strings.xml"))
    private val strings = document.elements("string").associate { it.getAttribute("name") to it.textContent } - omitted
    private val untranslatable = document.elements("string")
        .filter { it.getAttribute("translatable") == "false" }
        .mapTo(HashSet()) { it.getAttribute("name") }
    val plurals = document.elements("plurals").associate { plural ->
        plural.getAttribute("name") to
            plural.elements("item").associate { it.getAttribute("quantity") to it.textContent }
    }

    // Only a string the default marks translatable="false" may be missing here and come from there, as
    // on a device; any other missing key is a missing translation and fails.
    override fun string(id: Int, vararg args: Any): String {
        val name = nameOf(R.string::class.java, id)
        val text = strings[name]
            ?: return fallback?.takeIf { name in it.untranslatable }?.string(id, *args)
                ?: error("$name is missing from $directory/strings.xml")
        return text.unescaped().format(locale, *args)
    }

    override fun plural(id: Int, quantity: Int, vararg args: Any): String =
        plurals.getValue(nameOf(R.plurals::class.java, id)).getValue(rule(quantity)).unescaped().format(locale, *args)

    companion object {
        val MODULE_ROOT: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { if (File(it, "src/main/res").isDirectory && it.name == "tv") it else File(it, "tv") }
            .first { File(it, "src/main/res/values/strings.xml").isFile }

        val english =
            XmlText(Locale.ENGLISH, "values", setOf("one", "other"), rule = { if (it == 1) "one" else "other" })

        val czech = czechWithout()

        // CLDR for Czech: one = 1, few = 2–4, many = fractions only, other = the rest. omitted plays a
        // translation left out of values-cs.
        fun czechWithout(vararg omitted: String) = XmlText(
            Locale.forLanguageTag("cs"),
            "values-cs",
            setOf("one", "few", "many", "other"),
            rule = {
                when (it) {
                    1 -> "one"
                    in 2..4 -> "few"
                    else -> "other"
                }
            },
            fallback = english,
            omitted = omitted.toSet(),
        )

        private fun nameOf(type: Class<*>, id: Int): String = type.fields.first { it.getInt(null) == id }.name

        private fun String.unescaped(): String = replace("\\'", "'")

        private fun org.w3c.dom.Document.elements(tag: String): List<Element> = documentElement.elements(tag)

        private fun Element.elements(tag: String): List<Element> {
            val nodes = getElementsByTagName(tag)
            return (0 until nodes.length).map { nodes.item(it) as Element }
        }
    }
}
