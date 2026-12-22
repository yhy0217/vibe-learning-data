package com.faire.layout.brand_page

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.ALL_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.BOTTOM_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.CAROUSELS_TO_RETURN_UNKNOWN
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageRecommenderSourceTest {

    @Test
    fun `ALL_CAROUSELS includes both the bottom-only and non-bottom recommenders`() {
        val all = BrandPageRecommenderSource(BrandPageLayoutRequest(carouselsToReturn = ALL_CAROUSELS)).all.recommenders

        assertThat(all).contains(
            BrandPageBuyFromSamplesSduiRecommender::class,
            BrandPageBrandsYouMayLikeSduiRecommender::class,
            BrandPageSimilarProductsFromOtherBrandsSduiRecommender::class,
        )
    }

    @Test
    fun `BOTTOM_CAROUSELS excludes the non-bottom buy-from-samples recommenders`() {
        val bottom = BrandPageRecommenderSource(BrandPageLayoutRequest(carouselsToReturn = BOTTOM_CAROUSELS)).all.recommenders

        assertThat(bottom).contains(
            BrandPageBrandsYouMayLikeSduiRecommender::class,
            BrandPageSimilarProductsFromOtherBrandsSduiRecommender::class,
        )
        assertThat(bottom).doesNotContain(
            BrandPageBuyFromSamplesSduiRecommender::class,
        )
    }

    @Test
    fun `NOT_BOTTOM_CAROUSELS only includes the buy-from-samples recommenders`() {
        val notBottom = BrandPageRecommenderSource(BrandPageLayoutRequest(carouselsToReturn = NOT_BOTTOM_CAROUSELS)).all.recommenders

        assertThat(notBottom).containsExactly(BrandPageBuyFromSamplesSduiRecommender::class)
        assertThat(notBottom).doesNotContain(BrandPageSimilarProductsFromOtherBrandsSduiRecommender::class)
    }

    @Test
    fun `throws when carousels to return is missing or invalid`() {
        assertThatThrownBy {
            BrandPageRecommenderSource(BrandPageLayoutRequest()).all
        }.isBadRequest("Must specify carousels to return")

        assertThatThrownBy {
            BrandPageRecommenderSource(BrandPageLayoutRequest(carouselsToReturn = CAROUSELS_TO_RETURN_UNKNOWN)).all
        }.isBadRequest("Must specify carousels to return")

        assertThatThrownBy {
            BrandPageRecommenderSource(null).all
        }.isBadRequest("Must specify carousels to return")
    }
}
