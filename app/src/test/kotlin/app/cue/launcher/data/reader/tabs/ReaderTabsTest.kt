package app.cue.launcher.data.reader.tabs

import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.db.JdbcTransactions
import app.cue.launcher.data.reader.db.ReaderSql
import app.cue.launcher.data.reader.db.ReaderSqlite
import app.cue.launcher.data.reader.db.ReaderTabDao
import app.cue.launcher.data.reader.db.TabEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The website tabs' order, moves, cap and own names, on reader.db's own statements.
class ReaderTabsTest {

    private val db = ReaderSqlite()

    private val tabs = ReaderTabs(JdbcTabDao(db), JdbcTransactions(db))

    @AfterEach
    fun close() = db.close()

    @Test
    fun `a tab is added at the end, by the address rule, once`() = runBlocking {
        val first = tabs.add("www.example.cz") as TabAdd.Added
        val second = tabs.add("http://news.example.net") as TabAdd.Added
        assertEquals(TabAdd.Known(first.id), tabs.add("https://www.example.cz/"))
        assertEquals(listOf("https://www.example.cz/", "https://news.example.net/"), tabs.all().map { it.url })
        assertEquals(listOf(first.id, second.id), tabs.all().map { it.id })
    }

    @Test
    fun `an address the rule refuses is no tab`() = runBlocking {
        assertEquals(TabAdd.Invalid(ReaderAddressProblem.SCHEME), tabs.add("ftp://example.org"))
        assertEquals(TabAdd.Invalid(ReaderAddressProblem.CREDENTIALS), tabs.add("https://a:b@example.org/"))
        assertEquals(TabAdd.Invalid(ReaderAddressProblem.EMPTY), tabs.add("  "))
        assertTrue(tabs.all().isEmpty())
    }

    @Test
    fun `the reader holds at most fifty tabs`() = runBlocking {
        repeat(TabRules.MAX_TABS) { assertTrue(tabs.add("https://site$it.example/") is TabAdd.Added) }
        assertEquals(TabAdd.Full, tabs.add("https://one-more.example/"))
        assertEquals(TabAdd.Known(1), tabs.add("https://site0.example/"))
        assertEquals(TabRules.MAX_TABS, tabs.all().size)
    }

    @Test
    fun `a tab moves by one place and never before Articles or past the end`() = runBlocking {
        val (a, b, c) = listOf("a", "b", "c").map { (tabs.add("https://$it.example/") as TabAdd.Added).id }
        assertTrue(tabs.move(c, TabMove.LEFT))
        assertEquals(listOf(a, c, b), tabs.all().map { it.id })
        assertTrue(tabs.move(a, TabMove.RIGHT))
        assertEquals(listOf(c, a, b), tabs.all().map { it.id })
        assertFalse(tabs.move(c, TabMove.LEFT))
        assertFalse(tabs.move(b, TabMove.RIGHT))
        assertEquals(listOf(c, a, b), tabs.all().map { it.id })
        assertEquals(listOf(0, 1, 2), tabs.all().map { it.position })
    }

    @Test
    fun `a tab added after a move goes to the end`() = runBlocking {
        val (a, b) = listOf("a", "b").map { (tabs.add("https://$it.example/") as TabAdd.Added).id }
        tabs.move(b, TabMove.LEFT)
        val c = (tabs.add("https://c.example/") as TabAdd.Added).id
        assertEquals(listOf(b, a, c), tabs.all().map { it.id })
    }

    @Test
    fun `the move rule alone`() {
        val order = listOf(1L, 2L, 3L)
        assertEquals(listOf(2L, 1L, 3L), TabRules.moved(order, 2, TabMove.LEFT))
        assertEquals(listOf(1L, 3L, 2L), TabRules.moved(order, 2, TabMove.RIGHT))
        assertNull(TabRules.moved(order, 1, TabMove.LEFT))
        assertNull(TabRules.moved(order, 3, TabMove.RIGHT))
        assertNull(TabRules.moved(order, 9, TabMove.RIGHT))
        assertTrue(TabRules.canAdd(TabRules.MAX_TABS - 1))
        assertFalse(TabRules.canAdd(TabRules.MAX_TABS))
    }

