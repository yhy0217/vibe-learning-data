package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.producers.BrandPageResultsHeader
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedResultsHeaderRecommender @Inject constructor() :
    ComponentProducerRecommender<BrandPageFeedComponentData>() {
    override val config = RecommenderConfig(
        minTileOverride = 1,
        filterContent = false,
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        @BrandPageResultsHeader resultsHeaderResult: Result<Component?>,
    ): RecommenderData? {
        return produced(context) {
            resultsHeaderResult.getOrThrow()?.let { BrandPageFeedComponentData(component = it) }
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageFeedComponentData,
        batch: TileBatch,
    ): List<Component> = listOf(data.component)
}
