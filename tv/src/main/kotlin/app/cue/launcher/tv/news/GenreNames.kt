package app.cue.launcher.tv.news

import android.content.res.Resources
import androidx.annotation.StringRes
import app.cue.launcher.tv.R

// The API names genres in its own languages, Czech not among them, but its genre ids are stable
// (docs.movieofthenight.com, Genres): the launcher names the ones it knows itself, in both locales,
// and keeps the API's name for one added later.
@Suppress("CyclomaticComplexMethod")
@StringRes
fun genreNameRes(id: String): Int? = when (id) {
    "action" -> R.string.tv_genre_action
    "adventure" -> R.string.tv_genre_adventure
    "animation" -> R.string.tv_genre_animation
    "biography" -> R.string.tv_genre_biography
    "comedy" -> R.string.tv_genre_comedy
    "crime" -> R.string.tv_genre_crime
    "documentary" -> R.string.tv_genre_documentary
    "drama" -> R.string.tv_genre_drama
    "family" -> R.string.tv_genre_family
    "fantasy" -> R.string.tv_genre_fantasy
    "history" -> R.string.tv_genre_history
    "horror" -> R.string.tv_genre_horror
    "music" -> R.string.tv_genre_music
    "mystery" -> R.string.tv_genre_mystery
    "news" -> R.string.tv_genre_news
    "reality" -> R.string.tv_genre_reality
    "romance" -> R.string.tv_genre_romance
    "scifi" -> R.string.tv_genre_scifi
    "sport" -> R.string.tv_genre_sport
    "talk" -> R.string.tv_genre_talk
    "thriller" -> R.string.tv_genre_thriller
    "war" -> R.string.tv_genre_war
    "western" -> R.string.tv_genre_western
    else -> null
}

// The genres genreNameRes names, in its order; what a phone offers as a default genre.
val knownGenreIds = listOf(
    "action", "adventure", "animation", "biography", "comedy", "crime", "documentary", "drama", "family",
    "fantasy", "history", "horror", "music", "mystery", "news", "reality", "romance", "scifi", "sport",
    "talk", "thriller", "war", "western",
)

// The names newsItemsOf gives the genres: each genre is named once per read, not once per title that
// carries it. One read at a time; the cache is not shared between threads.
fun genreNamer(resources: Resources): (NewsGenre) -> String {
    val names = HashMap<String, String>()
    return { genre -> names.getOrPut(genre.id) { genreNameRes(genre.id)?.let(resources::getString) ?: genre.name } }
}
