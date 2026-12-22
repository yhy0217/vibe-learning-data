package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FOUR_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.Companion.fiveColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.fourColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.twoColumnRow
import com.faire.layout.page_template.PageTemplates.EmptyComponent
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.proto.data.TileWrapperComponent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val fourColumnRowWithSingleTile = RowTemplate(
    rowVariant = FOUR_COLUMNS,
    components = listOf(
        RowComponent(TileWrapperComponent),
        RowComponent(EmptyComponent),
        RowComponent(EmptyComponent),
        RowComponent(EmptyComponent),
    ),
)

private val twoColumnRowWithSingleTile = RowTemplate(
    rowVariant = TWO_COLUMNS,
    components = listOf(
        RowComponent(TileWrapperComponent),
        RowComponent(EmptyComponent),
    ),
)

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourcePageTemplatesTest {
    @Test
    fun `expanded template is 45 slots with 5 desktop columns`() {
        val templates = FaireSourcePageTemplatesV2()

        assertThat(templates.pageSize).isEqualTo(45)
        with(templates.defaultPage.layoutTemplate) {
            assertThat(desktopAndAbove).isEqualTo((1..9).map { fiveColumnRow })
            assertThat(xLargeAndAbove).isEqualTo((1..9).map { fiveColumnRow })
            assertThat(tabletAndAbove).isEqualTo((1..11).map { fourColumnRow } + fourColumnRowWithSingleTile)
            assertThat(mobileAndAbove).isEqualTo((1..22).map { twoColumnRow } + twoColumnRowWithSingleTile)
        }
    }
}
