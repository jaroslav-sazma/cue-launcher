package app.cue.launcher.tv.continuewatching

// A refresh never moves focus (01-UX-CHOVANI.md §12, 03-IMPLEMENTACE.md §7): the key stays where it
// is, wherever its index went, and only a key that vanished hands over to whatever now stands at its
// old index, clamped to the row. A row that had no key yet, or is now empty, gets its first key or
// none.
internal fun keptKey(oldKeys: List<String>, newKeys: List<String>, key: String?): String? = when {
    newKeys.isEmpty() -> null
    key == null -> newKeys.first()
    key in newKeys -> key
    else -> newKeys[oldKeys.indexOf(key).coerceIn(0, newKeys.lastIndex)]
}
