package com.faire.layout.homepage

import com.faire.layout.retailer_homepage.HomepageLayoutGenerator
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
import com.faire.proto.data.LayoutElement.DisplayPage.HOMEPAGE
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealHomepageLayoutGenerator @Inject internal constructor(
    private val homepageLayoutCompiler: HomepageLayoutCompiler,
    private val marketsHomepageLayoutCompiler: MarketsHomepageLayoutCompiler,
) : HomepageLayoutGenerator {
    override fun generateLayoutElements(
        identifier: String,
        recommenderClassesToRefresh: Set<String>?,
        isAsyncGeneration: Boolean,
        displayPage: LayoutElement.DisplayPage,
    ) {
        require(displayPage in setOf(HOMEPAGE, FAIRE_MARKET_HOMEPAGE_V2)) {
            "Unsupported display page: $displayPage"
        }

        @Suppress("ElseCaseInsteadOfExhaustiveWhen")
        val compiler = when (displayPage) {
            HOMEPAGE -> homepageLayoutCompiler
            FAIRE_MARKET_HOMEPAGE_V2 -> marketsHomepageLayoutCompiler
            else -> error("Unsupported display page: $displayPage")
        }
        if (recommenderClassesToRefresh.isNullOrEmpty()) {
            compiler.generateElements(
                identifier = identifier,
                isAsyncGeneration = isAsyncGeneration,
            )
        } else {
            val recommendersToRefresh = compiler.getComponentRecommenders(identifierBased = true, global = false)
                .filter { it.getRecommenderClassName() in recommenderClassesToRefresh }
            compiler.generateElements(
                identifier = identifier,
                recommendersToRefresh = recommendersToRefresh,
                isAsyncGeneration = isAsyncGeneration,
            )
        }
    }
}
