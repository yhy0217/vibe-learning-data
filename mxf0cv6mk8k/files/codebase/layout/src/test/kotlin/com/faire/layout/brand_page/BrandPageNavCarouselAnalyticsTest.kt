package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ATS_CATEGORY_KEY = "category:women|apparel_2"

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageNavCarouselAnalyticsTest {
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `clickAction logs category-filter-click with the brand, node key, and shortcut source`() {
        val action = BrandPageNavCarouselAnalytics.clickAction(brandToken = brandToken, nodeKey = ATS_CATEGORY_KEY)

        with(action.logEvent!!) {
            assertThat(eventName).isEqualTo(BrandPageNavCarouselAnalytics.CATEGORY_FILTER_CLICK_EVENT)
            assertThat(parameters).containsExactly(
                brandToken.id,
                ATS_CATEGORY_KEY,
                BrandPageNavCarouselAnalytics.SOURCE_SHORTCUT,
            )
        }
    }
}
