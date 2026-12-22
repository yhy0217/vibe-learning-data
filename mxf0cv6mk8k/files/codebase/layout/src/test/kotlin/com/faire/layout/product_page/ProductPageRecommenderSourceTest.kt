package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageRecommenderSourceTest {

    @Test
    fun `sduiMiniShop contains the mini-shop recommenders in order`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)

        assertThat(source.sduiMiniShop.recommenders).containsExactly(
            BuyModePdpAssignmentProducerRecommender::class,
            ProductPageMiniShopBrandHeaderRecommender::class,
            ProductPageMiniShopBrandHeaderSduiProducerRecommender::class,
            ProductPageMiniShopMoreFromBrandSduiProducerRecommender::class,
            ProductPageMiniShopShopAllButtonProducerRecommender::class,
            ProductPageMiniShopBrandBestsellersSduiProducerRecommender::class,
            ProductPageMiniShopNewSinceLastOrderSduiProducerRecommender::class,
            ProductPageMiniShopCollectionCarouselSduiProducerRecommender::class,
            ProductPageFaireSourceMiniShopHeaderRecommender::class,
            ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender::class,
        )
    }

    @Test
    fun `sduiProductAttributes contains the SDUI attributes recommender`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)

        assertThat(source.sduiProductAttributes.recommenders).containsExactly(
            ProductPageAttributesSduiProducerRecommender::class,
        )
    }

    @Test
    fun `sduiReviews contains the SDUI review recommender`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)

        assertThat(source.sduiReviews.recommenders).containsExactly(
            ProductPageReviewElementSduiProducerRecommender::class,
        )
    }

    @Test
    fun `sduiStandaloneCompareFlare contains the standalone compare recommender`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)

        assertThat(source.sduiStandaloneCompareFlare.recommenders).containsExactly(
            ProductPageStandaloneCompareFlareSduiProducerRecommender::class,
        )
    }

    @Test
    fun `sduiContinueYourBrandPageSearch contains the continue your search recommender`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)

        assertThat(source.sduiContinueYourBrandPageSearch.recommenders).containsExactly(
            ProductPageContinueYourBrandPageSearchSduiProducerRecommender::class,
        )
    }

    @Test
    fun `sduiExplorePreorders contains the preorder recommenders once each`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)

        assertThat(source.sduiExplorePreorders.recommenders).containsExactly(
            ProductPageAtsPreorderSduiProducerRecommender::class,
            ProductPagePreorderGridSduiProducerRecommender::class,
        )
    }

    @Test
    fun `explore uses the grid ordering when pdpFeedAsGrid is enabled`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = true)

        assertThat(source.explore.recommenders).containsExactly(
            ProductPageRecentlyViewedSduiProducerRecommender::class,
            ProductPageSimilarProductsSduiProducerRecommender::class,
        )
    }

    @Test
    fun `explore uses the default ordering when pdpFeedAsGrid is disabled`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)

        assertThat(source.explore.recommenders).containsExactly(
            ProductPageSimilarProductsSduiProducerRecommender::class,
            ProductPageWomensApparelAttributesSduiProducerRecommender::class,
            ProductPageRecentlyViewedSduiProducerRecommender::class,
            ProductPageEcoFriendlySduiProducerRecommender::class,
            ProductPageProductsYouMightKnowSduiProducerRecommender::class,
            ProductPagePopularWithStoresLikeYoursSduiProducerRecommender::class,
            LoggedOutProductPageRelatedProductsRecommender::class,
            LoggedOutProductPageRelatedProductsSduiRecommender::class,
        )
    }

    @Test
    fun `sources returns all seven groups`() {
        val source = ProductPageRecommenderSource(pdpFeedAsGrid = false)

        assertThat(source.sources).containsExactly(
            source.sduiContinueYourBrandPageSearch,
            source.sduiMiniShop,
            source.sduiProductAttributes,
            source.sduiReviews,
            source.sduiStandaloneCompareFlare,
            source.sduiExplorePreorders,
            source.explore,
        )
    }
}
