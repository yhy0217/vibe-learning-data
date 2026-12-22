package com.faire.layout.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class PagedGridMathTest {
    @Test
    fun `roundUpToFullRow keeps a count that already fills its rows`() {
        assertThat(PagedGridMath.roundUpToFullRow(tilesBefore = 60L, columns = 2)).isEqualTo(60L)
        assertThat(PagedGridMath.roundUpToFullRow(tilesBefore = 60L, columns = 4)).isEqualTo(60L)
        assertThat(PagedGridMath.roundUpToFullRow(tilesBefore = 90L, columns = 5)).isEqualTo(90L)
        assertThat(PagedGridMath.roundUpToFullRow(tilesBefore = 90L, columns = 6)).isEqualTo(90L)
    }

    @Test
    fun `roundUpToFullRow rounds a mid-row count up to the end of its row`() {
        assertThat(PagedGridMath.roundUpToFullRow(tilesBefore = 90L, columns = 4)).isEqualTo(92L)
        assertThat(PagedGridMath.roundUpToFullRow(tilesBefore = 150L, columns = 4)).isEqualTo(152L)
        assertThat(PagedGridMath.roundUpToFullRow(tilesBefore = 61L, columns = 5)).isEqualTo(65L)
        assertThat(PagedGridMath.roundUpToFullRow(tilesBefore = 1L, columns = 6)).isEqualTo(6L)
    }

    @Test
    fun `hasFullRowsAfter needs at least rows times columns tiles after the insertion`() {
        assertThat(hasTwoFullRowsAfter60(totalTiles = 64L, columns = 2)).isTrue()
        assertThat(hasTwoFullRowsAfter60(totalTiles = 63L, columns = 2)).isFalse()
        assertThat(hasTwoFullRowsAfter60(totalTiles = 68L, columns = 4)).isTrue()
        assertThat(hasTwoFullRowsAfter60(totalTiles = 67L, columns = 4)).isFalse()
        assertThat(hasTwoFullRowsAfter60(totalTiles = 70L, columns = 5)).isTrue()
        assertThat(hasTwoFullRowsAfter60(totalTiles = 69L, columns = 5)).isFalse()
        assertThat(hasTwoFullRowsAfter60(totalTiles = 72L, columns = 6)).isTrue()
        assertThat(hasTwoFullRowsAfter60(totalTiles = 71L, columns = 6)).isFalse()
    }

    @Test
    fun `hasFullRowsAfter is false when the tiles end before the insertion`() {
        assertThat(hasTwoFullRowsAfter60(totalTiles = 18L, columns = 5)).isFalse()
    }

    @Test
    fun `pageOfInsertion puts content after a page's last tile at the top of the next page`() {
        assertThat(PagedGridMath.pageOfInsertion(tilesBefore = 0L, pageSize = 60)).isEqualTo(1)
        assertThat(PagedGridMath.pageOfInsertion(tilesBefore = 59L, pageSize = 60)).isEqualTo(1)
        assertThat(PagedGridMath.pageOfInsertion(tilesBefore = 60L, pageSize = 60)).isEqualTo(2)
        assertThat(PagedGridMath.pageOfInsertion(tilesBefore = 92L, pageSize = 60)).isEqualTo(2)
        assertThat(PagedGridMath.pageOfInsertion(tilesBefore = 120L, pageSize = 60)).isEqualTo(3)
    }

    @Test
    fun `lastPageNumber is the page holding the last tile`() {
        assertThat(PagedGridMath.lastPageNumber(totalTiles = 1L, pageSize = 60)).isEqualTo(1)
        assertThat(PagedGridMath.lastPageNumber(totalTiles = 60L, pageSize = 60)).isEqualTo(1)
        assertThat(PagedGridMath.lastPageNumber(totalTiles = 61L, pageSize = 60)).isEqualTo(2)
        assertThat(PagedGridMath.lastPageNumber(totalTiles = 5_000L, pageSize = 60)).isEqualTo(84)
    }

    @Test
    fun `lastPageNumber is 1 when there are no tiles`() {
        assertThat(PagedGridMath.lastPageNumber(totalTiles = 0L, pageSize = 60)).isEqualTo(1)
    }

    @Test
    fun `pageOffsets covers a full page`() {
        assertThat(PagedGridMath.pageOffsets(pageNumber = 1, pageSize = 60, totalTiles = 5_000L))
            .isEqualTo(PageOffsets(startInclusive = 0L, endExclusive = 60L))
        assertThat(PagedGridMath.pageOffsets(pageNumber = 2, pageSize = 60, totalTiles = 5_000L))
            .isEqualTo(PageOffsets(startInclusive = 60L, endExclusive = 120L))
    }

    @Test
    fun `pageOffsets stops the last page at the last tile`() {
        assertThat(PagedGridMath.pageOffsets(pageNumber = 2, pageSize = 60, totalTiles = 95L))
            .isEqualTo(PageOffsets(startInclusive = 60L, endExclusive = 95L))
    }

    @Test
    fun `pageOffsets is empty for pages past the last tile`() {
        assertThat(PagedGridMath.pageOffsets(pageNumber = 3, pageSize = 60, totalTiles = 95L))
            .isEqualTo(PageOffsets(startInclusive = 120L, endExclusive = 120L))
        assertThat(PagedGridMath.pageOffsets(pageNumber = 1, pageSize = 60, totalTiles = 0L))
            .isEqualTo(PageOffsets(startInclusive = 0L, endExclusive = 0L))
    }

    @Test
    fun `groupCountsOnPage splits the page at each insertion on it`() {
        val page2 = PageOffsets(startInclusive = 60L, endExclusive = 120L)

        assertThat(PagedGridMath.groupCountsOnPage(page = page2, tilesBefore = listOf(60L, 90L, null, null)))
            .containsExactly(0, 30, 0, 0, 30)
    }

    @Test
    fun `groupCountsOnPage puts every tile in the last group when no insertion is on the page`() {
        val page1 = PageOffsets(startInclusive = 0L, endExclusive = 60L)

        assertThat(PagedGridMath.groupCountsOnPage(page = page1, tilesBefore = listOf(null, null, null, null)))
            .containsExactly(0, 0, 0, 0, 60)
    }

    @Test
    fun `groupCountsOnPage clamps insertions after the page's last tile to the page end`() {
        val lastPage = PageOffsets(startInclusive = 60L, endExclusive = 95L)

        assertThat(PagedGridMath.groupCountsOnPage(page = lastPage, tilesBefore = listOf(60L, 95L, 95L, 95L)))
            .containsExactly(0, 35, 0, 0, 0)
        assertThat(PagedGridMath.groupCountsOnPage(page = lastPage, tilesBefore = listOf(60L, 90L, 120L, null)))
            .containsExactly(0, 30, 5, 0, 0)
    }

    private fun hasTwoFullRowsAfter60(totalTiles: Long, columns: Int): Boolean =
        PagedGridMath.hasFullRowsAfter(
            totalTiles = totalTiles,
            tilesBefore = 60L,
            rows = 2,
            columns = columns,
        )
}
