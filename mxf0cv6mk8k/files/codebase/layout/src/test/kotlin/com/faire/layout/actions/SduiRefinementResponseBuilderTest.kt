package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FilterSection
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class SduiRefinementResponseBuilderTest {
    @Test
    fun `keeps sorting as a desktop-gated bar popover and a modal single-select below the pill list`() {
        val priceSection = RefinementSection(
            singleSelect = RefinementSection.SingleSelect(),
            fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
            displayHeader = "Price",
        )

        val menuAndBar = SduiRefinementResponseBuilder.build(
            RefinementContainer(
                refinementPills = listOf(sortingPill, topShopPill),
                refinementSections = listOf(priceSection),
            ),
        )

        // Bar keeps every pill in order; the sorting popover is gated to desktop viewports.
        assertThat(menuAndBar.bar.refinementPills).containsExactly(
            sortingPill.copy(viewports = listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)),
            topShopPill,
        )
        // Mobile/tablet modal: quick-toggle pills, then the sorting single-select, then the refinement sections.
        assertThat(menuAndBar.menu.sections).containsExactly(
            RefinementSection(
                refinementPillList = RefinementSection.RefinementPillList(refinementPills = listOf(topShopPill)),
                fieldName = FilterSection.FieldName.QUICK_TOGGLES,
                id = "section:quick_toggles",
                viewports = listOf(WebClientSize.MOBILE, WebClientSize.TABLET),
            ),
            sortingInnerSection.copy(viewports = listOf(WebClientSize.MOBILE, WebClientSize.TABLET)),
            priceSection,
        )
    }

    @Test
    fun `drops the sorting pill and unrestricts the sorting section when sorting does not render in the bar`() {
        val menuAndBar = SduiRefinementResponseBuilder.build(
            refinementContainer = RefinementContainer(refinementPills = listOf(sortingPill, topShopPill)),
            sortingRendersInBar = false,
        )

        assertThat(menuAndBar.bar.refinementPills).containsExactly(topShopPill)
        assertThat(menuAndBar.menu.sections).containsExactly(
            RefinementSection(
                refinementPillList = RefinementSection.RefinementPillList(refinementPills = listOf(topShopPill)),
                fieldName = FilterSection.FieldName.QUICK_TOGGLES,
                id = "section:quick_toggles",
                viewports = listOf(WebClientSize.MOBILE, WebClientSize.TABLET),
            ),
            sortingInnerSection.copy(viewports = listOf()),
        )
    }

    @Test
    fun `passes a nested category drilldown tree into the menu unchanged`() {
        val categorySection = RefinementSection(
            drilldownTree = RefinementSection.DrilldownTree(
                options = listOf(
                    RefinementSection.RefinementOption(
                        key = "category:Apparel",
                        displayName = "Apparel",
                        subOptions = listOf(
                            RefinementSection.RefinementOption(key = "category:Apparel|Shirts", displayName = "Shirts"),
                        ),
                    ),
                ),
                defaultKey = "category:All Products",
                optionGroups = listOf(
                    RefinementSection.RefinementOptionGroup(key = "ats_nav", displayName = "Available to Ship"),
                ),
            ),
            fieldName = FilterSection.FieldName.CATEGORY,
            displayHeader = "Category",
        )

        with(SduiRefinementResponseBuilder.build(RefinementContainer(refinementSections = listOf(categorySection)))) {
            assertThat(menu.sections).containsExactly(categorySection)
            assertThat(bar.refinementPills).isEmpty()
        }
    }

    @Test
    fun `returns empty menu and bar when there are no refinements`() {
        val menuAndBar = SduiRefinementResponseBuilder.build(RefinementContainer())

        assertThat(menuAndBar.menu.sections).isEmpty()
        assertThat(menuAndBar.bar.refinementPills).isEmpty()
    }

    @Test
    fun `keeps pills excluded from the menu in the bar only`() {
        val menuAndBar = SduiRefinementResponseBuilder.build(
            refinementContainer = RefinementContainer(
                refinementPills = listOf(categoryPill, topShopPill),
            ),
            fieldNamesExcludedFromMenu = setOf(FilterSection.FieldName.TOP_CATEGORY_PILLS),
        )

        assertThat(menuAndBar.bar.refinementPills).containsExactly(categoryPill, topShopPill)
        assertThat(menuAndBar.menu.sections).containsExactly(
            RefinementSection(
                refinementPillList = RefinementSection.RefinementPillList(refinementPills = listOf(topShopPill)),
                fieldName = FilterSection.FieldName.QUICK_TOGGLES,
                id = "section:quick_toggles",
                viewports = listOf(WebClientSize.MOBILE, WebClientSize.TABLET),
            ),
        )
    }

    @Test
    fun `omits the quick toggles section when excluded pills are the only non-sorting pills`() {
        val menuAndBar = SduiRefinementResponseBuilder.build(
            refinementContainer = RefinementContainer(
                refinementPills = listOf(categoryPill),
            ),
            fieldNamesExcludedFromMenu = setOf(FilterSection.FieldName.TOP_CATEGORY_PILLS),
        )

        assertThat(menuAndBar.menu.sections).isEmpty()
        assertThat(menuAndBar.bar.refinementPills).containsExactly(categoryPill)
    }

    private val topShopPill = RefinementPill(
        toggle = RefinementPill.Toggle(key = "top_shop", displayName = "Top Shop"),
        fieldName = FilterSection.FieldName.TOP_SHOP,
    )

    private val categoryPill = RefinementPill(
        toggle = RefinementPill.Toggle(key = "category:Apparel", displayName = "Apparel"),
        fieldName = FilterSection.FieldName.TOP_CATEGORY_PILLS,
    )

    private val sortingInnerSection = RefinementSection(
        singleSelect = RefinementSection.SingleSelect(),
        fieldName = FilterSection.FieldName.SORTING,
        displayHeader = "Sort by",
    )

    private val sortingPill = RefinementPill(
        fieldName = FilterSection.FieldName.SORTING,
        popover = RefinementPill.Popover(section = sortingInnerSection),
    )
}
