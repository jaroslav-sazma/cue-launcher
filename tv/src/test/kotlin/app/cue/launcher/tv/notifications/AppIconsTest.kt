package app.cue.launcher.tv.notifications

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class AppIconsTest {

    @Test
    fun `an icon once loaded is not loaded again`() = runTest {
        val icons = AppIcons()
        val icon = bitmap()
        var loads = 0

        val first = icons.iconOf(APP, SIZE) { loads++; icon }
        val second = icons.iconOf(APP, SIZE) { loads++; bitmap() }

        assertSame(icon, first)
        assertSame(icon, second)
        assertSame(icon, icons.cached(APP, SIZE))
        assertEquals(1, loads)
    }

    @Test
    fun `a failed load is tried again`() = runTest {
        val icons = AppIcons()
        val icon = bitmap()

        assertNull(icons.iconOf(APP, SIZE) { null })
        assertNull(icons.cached(APP, SIZE))
        assertSame(icon, icons.iconOf(APP, SIZE) { icon })
    }

    @Test
    fun `another app or size has an icon of its own`() = runTest {
        val icons = AppIcons()
        icons.iconOf(APP, SIZE) { bitmap() }

        assertNull(icons.cached("org.example.other", SIZE))
        assertNull(icons.cached(APP, SIZE * 2))
    }

    private fun bitmap(): ImageBitmap = Proxy.newProxyInstance(
        ImageBitmap::class.java.classLoader,
        arrayOf(ImageBitmap::class.java),
    ) { proxy, method, args ->
        when (method.name) {
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "bitmap@" + System.identityHashCode(proxy)
            else -> error("Not drawn in a test")
        }
    } as ImageBitmap
}

private const val APP = "org.example.app"
private const val SIZE = 48
