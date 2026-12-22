package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.producers.NavCarouselProducer.NavCarousel
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.search.SearchBrandProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedNavCarouselRecommender @Inject constructor() :
    ComponentProducerRecommender<BrandPageFeedComponentData>() {
    override val config = RecommenderConfig(
        minTileOverride = 1,
        filterContent = false,
    )

    @Suppress("UnusedParameter")
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        searchResponse: SearchBrandProductsClient.SearchBrandProductResponse,
        navCarouselResult: Result<NavCarousel>,
    ): RecommenderData? {
        return produced(context) {
            navCarouselResult.getOrThrow().component?.let { BrandPageFeedComponentData(component = it) }
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageFeedComponentData,
        batch: TileBatch,
    ): List<Component> = listOf(data.component)
}
