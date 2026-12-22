package com.faire.layout_compiler.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.PromotionalEventLayoutTakeover
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Companion.GLOBAL
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.toComponentDisplayPage
import com.faire.layout_compiler.toComponentPlatform
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)

@Singleton
class FetchedRecommenderDataFromDbProducer @Inject internal constructor(
    private val dynamoDataProvider: ComponentRecommenderDataDynamoProvider,
    private val promotionalEventLayoutTakeover: PromotionalEventLayoutTakeover,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        layoutCalculatorContext: LayoutCalculatorContext,
    ): FetchedRecommenderData {
        val displayPage = when {
            context.displayPage == DisplayPage.SEE_MORE_PAGE -> getDisplayPageKeyForSeeMore(context.retailerToken)
            else -> context.displayPage
        }

        val identifier = context.identifier ?: return FetchedRecommenderData()
        val recommenderData = dynamoDataProvider.list(
            identifier = identifier,
            secondaryIdentifier = context.secondaryIdentifier,
            displayPage = displayPage.toComponentDisplayPage(),
            platforms = setOf(null, context.platform?.toComponentPlatform()),
        )

        val nonGlobalRecommenderDataExists = recommenderData.any { it.identifier != GLOBAL }
        val needRegeneration = (context.regenerateSyncIfEmpty == true) && !nonGlobalRecommenderDataExists
        if (needRegeneration) {
            logger.warn(
                "Layout is empty for retailer ${context.retailerTokenOptional} " +
                    "${context.localeKey} $displayPage ${context.platform} ${context.regenerateSyncIfEmpty}",
            )
            // TODO(alirezatag): we need to find a better way to do this but we need this
            //  to use the correct layout translator in recommenders for now
            layoutCalculatorContext.setIsRunningCalculator(true)
        }

        return FetchedRecommenderData(
            recommenderData = recommenderData,
            needRegeneration = needRegeneration,
        )
    }

    data class FetchedRecommenderData(
        val recommenderData: List<RecommenderData> = listOf(),
        val needRegeneration: Boolean = false,
    )

    private fun getDisplayPageKeyForSeeMore(retailerToken: Token<RETAILER>): DisplayPage {
        val event = nextOrActivePromotionalEventFetcher.getNextOrActive(
            identifier = RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken),
        ).promotionalEvent
        return event?.let {
            promotionalEventLayoutTakeover.getHomepageTakeoverDisplayPage(it, retailerToken)
        } ?: DisplayPage.HOMEPAGE
    }
}
