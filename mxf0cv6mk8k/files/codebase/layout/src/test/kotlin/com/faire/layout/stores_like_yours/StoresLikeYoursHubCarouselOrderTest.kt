package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursHubCarouselOrderTest {
    @Test
    fun `the carousels favor a repeated product in the order of the page`() {
        val carouselOfRecommender = mapOf(
            StoresLikeYoursHubTopReorderedProductsProducerRecommender::class to
                StoresLikeYoursHubCarousel.TOP_REORDERED,
            StoresLikeYoursHubPopularNearYouProducerRecommender::class to StoresLikeYoursHubCarousel.POPULAR_NEAR_YOU,
            StoresLikeYoursHubMatchesYourStyleProducerRecommender::class to StoresLikeYoursHubCarousel.MATCHES,
        )

        val pageOrder = StoresLikeYoursPageRecommenderSource.allRecommenders.mapNotNull { carouselOfRecommender[it] }

        assertThat(pageOrder).isEqualTo(StoresLikeYoursHubCarousel.entries)
    }
}
