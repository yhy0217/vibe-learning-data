package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.constants.RetailerCategoryPageLayoutConstants.RETAILER_CATEGORY_PAGE_IDENTIFIERS
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutC1BannerMappingTest {

    @Test
    fun `C1_BACKGROUND_COLOR_MAPPING contains all retailer category page identifiers`() {
        assertThat(LoggedOutC1BannerMapping.C1_BACKGROUND_COLOR_MAPPING.keys)
            .containsAll(RETAILER_CATEGORY_PAGE_IDENTIFIERS)
    }

    @Test
    fun `SEO_MAIN_TEXT_MAPPING contains all retailer category page identifiers`() {
        assertThat(LoggedOutC1BannerMapping.SEO_MAIN_TEXT_MAPPING.keys)
            .containsAll(RETAILER_CATEGORY_PAGE_IDENTIFIERS)
    }
}
