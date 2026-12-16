package app.cue.launcher.tv.apps

// Another app's label is loaded from its resources, slow enough to matter on every start of the home
// screen. A label is kept while its key, which carries the app's last update, and the locales stay
// the same; each read keeps only the labels it used, so removed or updated apps leave nothing behind.
internal class AppLabels<K : Any> {

    private var locales: Any? = null
    private var labels: Map<K, String> = emptyMap()

    @Synchronized
    fun <R> read(locales: Any, block: (labelOf: (K, () -> String) -> String) -> R): R {
        val known = if (locales == this.locales) labels else emptyMap()
        val used = HashMap<K, String>()
        val result = block { key, load -> used.getOrPut(key) { known[key] ?: load() } }
        this.locales = locales
        labels = used
        return result
    }
}
