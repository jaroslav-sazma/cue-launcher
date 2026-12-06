package app.cue.launcher.tv.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Locale

class TvAppOrderTest {

    @Test
    fun `Czech puts the hooked and accented letters where the alphabet has them`() {
        val labels = listOf(
            "Zoo", "Čtečka", "Hra", "Chytrá TV", "Cinema", "Dráček", "Ábeceda", "Apple TV", "Řeč", "Rádio",
        )

        assertEquals(
            listOf(
                "Ábeceda", "Apple TV", "Cinema", "Čtečka", "Dráček", "Hra", "Chytrá TV", "Rádio", "Řeč", "Zoo",
            ),
            sortedLabels(labels, czech),
        )
    }

    @Test
    fun `an English device sorts the same labels its own way`() {
        val labels = listOf("Zoo", "Čtečka", "Hra", "Chytrá TV", "Cinema")

        assertEquals(listOf("Chytrá TV", "Cinema", "Čtečka", "Hra", "Zoo"), sortedLabels(labels, Locale.ENGLISH))
    }

    @Test
    fun `case does not split the alphabet`() {
        assertEquals(listOf("apple", "Banana", "cherry"), sortedLabels(listOf("cherry", "Banana", "apple"), czech))
    }

    @Test
    fun `two apps sharing a label keep one order, by package`() {
        val apps = listOf(app("org.b.tv", "Player"), app("com.a.tv", "Player"))

        assertEquals(listOf("com.a.tv", "org.b.tv"), sortedTvApps(apps, czech).map { it.packageName })
    }

    private fun sortedLabels(labels: List<String>, locale: Locale): List<String> =
        sortedTvApps(labels.mapIndexed { index, label -> app("app.n$index", label) }, locale).map { it.label }

    private fun app(packageName: String, label: String) = TvApp(packageName, "$packageName.Main", label, 0L)

    private val czech = Locale.forLanguageTag("cs")
}
