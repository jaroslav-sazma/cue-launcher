package app.cue.launcher.tv.news

// A Streaming Availability service and the TV apps that play it (03-IMPLEMENTACE.md §3.3). Several
// packages may stand for one service; the first one installed is the one OK opens. Packages marked
// unverified are the Android TV builds as their stores list them and still need `pm list packages`
// on the TCL (04-OVERENI-A-AKCEPTACE.md §1, item 10).
data class NewsService(val id: String, val packages: List<String>, val verifiedOnTv: Boolean)

val newsServices: List<NewsService> = listOf(
    NewsService("netflix", listOf("com.netflix.ninja"), verifiedOnTv = true),
    NewsService("skyshowtime", listOf("com.skyshowtime.skyshowtime.google"), verifiedOnTv = true),
    NewsService("disney", listOf("com.disney.disneyplus"), verifiedOnTv = true),
    NewsService("hbo", listOf("com.wbd.stream", "com.hbo.hbonow"), verifiedOnTv = false),
    NewsService("prime", listOf("com.amazon.amazonvideo.livingroom"), verifiedOnTv = true),
    NewsService("apple", listOf("com.apple.atve.androidtv.appletv"), verifiedOnTv = false),
)

// The services this profile can play, each with the package that plays it.
fun installedServices(installed: Set<String>, services: List<NewsService> = newsServices): Map<String, String> =
    services.mapNotNull { service -> service.packages.firstOrNull(installed::contains)?.let { service.id to it } }
        .toMap()

// What a request asks for: only what a subscription includes. A plain service id would also list
// every title that became available to rent or buy, which on Apple TV and Prime is most of them.
fun catalogOf(serviceId: String): String = "$serviceId.$SUBSCRIPTION"

// The TV's language where the API speaks it, English otherwise; Czech is not among its languages
// (docs.movieofthenight.com, Localization), so a Czech TV gets English titles and overviews, and the
// genre names come from the launcher's own strings.
fun apiLanguageOf(language: String): String = language.takeIf { it in API_LANGUAGES } ?: ENGLISH

private const val SUBSCRIPTION = "subscription"
private const val ENGLISH = "en"
private val API_LANGUAGES = setOf(ENGLISH, "es", "fr", "tr", "de")
