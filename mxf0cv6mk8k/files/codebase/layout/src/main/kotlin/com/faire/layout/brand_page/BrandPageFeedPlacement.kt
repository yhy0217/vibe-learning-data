package com.faire.layout.brand_page

import com.faire.layout.ResponsiveValue
import com.faire.layout.grid.PagedGridMath

/**
 * Plans where the Brand Page feed's carousel slots sit among the catalog's product tiles.
 *
 * The feed is the brand's catalog split into pages of `pageSize` products. Slot `i` belongs after the product at
 * [INSERTION_POINTS]`[i]` (a 1-based position in the whole catalog, not in a page), rounded up to the viewport's
 * next full row; slots beyond the last insertion point stack after it. With `n` slots the page template is a fixed
 * sequence of `n + 1` product groups with a carousel slot between each pair:
 *
 * ```
 * group 0, slot 0, group 1, slot 1, ..., slot n-1, group n
 * ```
 *
 * The plan says, per page, how many tiles each group shows and whether each slot is filled. Everything is planned
 * per viewport because whether a slot collapses depends on how many columns that viewport shows (see
 * [planForViewport]).
 *
 * For example, with four slots, a 5,000-product catalog and 60 products per page, the slots land on pages 2, 2, 3
 * and 3:
 * - Page 1: products 1 to 60, no carousels.
 * - Page 2: slot 0 (after product 60), products 61 to 90, slot 1 (after product 90), products 91 to 120.
 * - Page 3: slot 2 (after product 120), products 121 to 150, slot 3 (after product 150), products 151 to 180.
 *
 * [ViewportPlan.tileCountsByGroup] encodes the same thing as tile counts in template order: entry `i` is the tiles
 * just before slot `i`, and the last entry is the tiles after the final slot. An entry is 0 when no tiles sit just
 * before that slot on the page, which is always the case when the slot renders on another page. The pages above are
 * `[0, 0, 0, 0, 60]`, `[0, 30, 0, 0, 30]` and `[0, 0, 0, 30, 30]`.
 *
 * With 95 products, page 2 differs by viewport. Mobile renders slot 0, products 61 to 90, slot 1, products 91 to 95,
 * then slots 2 and 3 (`[0, 30, 5, 0, 0]`). Desktop collapses slot 1 onward to the end of the catalog, so it renders
 * slot 0, products 61 to 95, then slots 1, 2 and 3 (`[0, 35, 0, 0, 0]`).
 */
internal object BrandPageFeedPlacement {
    val INSERTION_POINTS = listOf(60L, 90L, 120L, 150L)
    const val MOBILE_COLUMNS = 2
    const val TABLET_COLUMNS = 5
    const val FOUR_COLUMN_TABLET_COLUMNS = 4
    const val DESKTOP_COLUMNS = 5
    const val XLARGE_COLUMNS = 6
    private const val MIN_FULL_ROWS_AFTER_CAROUSEL = 2

    fun plan(
        catalogTotal: Long,
        pageNumber: Int,
        pageSize: Int,
        slotCount: Int = INSERTION_POINTS.size,
        tabletColumns: Int = TABLET_COLUMNS,
    ): BrandPageFeedPagePlan {
        return BrandPageFeedPagePlan(
            catalogTotal = catalogTotal,
            mobile = planForViewport(
                catalogTotal = catalogTotal,
                pageNumber = pageNumber,
                pageSize = pageSize,
                columns = MOBILE_COLUMNS,
                slotCount = slotCount,
            ),
            tablet = planForViewport(
                catalogTotal = catalogTotal,
                pageNumber = pageNumber,
                pageSize = pageSize,
                columns = tabletColumns,
                slotCount = slotCount,
            ),
            desktop = planForViewport(
                catalogTotal = catalogTotal,
                pageNumber = pageNumber,
                pageSize = pageSize,
                columns = DESKTOP_COLUMNS,
                slotCount = slotCount,
            ),
            xLarge = planForViewport(
                catalogTotal = catalogTotal,
                pageNumber = pageNumber,
                pageSize = pageSize,
                columns = XLARGE_COLUMNS,
                slotCount = slotCount,
            ),
        )
    }

