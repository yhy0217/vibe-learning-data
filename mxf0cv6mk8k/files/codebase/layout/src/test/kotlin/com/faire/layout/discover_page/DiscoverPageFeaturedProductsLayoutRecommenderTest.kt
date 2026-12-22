package com.faire.layout.discover_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.recommendations.SimilarProductsFromCountrySearcher
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class DiscoverPageFeaturedProductsLayoutRecommenderTest {
    private val recommender = DiscoverPageFeaturedProductsLayoutRecommender(
        actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true),
        userSessionLocationProvider = mockk<ActionScoped<UserSessionLocation>>(relaxed = true),
        layoutElementTranslator = mockk<LayoutElementTranslator>(relaxed = true),
        similarProductsFromCountrySearcher = mockk<SimilarProductsFromCountrySearcher>(relaxed = true),
    )

    @Test
    fun `opts out of token shuffling so the featured product stays first`() {
        assertThat(recommender.config.shuffleTokens).isFalse()
    }
}
