package com.shadowsiul.pandalauncher

enum class Kind { APP, WIDGET }

/** Something on the home screen. [page] is [HomeLayout.DOCK] for the dock. */
data class HomeItem(
    val id: Long,
    val kind: Kind,
    /** Flattened component name of the app or widget provider. */
    val component: String,
    /** Serial number of the user profile (personal, work) it belongs to. */
    val user: Long,
    val page: Int,
    val x: Int,
    val y: Int,
    val w: Int = 1,
    val h: Int = 1,
    val widgetId: Int = 0,
)

data class Cell(val page: Int, val x: Int, val y: Int)

/** Where everything sits. Plain Kotlin with no Android types, so it can be unit tested. */
class HomeLayout(cols: Int, rows: Int, items: List<HomeItem> = emptyList()) {

    var cols = cols
        private set
    var rows = rows
        private set

    private val byId = LinkedHashMap<Long, HomeItem>().apply { items.forEach { put(it.id, it) } }

    val items: List<HomeItem> get() = byId.values.toList()

    val pageCount: Int get() = maxOf(1, (byId.values.maxOfOrNull { it.page } ?: 0) + 1)

    operator fun get(id: Long): HomeItem? = byId[id]

    fun nextId(): Long = (byId.keys.maxOrNull() ?: 0L) + 1

    fun put(item: HomeItem) {
        byId[item.id] = item
    }

    fun remove(id: Long) {
        byId.remove(id)
    }

    private fun rowsOn(page: Int) = if (page == DOCK) 1 else rows

    fun fits(page: Int, x: Int, y: Int, w: Int, h: Int, ignore: Long = NONE): Boolean {
        if (x < 0 || y < 0 || x + w > cols || y + h > rowsOn(page)) return false
        return byId.values.none {
            it.id != ignore && it.page == page &&
                x < it.x + it.w && it.x < x + w && y < it.y + it.h && it.y < y + h
        }
    }

    /** The free spot closest to (x, y) on one page, or null when nothing that size fits. */
    fun nearestFree(page: Int, x: Int, y: Int, w: Int, h: Int, ignore: Long = NONE): Cell? {
        var best: Cell? = null
        var bestDistance = Int.MAX_VALUE
        for (cy in 0..rowsOn(page) - h) for (cx in 0..cols - w) {
            val d = (cx - x) * (cx - x) + (cy - y) * (cy - y)
            if (d < bestDistance && fits(page, cx, cy, w, h, ignore)) {
                best = Cell(page, cx, cy)
                bestDistance = d
            }
        }
        return best
    }

    /** First free spot from [fromPage] on. Falls back to a new page, so it always succeeds. */
    fun firstFree(w: Int, h: Int, fromPage: Int = 0): Cell {
        require(w in 1..cols && h in 1..rows) { "$w x $h is larger than the grid" }
        for (page in maxOf(0, fromPage) until pageCount) {
            nearestFree(page, 0, 0, w, h)?.let { return it }
        }
        return Cell(maxOf(pageCount, fromPage), 0, 0)
    }

    /** Drops empty pages. The first page always stays. */
    fun compact() {
        val used = byId.values.map { it.page }.filter { it > 0 }.toSortedSet().toList()
        for (item in items) {
            if (item.page > 0) put(item.copy(page = used.indexOf(item.page) + 1))
        }
    }

    /** Changes the grid size, moving only the items that no longer fit. */
    fun resizeGrid(newCols: Int, newRows: Int) {
        val old = items
        cols = newCols
        rows = newRows
        byId.clear()
        val displaced = ArrayList<HomeItem>()
        for (item in old) {
            val sized = item.copy(w = minOf(item.w, cols), h = minOf(item.h, rows))
            if (fits(sized.page, sized.x, sized.y, sized.w, sized.h)) put(sized) else displaced += sized
        }
        for (item in displaced) {
            val c = firstFree(item.w, item.h, maxOf(0, item.page))
            put(item.copy(page = c.page, x = c.x, y = c.y))
        }
    }

    companion object {
        const val DOCK = -1
        const val NONE = -1L
    }
}