    @Test
    fun `editing the address forgets the old name and icon, keeps the place`() = runBlocking {
        val a = (tabs.add("https://a.example/") as TabAdd.Added).id
        val b = (tabs.add("https://b.example/") as TabAdd.Added).id
        db.execute(ReaderSql.RETITLE_TAB, mapOf("id" to a, "url" to "https://a.example/", "title" to "A"))
        db.insert("INSERT INTO icon (tabId, png, fetchedAt) VALUES (?,?,?)", listOf(a, byteArrayOf(1), 5L))
        val edit = tabs.edit(a, null, "c.example") as TabEdit.Edited
        assertEquals("https://a.example/", edit.before.url)
        assertEquals("https://c.example/", edit.after.url)
        assertEquals(listOf(a, b), edit.tabs.map { it.id })
        assertNull(tabs.all().first().title)
        assertEquals(0, db.query("SELECT COUNT(*) FROM icon WHERE tabId = $a") { it.getInt(1) }.single())
    }

    @Test
    fun `an edit to the same address, another tab's address or a refused one changes nothing`() = runBlocking {
        val a = (tabs.add("https://a.example/") as TabAdd.Added).id
        tabs.add("https://b.example/")
        assertEquals(TabEdit.Unchanged, tabs.edit(a, " ", "http://a.example"))
        assertEquals(TabEdit.Known, tabs.edit(a, "B", "b.example"))
        assertEquals(TabEdit.Invalid(ReaderAddressProblem.SCHEME), tabs.edit(a, "A", "ftp://a.example"))
        assertEquals(TabEdit.Missing, tabs.edit(99, null, "https://z.example/"))
        assertEquals(listOf("https://a.example/", "https://b.example/"), tabs.all().map { it.url })
        assertEquals(listOf(null, null), tabs.all().map { it.name })
    }

    @Test
    fun `editing the address keeps the tab's own name`() = runBlocking {
        val a = (tabs.add("https://a.example/") as TabAdd.Added).id
        db.execute(ReaderSql.RENAME_TAB, mapOf("id" to a, "name" to "Scores"))
        db.execute(ReaderSql.RETITLE_TAB, mapOf("id" to a, "url" to "https://a.example/", "title" to "A"))

        val edit = tabs.edit(a, "Scores", "c.example") as TabEdit.Edited

        assertTrue(edit.readdressed)
        val tab = tabs.all().single()
        assertEquals("https://c.example/", tab.url)
        assertEquals("Scores", tab.name)
        assertNull(tab.title)
        assertEquals(tab, edit.after)
    }

    @Test
    fun `a new name alone renames the tab and keeps its address, title and icon`() = runBlocking {
        val a = (tabs.add("https://a.example/") as TabAdd.Added).id
        db.execute(ReaderSql.RETITLE_TAB, mapOf("id" to a, "url" to "https://a.example/", "title" to "A"))
        db.insert("INSERT INTO icon (tabId, png, fetchedAt) VALUES (?,?,?)", listOf(a, byteArrayOf(1), 5L))

        val edit = tabs.edit(a, "  My   scores${Char(0x200B)} ", "https://a.example/") as TabEdit.Edited

        assertFalse(edit.readdressed)
        val tab = tabs.all().single()
        assertEquals("My scores", tab.name)
        assertEquals("A", tab.title)
        assertEquals(1, db.query("SELECT COUNT(*) FROM icon WHERE tabId = $a") { it.getInt(1) }.single())
        assertEquals(TabEdit.Unchanged, tabs.edit(a, "My scores", "https://a.example/"))
        tabs.edit(a, "   ", "https://a.example/")
        assertNull(tabs.all().single().name)
    }

