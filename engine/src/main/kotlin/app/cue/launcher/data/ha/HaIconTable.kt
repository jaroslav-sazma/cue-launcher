package app.cue.launcher.data.ha

import kotlinx.serialization.Serializable

@Serializable
data class HaIconAttributes(val deviceClass: String? = null, val icon: String? = null)

@Serializable
data class HaIconSet(val default: String? = null, val states: Map<String, String> = emptyMap())

// asked are the domains the table was read for, a domain Home Assistant has no icons for included:
// asking again for it would bring nothing new until the next version.
@Serializable
data class HaIconTable(
    val instance: String,
    val version: String,
    val domains: Map<String, Map<String, HaIconSet>> = emptyMap(),
    val asked: Set<String> = emptySet(),
) {

    fun covers(needed: Set<String>): Boolean = asked.containsAll(needed)

    // A table read before the handshake carried a version, or from an instance that sends none, is
    // never outdated by one.
    fun isOutdated(announced: String?): Boolean =
        announced != null && version.isNotEmpty() && announced != version

    fun with(read: HaIconTable): HaIconTable =
        if (read.instance != instance || read.version != version) {
            read
        } else {
            copy(domains = domains + read.domains, asked = asked + read.asked)
        }
}

// Home Assistant's own order: an icon set on the entity, then the one its domain gives the device
// class — or the domain's plain set when the class has none — for the state, else that set's
// default. The rest only catches a name the bundled font does not know yet.
fun haStateGlyphs(
    table: HaIconTable?,
    entity: String,
    state: String?,
    attributes: HaIconAttributes?,
): List<String> {
    val sets = table?.domains?.get(entity.substringBefore('.')).orEmpty()
    val plain = sets[PLAIN_SET]
    val chosen = attributes?.deviceClass?.let(sets::get) ?: plain
    return listOfNotNull(
        attributes?.icon,
        state?.let { chosen?.states?.get(it) },
        chosen?.default,
        state?.let { plain?.states?.get(it) },
        plain?.default,
    ).distinct()
}

// Every state the sets haStateGlyphs picks from name a glyph of their own for.
fun haIconStates(table: HaIconTable, entity: String, attributes: HaIconAttributes?): Set<String> {
    val sets = table.domains[entity.substringBefore('.')].orEmpty()
    val plain = sets[PLAIN_SET]
    val chosen = attributes?.deviceClass?.let(sets::get) ?: plain
    return chosen?.states?.keys.orEmpty() + plain?.states?.keys.orEmpty()
}

private const val PLAIN_SET = "_"
