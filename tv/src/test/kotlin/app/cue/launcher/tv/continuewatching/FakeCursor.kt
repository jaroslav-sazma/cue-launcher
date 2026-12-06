package app.cue.launcher.tv.continuewatching

import android.database.Cursor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

// android.jar's classes are stubs on the JVM, but Cursor is an interface, so a proxy can stand in for
// the provider's cursor: it answers only what readWatchNextRows asks and fails on anything else.
internal fun fakeCursor(columns: List<String>, rows: List<List<Any?>>): Cursor {
    var position = -1
    fun value(args: Array<out Any?>): Any? = rows[position][args[0] as Int]
    val answers: Map<String, (Array<out Any?>) -> Any?> = mapOf(
        "getColumnIndex" to { args -> columns.indexOf(args[0] as String) },
        "getCount" to { _ -> rows.size },
        "moveToNext" to { _ -> ++position < rows.size },
        "isNull" to { args -> value(args) == null },
        "getString" to { args -> value(args)?.toString() },
        "getLong" to { args -> (value(args) as Number).toLong() },
        "getInt" to { args -> (value(args) as Number).toInt() },
        "close" to { _ -> null },
    )
    val handler = InvocationHandler { proxy, method, args ->
        when (method.name) {
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.get(0)
            "toString" -> "FakeCursor$columns"
            else -> {
                val answer = answers[method.name] ?: throw UnsupportedOperationException(method.name)
                answer(args.orEmpty())
            }
        }
    }
    return Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java), handler) as Cursor
}

internal fun watchNextCursor(
    vararg rows: Map<String, Any?>,
    columns: List<String> = WatchNextColumns.PROJECTION.toList(),
): Cursor = fakeCursor(columns, rows.map { row -> columns.map { row[it] } })
