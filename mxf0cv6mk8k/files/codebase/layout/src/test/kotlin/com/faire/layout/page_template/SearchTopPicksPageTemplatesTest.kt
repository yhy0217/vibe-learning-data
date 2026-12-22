package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent.Type.TILE_WRAPPER
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_TILE_COMPONENT_NAME
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_TILE_COUNT
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.SEARCH)
internal class SearchTopPicksPageTemplatesTest {
    @ParameterizedTest
    @MethodSource("searchTemplates")
    fun `page 1 lays out a top picks section above the primary grid on every viewport`(
        templates: PageTemplates<*>,
    ) {
        assertThat(templates.getPageTemplate(1).layoutTemplate.rowsByViewport()).allSatisfy { rows ->
            val headerIndex = rows.indexOfFirst { it.singleComponentName() == TOP_PICKS_HEADER_COMPONENT }
            val tileRows = rows.drop(headerIndex + 1).takeWhile { it.isTopPicksTileRow() }
            val columns = tileRows.first().components.size
            val afterTileRows = rows.drop(headerIndex + 1 + tileRows.size)

            assertThat(headerIndex).isGreaterThanOrEqualTo(0)
            assertThat(tileRows).hasSize((TOP_PICKS_TILE_COUNT + columns - 1) / columns)
            assertThat(tileRows.flatMap { it.components }).allSatisfy { component ->
                assertThat(component.isPrimary).isFalse()
            }
            assertThat(afterTileRows.first().singleComponentName()).isEqualTo(TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT)
            assertThat(afterTileRows[1].components).allSatisfy { component ->
                assertThat(component.isPrimarySlot(TILE_WRAPPER)).isTrue()
            }
        }
    }

    @ParameterizedTest
    @MethodSource("searchTemplates")
    fun `page 1 page size counts only the primary tile slots`(templates: PageTemplates<*>) {
        val firstPage = templates.getPageTemplate(1)

        assertThat(firstPage.pageSize).isEqualTo(templates.pageSize)
        assertThat(firstPage.layoutTemplate.rowsByViewport()).allSatisfy { rows ->
            val tileSlots = rows.sumOf { row -> row.components.count { it.getType() == TILE_WRAPPER } }
            val primarySlots = rows.sumOf { it.countPrimaryPageComponentType(TILE_WRAPPER) }

            assertThat(primarySlots).isEqualTo(templates.pageSize)
            assertThat(tileSlots).isGreaterThanOrEqualTo(primarySlots + TOP_PICKS_TILE_COUNT)
        }
    }

    @ParameterizedTest
    @MethodSource("searchTemplates")
    fun `pages after the first have no top picks section`(templates: PageTemplates<*>) {
        assertThat(templates.getPageTemplate(2).layoutTemplate.rowsByViewport()).allSatisfy { rows ->
            assertThat(rows.mapNotNull { it.singleComponentName() }).doesNotContain(
                TOP_PICKS_HEADER_COMPONENT,
                TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT,
            )
            assertThat(rows).noneMatch { it.isTopPicksTileRow() }
        }
    }

    private fun LayoutTemplate.rowsByViewport(): List<List<RowTemplate>> =
        listOfNotNull(xLargeAndAbove, desktopAndAbove, tabletAndAbove, mobileAndAbove)

    private fun RowTemplate.singleComponentName(): String? = components.singleOrNull()?.componentNamePrefix

    private fun RowTemplate.isTopPicksTileRow(): Boolean =
        components.all { it.componentNamePrefix == TOP_PICKS_TILE_COMPONENT_NAME }

    companion object {
        @JvmStatic
        fun searchTemplates(): List<PageTemplates<*>> = listOf(
            ProductSearchPageTemplates(),
            MobileAppProductSearchPageTemplates(),
        )
    }
}