    /**
     * Plans one viewport's carousel placement for [pageNumber].
     *
     * Each carousel normally sits after the product at its [INSERTION_POINTS] entry (60, 90, 120, 150), rounded up
     * to the next full row at [columns] so the row before it is never partly filled (90 becomes 92 at 4 columns), on
     * the page that contains that position. Once fewer than [MIN_FULL_ROWS_AFTER_CAROUSEL] full rows of tiles
     * would follow that position, that carousel and every later one collapse onto the catalog's last page, after its
     * last tile.
     *
     * Returns, per slot, the page it renders on, and how many of [pageNumber]'s tiles fall in each group around the
     * slots (see [PagedGridMath.groupCountsOnPage]). Collapsed carousels count as inserted after the catalog's last
     * tile, which is why a collapsed carousel's group can hold tiles on the last page.
     */
    fun planForViewport(
        catalogTotal: Long,
        pageNumber: Int,
        pageSize: Int,
        columns: Int,
        slotCount: Int = INSERTION_POINTS.size,
    ): ViewportPlan {
        val page = PagedGridMath.pageOffsets(
            pageNumber = pageNumber,
            pageSize = pageSize,
            totalTiles = catalogTotal,
        )
        val lastPage = PagedGridMath.lastPageNumber(totalTiles = catalogTotal, pageSize = pageSize)
        val insertionCount = minOf(slotCount, INSERTION_POINTS.size)
        val roundedInsertionPoints = INSERTION_POINTS.map {
            PagedGridMath.roundUpToFullRow(tilesBefore = it, columns = columns)
        }
        val firstCollapsedInsertion = firstCollapsedInsertion(
            catalogTotal = catalogTotal,
            columns = columns,
            insertionPoints = roundedInsertionPoints.take(insertionCount),
        )
        val insertionIndexBySlot = List(slotCount) { slot -> minOf(slot, INSERTION_POINTS.lastIndex) }
        val pageBySlot = insertionIndexBySlot.map { insertionIndex ->
            if (insertionIndex < firstCollapsedInsertion) {
                PagedGridMath.pageOfInsertion(
                    tilesBefore = roundedInsertionPoints[insertionIndex],
                    pageSize = pageSize,
                )
            } else {
                lastPage
            }
        }
        val tilesBeforeSlot = insertionIndexBySlot.map { insertionIndex ->
            if (insertionIndex < firstCollapsedInsertion) {
                roundedInsertionPoints[insertionIndex]
            } else {
                catalogTotal.coerceAtLeast(0L)
            }
        }
        val tileCountsByGroup = PagedGridMath.groupCountsOnPage(
            page = page,
            tilesBefore = pageBySlot.zip(tilesBeforeSlot) { slotPage, tilesBefore ->
                tilesBefore.takeIf { slotPage == pageNumber }
            },
        )
        return ViewportPlan(
            pageBySlot = pageBySlot,
            tileCountsByGroup = tileCountsByGroup,
        )
    }

    private fun firstCollapsedInsertion(catalogTotal: Long, columns: Int, insertionPoints: List<Long>): Int {
        if (catalogTotal <= 0L) return 0
        val index = insertionPoints.indexOfFirst {
            !PagedGridMath.hasFullRowsAfter(
                totalTiles = catalogTotal,
                tilesBefore = it,
                rows = MIN_FULL_ROWS_AFTER_CAROUSEL,
                columns = columns,
            )
        }
        return if (index < 0) insertionPoints.size else index
    }
}

/**
 * The placement for every viewport on one page. Each viewport's [ViewportPlan] can differ because the collapse
 * threshold depends on its column count, so the template reads every count as a [ResponsiveValue].
 */
data class BrandPageFeedPagePlan(
    val catalogTotal: Long,
    val mobile: ViewportPlan,
    val tablet: ViewportPlan,
    val desktop: ViewportPlan,
    val xLarge: ViewportPlan,
) {
    /** How many copies of the carousel in [slot] each viewport renders on [pageNumber]: 1 or 0. */
    fun carouselCountOnPage(pageNumber: Int, slot: Int): ResponsiveValue<Int> {
        return ResponsiveValue.responsive(
            mobileAndAbove = countOnPage(mobile, pageNumber, slot),
            tabletAndAbove = countOnPage(tablet, pageNumber, slot),
            desktopAndAbove = countOnPage(desktop, pageNumber, slot),
            xLargeAndAbove = countOnPage(xLarge, pageNumber, slot),
        )
    }

    /** How many tiles each viewport shows in [group] (see [ViewportPlan.tileCountsByGroup]). */
    fun tileCount(group: Int): ResponsiveValue<Int> {
        return ResponsiveValue.responsive(
            mobileAndAbove = mobile.tileCountsByGroup[group],
            tabletAndAbove = tablet.tileCountsByGroup[group],
            desktopAndAbove = desktop.tileCountsByGroup[group],
            xLargeAndAbove = xLarge.tileCountsByGroup[group],
        )
    }

    /**
     * Whether any viewport renders the carousel in [slot] on [pageNumber]. A recommender must produce its data when
     * this is true even if other viewports hide it, because one response serves every viewport.
     */
    fun appearsOnPage(pageNumber: Int, slot: Int): Boolean {
        return countOnPage(mobile, pageNumber, slot) == 1 ||
            countOnPage(tablet, pageNumber, slot) == 1 ||
            countOnPage(desktop, pageNumber, slot) == 1 ||
            countOnPage(xLarge, pageNumber, slot) == 1
    }

    private fun countOnPage(plan: ViewportPlan, pageNumber: Int, slot: Int): Int {
        return if (slot in plan.pageBySlot.indices &&
            plan.pageBySlot[slot] == pageNumber
        ) {
            1
        } else {
            0
        }
    }
}

/**
 * One viewport's placement. [pageBySlot]`[i]` is the feed page the carousel in slot `i` renders on.
 * [tileCountsByGroup]`[i]` is how many of this page's tiles render in group `i`, the group just before slot `i`; the
 * last entry is the group after the final slot.
 */
data class ViewportPlan(
    val pageBySlot: List<Int>,
    val tileCountsByGroup: List<Int>,
)
