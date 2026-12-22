package com.faire.layout.grid

/**
 * Index math for a tile grid split into pages. `tilesBefore` is how many tiles come before inserted content across
 * all pages, which is also the [PageOffsets] offset where that content sits. Page numbers are 1-based.
 */
internal object PagedGridMath {
    /** Rounds [tilesBefore] up to a multiple of [columns] so the row before inserted content is always full. */
    fun roundUpToFullRow(tilesBefore: Long, columns: Int): Long {
        val remainder = tilesBefore % columns
        return if (remainder == 0L) tilesBefore else tilesBefore + (columns - remainder)
    }

    fun hasFullRowsAfter(totalTiles: Long, tilesBefore: Long, rows: Int, columns: Int): Boolean =
        totalTiles - tilesBefore >= rows.toLong() * columns

    /** The page inserted content renders on. With 60 tiles per page, content after 60 tiles starts page 2. */
    fun pageOfInsertion(tilesBefore: Long, pageSize: Int): Int =
        pageNumberOfOffset(offset = tilesBefore, pageSize = pageSize)

    fun lastPageNumber(totalTiles: Long, pageSize: Int): Int {
        if (totalTiles <= 0L) return 1
        return pageNumberOfOffset(offset = totalTiles - 1, pageSize = pageSize)
    }

    fun pageOffsets(pageNumber: Int, pageSize: Int, totalTiles: Long): PageOffsets {
        val startInclusive = (pageNumber - 1L) * pageSize
        val endExclusive = minOf(startInclusive + pageSize, maxOf(totalTiles, startInclusive))
        return PageOffsets(startInclusive = startInclusive, endExclusive = endExclusive)
    }

    /**
     * Counts [page]'s tiles in each of the `tilesBefore.size + 1` groups. Group `i` holds the tiles between the
     * previous insertion on this page and insertion `i`, and is empty when `tilesBefore[i]` is null because insertion
     * `i` renders on another page. The last group holds the tiles after the final insertion on this page.
     */
    fun groupCountsOnPage(page: PageOffsets, tilesBefore: List<Long?>): List<Int> {
        val counts = MutableList(tilesBefore.size + 1) { 0 }
        var cursor = page.startInclusive
        for ((index, tilesBeforeInsertion) in tilesBefore.withIndex()) {
            if (tilesBeforeInsertion == null) continue
            val boundary = tilesBeforeInsertion.coerceIn(page.startInclusive, page.endExclusive)
            counts[index] += (boundary - cursor).toInt().coerceAtLeast(0)
            cursor = boundary
        }
        counts[tilesBefore.size] += (page.endExclusive - cursor).toInt().coerceAtLeast(0)
        return counts
    }

    private fun pageNumberOfOffset(offset: Long, pageSize: Int): Int = (offset / pageSize).toInt() + 1
}

/** A page's tiles as offsets across all pages, from [startInclusive] up to but not including [endExclusive]. */
internal data class PageOffsets(
    val startInclusive: Long,
    val endExclusive: Long,
)
