package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class BrandCatNavImpressionPathBuilderTest {
    @Test
    fun `builds the brand catnav search path from the lowercased navigation path`() {
        assertThat(BrandCatNavImpressionPathBuilder.build("New Brands|Home Living"))
            .isEqualTo("/api/v2/search/brands/category/new-brands|home-living")
    }

    @Test
    fun `builds the base path for an empty navigation path`() {
        assertThat(BrandCatNavImpressionPathBuilder.build("")).isEqualTo("/api/v2/search/brands/category/")
    }

    @Test
    fun `truncates paths at the impression path limit`() {
        val path = BrandCatNavImpressionPathBuilder.build("a".repeat(ImpressionsRecorder.MAX_PATH_LENGTH))

        assertThat(path).hasSize(ImpressionsRecorder.MAX_PATH_LENGTH - 1)
    }
}
