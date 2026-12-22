package com.faire.layout.recommendations.landing

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.recommendations.landing.RecommendationsLandingPageTypeResolver.parseRecommendationsLandingPageType
import com.faire.proto.data.RecommendationsLandingPageType
import com.faire.proto.data.RecommendationsLandingPageType.BUY_IT_AGAIN_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RecommendationsLandingPageTypeResolverTest {

    @ParameterizedTest
    @EnumSource(value = RecommendationsLandingPageType::class, names = ["RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN"], mode = EnumSource.Mode.EXCLUDE)
    fun `parseRecommendationsLandingPageType resolves every valid type by name`(type: RecommendationsLandingPageType) {
        assertThat(parseRecommendationsLandingPageType(type.name)).isEqualTo(type)
    }

    @Test
    fun `parseRecommendationsLandingPageType trims surrounding whitespace`() {
        assertThat(parseRecommendationsLandingPageType(" BUY_IT_AGAIN_PRODUCTS ")).isEqualTo(BUY_IT_AGAIN_PRODUCTS)
    }

    @Test
    fun `parseRecommendationsLandingPageType rejects the unknown sentinel`() {
        assertThat(parseRecommendationsLandingPageType(RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN.name)).isNull()
    }

    @Test
    fun `parseRecommendationsLandingPageType rejects unknown, numeric, blank and null values`() {
        assertThat(parseRecommendationsLandingPageType("LIFECYCLE_WELCOME")).isNull()
        assertThat(parseRecommendationsLandingPageType("recently_viewed_products")).isNull()
        assertThat(parseRecommendationsLandingPageType("1")).isNull()
        assertThat(parseRecommendationsLandingPageType("")).isNull()
        assertThat(parseRecommendationsLandingPageType(null)).isNull()
    }
}
