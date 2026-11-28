package app.nonnawatch.listener.light

/**
 * Stands in for Room's database in PC tests: a list that answers the same queries as the SQL in
 * WaitingLightDao. Set [broken] to make every call fail like a full or damaged database.
 */
class FakeWaitingLightDao : WaitingLightDao {
    val rows = mutableListOf<WaitingLightRow>()
    var broken = false
    private var nextId = 1L

    private val oldestFirst = compareBy<WaitingLightRow>({ it.tsMs }, { it.id })

    override suspend fun insert(row: WaitingLightRow): Long {
        check()
        val id = nextId++
        rows += row.copy(id = id)
        return id
    }

    override suspend fun oldest(room: String, limit: Int): List<WaitingLightRow> {
        check()
        return rows.filter { it.room == room }.sortedWith(oldestFirst).take(limit)
    }

    override suspend fun delete(ids: List<Long>) {
        check()
        rows.removeAll { it.id in ids }
    }

    override suspend fun deleteStale(room: String, oldestMs: Long) {
        check()
        rows.removeAll { it.room != room || it.tsMs < oldestMs }
    }

    override suspend fun keepNewest(keep: Int) {
        check()
        val newest = rows.sortedWith(oldestFirst.reversed()).take(keep).map { it.id }.toSet()
        rows.removeAll { it.id !in newest }
    }

    override suspend fun count(room: String): Int {
        check()
        return rows.count { it.room == room }
    }

    private fun check() {
        if (broken) throw IllegalStateException("database or disk is full")
    }
}
