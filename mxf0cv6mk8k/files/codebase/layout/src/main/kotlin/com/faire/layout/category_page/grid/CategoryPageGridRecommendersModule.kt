package com.faire.layout.category_page.grid

import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutRecommendersModule
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import kotlin.reflect.KClass

internal object CategoryPageGridRecommendersModule : LayoutRecommendersModule() {
    override fun configure() {
        bindRecommendersFromSource<CatNavProductGridLayoutCompiler>(CatNavProductGridRecommenderSource)
        bindRecommendersFromSource<CatNavBrandGridLayoutCompiler>(CatNavBrandGridRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(CatNavProductGridLayoutCompiler::class)
                .to<CatNavProductGridViewLayoutProducerGraphImplementation>()
            addBinding(CatNavBrandGridLayoutCompiler::class)
                .to<CatNavBrandGridViewLayoutProducerGraphImplementation>()
        }
    }
}