    @Test
    fun `a name is one line without invisible characters, trimmed and at most 200 characters`() {
        assertEquals("Live scores", TabRules.nameOf(" Live\n\tscores${Char(0x202E)} "))
        assertNull(TabRules.nameOf(" ${Char(0x200B)}\n "))
        assertNull(TabRules.nameOf(null))
        assertEquals("x".repeat(TabRules.NAME_MAX), TabRules.nameOf("x".repeat(TabRules.NAME_MAX)))
        val long = TabRules.nameOf("word ".repeat(TabRules.NAME_MAX))!!
        assertTrue(long.length <= TabRules.NAME_MAX)
        assertTrue(long.endsWith(Char(0x2026)))
        assertEquals("Q&amp;A", TabRules.nameOf("Q&amp;A"))
    }

    @Test
    fun `the name field stops at 200 characters without keeping half of an emoji`() {
        val typed = "x".repeat(TabRules.NAME_MAX - 1) + "😀"
        assertEquals("x".repeat(TabRules.NAME_MAX - 1), TabRules.fieldOf(typed))
        val fits = "x".repeat(TabRules.NAME_MAX - 2) + "😀"
        assertEquals(fits, TabRules.fieldOf("$fits!"))
    }

    @Test
    fun `removing a tab returns it with the tabs that stay, and its icon goes with it`() = runBlocking {
        val a = (tabs.add("https://a.example/") as TabAdd.Added).id
        val b = (tabs.add("https://b.example/") as TabAdd.Added).id
        db.insert("INSERT INTO icon (tabId, png, fetchedAt) VALUES (?,?,?)", listOf(a, byteArrayOf(1), 5L))
        val removal = tabs.remove(a)!!
        assertEquals("https://a.example/", removal.removed.url)
        assertEquals(listOf(b), removal.rest.map { it.id })
        assertNull(tabs.remove(a))
        assertEquals(0, db.query("SELECT COUNT(*) FROM icon") { it.getInt(1) }.single())
    }
}

// The tabs' statements on the plain SQLite, through ReaderSql like Room's generated code.
@Suppress("TooManyFunctions")
class JdbcTabDao(private val db: ReaderSqlite) : ReaderTabDao {

    override fun observeTabs(): Flow<List<TabEntity>> = emptyFlow()

    override suspend fun tabs(): List<TabEntity> = db.query(ReaderSql.TABS, row = ::tabOf)

    override suspend fun tab(id: Long): TabEntity? = db.query(ReaderSql.TAB, mapOf("id" to id), ::tabOf).singleOrNull()

    override suspend fun tabByUrl(url: String): TabEntity? =
        db.query(ReaderSql.TAB_BY_URL, mapOf("url" to url), ::tabOf).singleOrNull()

    override suspend fun tabCount(): Int = db.query(ReaderSql.TAB_COUNT) { it.getInt(1) }.single()

    override suspend fun nextTabPosition(): Int = db.query(ReaderSql.NEXT_TAB_POSITION) { it.getInt(1) }.single()

    override suspend fun insertTab(tab: TabEntity): Long =
        db.insert(
            "INSERT INTO tab (url, title, name, position) VALUES (?,?,?,?)",
            listOf(tab.url, tab.title, tab.name, tab.position),
        )

    override suspend fun setTabPosition(id: Long, position: Int) {
        db.execute(ReaderSql.SET_TAB_POSITION, mapOf("id" to id, "position" to position))
    }

    override suspend fun readdressTab(id: Long, url: String) {
        db.execute(ReaderSql.READDRESS_TAB, mapOf("id" to id, "url" to url))
    }

    override suspend fun renameTab(id: Long, name: String?) {
        db.execute(ReaderSql.RENAME_TAB, mapOf("id" to id, "name" to name))
    }

    override suspend fun deleteTabIcon(tabId: Long) {
        db.execute(ReaderSql.DELETE_TAB_ICON, mapOf("tabId" to tabId))
    }

    override suspend fun deleteTab(id: Long) {
        db.execute(ReaderSql.DELETE_TAB, mapOf("id" to id))
    }

    private fun tabOf(row: java.sql.ResultSet) = TabEntity(
        id = row.getLong("id"),
        url = row.getString("url"),
        title = row.getString("title"),
        name = row.getString("name"),
        position = row.getInt("position"),
    )
}
