package com.faire.layout.brand_page

import com.faire.api.isIllegalArgumentException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedPlacementTest {
    private val carouselsAfter60Then90Then120Then150 = listOf(2, 2, 3, 3)
    private val carouselsOnLastPage = listOf(2, 2, 2, 2)

    @Test
    fun `a non-carousel feed source cannot be used as a carousel slot`() {
        assertThatThrownBy { BrandPageFeedRecommenderSource.slotIndex(BrandPageFeedGridRecommender::class) }
            .isIllegalArgumentException("BrandPageFeedGridRecommender is not a Brand Page feed carousel slot")
    }

    @Test
    @Requirement("BPIS-3")
    fun `large catalog inserts carousels after 60 90 120 and 150 and not a fifth`() {
        val page2 = BrandPageFeedPlacement.plan(catalogTotal = 5_000L, pageNumber = 2, pageSize = 60)
        val page3 = BrandPageFeedPlacement.plan(catalogTotal = 5_000L, pageNumber = 3, pageSize = 60)

        assertAllViewports(
            page2,
            viewport(
                pageBySlot = carouselsAfter60Then90Then120Then150,
                tileCountsByGroup = listOf(0, 30, 0, 0, 30),
            ),
        )
        assertAllViewports(
            page3,
            viewport(
                pageBySlot = carouselsAfter60Then90Then120Then150,
                tileCountsByGroup = listOf(0, 0, 0, 30, 30),
            ),
        )
    }

    @Test
    @Requirement("BPIS-4")
    fun `large catalog page 1 has no carousels`() {
        val page1 = BrandPageFeedPlacement.plan(catalogTotal = 5_000L, pageNumber = 1, pageSize = 60)

        assertAllViewports(
            page1,
            viewport(
                pageBySlot = carouselsAfter60Then90Then120Then150,
                tileCountsByGroup = listOf(0, 0, 0, 0, 60),
            ),
        )
    }

    @Test
    @Requirement("BPIS-4")
    fun `four-column tablet moves the after-90 and after-150 carousels to the next full row`() {
        val page2 = BrandPageFeedPlacement.plan(
            catalogTotal = 5_000L,
            pageNumber = 2,
            pageSize = 60,
            tabletColumns = BrandPageFeedPlacement.FOUR_COLUMN_TABLET_COLUMNS,
        )
        val page3 = BrandPageFeedPlacement.plan(
            catalogTotal = 5_000L,
            pageNumber = 3,
            pageSize = 60,
            tabletColumns = BrandPageFeedPlacement.FOUR_COLUMN_TABLET_COLUMNS,
        )

        assertThat(page2.tablet).isEqualTo(
            viewport(pageBySlot = carouselsAfter60Then90Then120Then150, tileCountsByGroup = listOf(0, 32, 0, 0, 28)),
        )
        assertThat(page3.tablet).isEqualTo(
            viewport(pageBySlot = carouselsAfter60Then90Then120Then150, tileCountsByGroup = listOf(0, 0, 0, 32, 28)),
        )
        assertThat(page2.desktop).isEqualTo(
            viewport(pageBySlot = carouselsAfter60Then90Then120Then150, tileCountsByGroup = listOf(0, 30, 0, 0, 30)),
        )
    }

    @Test
    @Requirement("BPIS-4")
    fun `four-column tablet collapses from the after-90 carousel when under two rows follow its moved position`() {
        val page2 = BrandPageFeedPlacement.plan(
            catalogTotal = 99L,
            pageNumber = 2,
            pageSize = 60,
            tabletColumns = BrandPageFeedPlacement.FOUR_COLUMN_TABLET_COLUMNS,
        )

        assertThat(page2.tablet).isEqualTo(
            viewport(pageBySlot = carouselsOnLastPage, tileCountsByGroup = listOf(0, 39, 0, 0, 0)),
        )
    }

    @Test
    @Requirement("BPIS-4")
    fun `desktop collapses when remaining after 60 is under 10 while mobile still isolates`() {
        val page1 = BrandPageFeedPlacement.plan(catalogTotal = 65L, pageNumber = 1, pageSize = 60)
        val page2 = BrandPageFeedPlacement.plan(catalogTotal = 65L, pageNumber = 2, pageSize = 60)

        assertThat(page1.mobile).isEqualTo(
            viewport(
                pageBySlot = carouselsOnLastPage,
                tileCountsByGroup = listOf(0, 0, 0, 0, 60),
            ),
        )
        assertThat(page2.mobile).isEqualTo(
            viewport(
                pageBySlot = carouselsOnLastPage,
                tileCountsByGroup = listOf(0, 5, 0, 0, 0),
            ),
        )
        assertThat(page1.desktop).isEqualTo(
            viewport(
                pageBySlot = carouselsOnLastPage,
                tileCountsByGroup = listOf(0, 0, 0, 0, 60),
            ),
        )
        assertThat(page2.desktop).isEqualTo(
            viewport(
                pageBySlot = carouselsOnLastPage,
                tileCountsByGroup = listOf(5, 0, 0, 0, 0),
            ),
        )
    }

    @Test
    @Requirement("BPIS-4")
    fun `desktop collapses after 90 while mobile still isolates mid-page products`() {
        val page2 = BrandPageFeedPlacement.plan(catalogTotal = 95L, pageNumber = 2, pageSize = 60)

        assertThat(page2.mobile).isEqualTo(
            viewport(
                pageBySlot = carouselsOnLastPage,
                tileCountsByGroup = listOf(0, 30, 5, 0, 0),
            ),
        )
        assertThat(page2.desktop).isEqualTo(
            viewport(
                pageBySlot = carouselsOnLastPage,
                tileCountsByGroup = listOf(0, 35, 0, 0, 0),
            ),
        )
    }

    @Test
    @Requirement("BPIS-7")
    fun `short catalog stacks remaining carousels on page 1`() {
        val plan = BrandPageFeedPlacement.plan(catalogTotal = 18L, pageNumber = 1, pageSize = 60)

        assertAllViewports(
            plan,
            viewport(
                pageBySlot = listOf(1, 1, 1, 1),
                tileCountsByGroup = listOf(18, 0, 0, 0, 0),
            ),
        )
    }

    @Test
    @Requirement("BPIS-28")
    fun `zero results stacks all four carousels and no product chunks`() {
        val plan = BrandPageFeedPlacement.plan(catalogTotal = 0L, pageNumber = 1, pageSize = 60)

        assertAllViewports(
            plan,
            viewport(
                pageBySlot = listOf(1, 1, 1, 1),
                tileCountsByGroup = listOf(0, 0, 0, 0, 0),
            ),
        )
    }

    @Test
    @Requirement("BPIS-28")
    fun `later pages of a zero result feed do not claim carousels`() {
        val page2 = BrandPageFeedPlacement.plan(catalogTotal = 0L, pageNumber = 2, pageSize = 60)

        assertAllViewports(
            page2,
            viewport(
                pageBySlot = listOf(1, 1, 1, 1),
                tileCountsByGroup = listOf(0, 0, 0, 0, 0),
            ),
        )
        assertThat(page2.appearsOnPage(2, 0)).isFalse()
        assertThat(page2.appearsOnPage(2, 1)).isFalse()
        assertThat(page2.appearsOnPage(2, 2)).isFalse()
        assertThat(page2.appearsOnPage(2, 3)).isFalse()
        assertThat(page2.appearsOnPage(1, 0)).isTrue()
    }

    @Test
    @Requirement("BPIS-30")
    fun `collapse uses catalog total minus insertion point not page arithmetic`() {
        val eighteen = BrandPageFeedPlacement.planForViewport(
            catalogTotal = 18L,
            pageNumber = 1,
            pageSize = 60,
            columns = BrandPageFeedPlacement.DESKTOP_COLUMNS,
        )
        val fiveThousand = BrandPageFeedPlacement.planForViewport(
            catalogTotal = 5_000L,
            pageNumber = 1,
            pageSize = 60,
            columns = BrandPageFeedPlacement.DESKTOP_COLUMNS,
        )

        assertThat(eighteen).isEqualTo(
            viewport(
                pageBySlot = listOf(1, 1, 1, 1),
                tileCountsByGroup = listOf(18, 0, 0, 0, 0),
            ),
        )
        assertThat(fiveThousand).isEqualTo(
            viewport(
                pageBySlot = carouselsAfter60Then90Then120Then150,
                tileCountsByGroup = listOf(0, 0, 0, 0, 60),
            ),
        )
    }

    @Test
    @Requirement("BPIS-3")
    fun `page 2 of a large catalog splits tiles around the 60 and 90 insertions`() {
        val page2 = BrandPageFeedPlacement.planForViewport(
            catalogTotal = 5_000L,
            pageNumber = 2,
            pageSize = 60,
            columns = BrandPageFeedPlacement.DESKTOP_COLUMNS,
        )

        assertThat(page2).isEqualTo(
            viewport(
                pageBySlot = carouselsAfter60Then90Then120Then150,
                tileCountsByGroup = listOf(0, 30, 0, 0, 30),
            ),
        )
    }

    @Test
    @Requirement("BPIS-3")
    fun `page 3 of a large catalog leads with the after-120 carousel and splits tiles at 150`() {
        val page3 = BrandPageFeedPlacement.planForViewport(
            catalogTotal = 5_000L,
            pageNumber = 3,
            pageSize = 60,
            columns = BrandPageFeedPlacement.DESKTOP_COLUMNS,
        )

        with(page3) {
            assertThat(tileCountsByGroup).isEqualTo(listOf(0, 0, 0, 30, 30))
            assertThat(pageBySlot).isEqualTo(carouselsAfter60Then90Then120Then150)
        }
    }

    @Test
    @Requirement("BPIS-3")
    fun `one slot uses only the 60 insertion`() {
        val page2 = BrandPageFeedPlacement.plan(
            catalogTotal = 5_000L,
            pageNumber = 2,
            pageSize = 60,
            slotCount = 1,
        )

        assertAllViewports(
            page2,
            viewport(pageBySlot = listOf(2), tileCountsByGroup = listOf(0, 60)),
        )
    }

    @Test
    @Requirement("BPIS-3")
    fun `three slots use 60 90 and 120 insertions`() {
        val page2 = BrandPageFeedPlacement.plan(
            catalogTotal = 5_000L,
            pageNumber = 2,
            pageSize = 60,
            slotCount = 3,
        )

        assertAllViewports(
            page2,
            viewport(pageBySlot = listOf(2, 2, 3), tileCountsByGroup = listOf(0, 30, 0, 30)),
        )
    }

    @Test
    @Requirement("BPIS-3")
    fun `extra slots stack at 150 without a fifth insertion point`() {
        val page2 = BrandPageFeedPlacement.plan(
            catalogTotal = 5_000L,
            pageNumber = 2,
            pageSize = 60,
            slotCount = 5,
        )
        val page3 = BrandPageFeedPlacement.plan(
            catalogTotal = 5_000L,
            pageNumber = 3,
            pageSize = 60,
            slotCount = 5,
        )

        assertAllViewports(
            page2,
            viewport(
                pageBySlot = listOf(2, 2, 3, 3, 3),
                tileCountsByGroup = listOf(0, 30, 0, 0, 0, 30),
            ),
        )
        assertAllViewports(
            page3,
            viewport(
                pageBySlot = listOf(2, 2, 3, 3, 3),
                tileCountsByGroup = listOf(0, 0, 0, 30, 0, 30),
            ),
        )
    }

    private fun viewport(
        pageBySlot: List<Int>,
        tileCountsByGroup: List<Int>,
    ): ViewportPlan {
        return ViewportPlan(
            pageBySlot = pageBySlot,
            tileCountsByGroup = tileCountsByGroup,
        )
    }

    @Test
    @Requirement("BPIS-4")
    fun `two-page catalog collapses the after-120 and after-150 carousels onto page 2`() {
        val page2 = BrandPageFeedPlacement.plan(catalogTotal = 100L, pageNumber = 2, pageSize = 60)

        assertThat(page2.desktop).isEqualTo(
            viewport(pageBySlot = listOf(2, 2, 2, 2), tileCountsByGroup = listOf(0, 30, 10, 0, 0)),
        )
        assertThat(page2.xLarge).isEqualTo(
            viewport(pageBySlot = listOf(2, 2, 2, 2), tileCountsByGroup = listOf(0, 40, 0, 0, 0)),
        )
    }

    private fun assertAllViewports(plan: BrandPageFeedPagePlan, expected: ViewportPlan) {
        assertThat(plan.mobile).isEqualTo(expected)
        assertThat(plan.tablet).isEqualTo(expected)
        assertThat(plan.desktop).isEqualTo(expected)
        assertThat(plan.xLarge).isEqualTo(expected)
    }
}
