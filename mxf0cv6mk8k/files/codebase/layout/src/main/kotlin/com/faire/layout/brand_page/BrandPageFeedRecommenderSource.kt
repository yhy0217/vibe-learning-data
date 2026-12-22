package com.faire.layout.brand_page

import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.page_template.RecommenderSource
import kotlin.reflect.KClass

internal object BrandPageFeedRecommenderSource : RecommenderSource() {
    val resultsHeader = source { recommender<BrandPageFeedResultsHeaderRecommender>() }
    val grid = source { recommender<BrandPageFeedGridRecommender>() }
    val faireSource = source {
        recommender<BrandPageFaireSourceMiniShopProductGridSduiRecommender>()
    }
    val firstCarousel = source { recommender<BrandPageBrandsYouMayLikeSduiRecommender>() }
    val secondCarousel = source { recommender<BrandPageBrandsWithSimilarAttributesSduiRecommender>() }
    val thirdCarousel = source {
        recommender<BrandPagePosProductsYouMightKnowSduiRecommender>()
        recommender<BrandPageProductsYouMightKnowSduiRecommender>()
        recommender<BrandPagePopularWithStoresLikeYoursSduiRecommender>()
        recommender<BrandPageSimilarProductsFromOtherBrandsSduiRecommender>()
    }
    val carouselSlots = listOf(faireSource, firstCarousel, secondCarousel, thirdCarousel)
    val navCarousel = source { recommender<BrandPageFeedNavCarouselRecommender>() }

    fun isCarouselSlotRecommender(recommenderClass: KClass<out ComponentRecommender<*, *>>): Boolean {
        return carouselSlots.any { recommenderClass in it.recommenders }
    }

    fun slotIndex(recommenderClass: KClass<out ComponentRecommender<*, *>>): Int {
        val index = carouselSlots.indexOfFirst { recommenderClass in it.recommenders }
        require(index >= 0) { "${recommenderClass.simpleName} is not a Brand Page feed carousel slot" }
        return index
    }
}
