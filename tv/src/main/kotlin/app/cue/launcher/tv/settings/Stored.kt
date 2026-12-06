package app.cue.launcher.tv.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// A stored setting before and after the store has been read. A default standing in for the unread
// value would be drawn for a frame and then replaced, which is the cold start's wrong-accent flash.
sealed interface Stored<out T> {
    data object Unread : Stored<Nothing>

    data class Read<out T>(val value: T) : Stored<T>
}

fun <T> Flow<T>.stored(): Flow<Stored<T>> = map { Stored.Read(it) }
