package app.cue.launcher.tv.apps

import androidx.compose.runtime.Immutable
import java.text.Collator
import java.util.Locale

// The package name is the app's stable key (01-UX-CHOVANI.md §12). updatedAt changes with every
// install of a new version, so artwork cached for an older one is never shown again.
@Immutable
data class TvApp(
    val packageName: String,
    val activityName: String,
    val label: String,
    val updatedAt: Long,
)

// By label in the device's language — Czech puts Č after C and Ch after H — then by package, so two
// apps sharing a label keep one order.
fun tvAppOrder(collator: Collator): Comparator<TvApp> = Comparator { first, second ->
    val byLabel = collator.compare(first.label, second.label)
    if (byLabel != 0) byLabel else first.packageName.compareTo(second.packageName)
}

fun sortedTvApps(apps: Collection<TvApp>, locale: Locale): List<TvApp> =
    apps.sortedWith(tvAppOrder(Collator.getInstance(locale)))
