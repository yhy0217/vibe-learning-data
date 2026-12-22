package com.faire.layout.browse_landing_page

import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutRecommendersModule
import com.faire.layout_compiler.producers.BrowseTabViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import kotlin.reflect.KClass

/**
 * Module containing the mobile Browse tab's recommender and producer-graph bindings.
 */
object BrowseTabRecommendersModule : LayoutRecommendersModule() {
    override fun configure() {
        bindRecommendersFromSource<BrowseTabCompiler>(BrowseTabRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(BrowseTabCompiler::class).to<BrowseTabViewLayoutProducerGraphImplementation>()
        }
    }
}
