package com.faire.layout.home_feed

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.HomeFeedProductsService
import com.faire.homepage.HomeFeedProductsService.FeedCachedResultsWithSettings
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.HomeFeedLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedProductsSearchProducer @Inject constructor(
    private val homeFeedProductsService: HomeFeedProductsService,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): FeedCachedResultsWithSettings? {
        if ((context.pageNumber ?: 1) > 1) return null

        val request = context.typedRequest<HomeFeedLayoutRequest>() ?: return null
        val retailerToken = context.retailerTokenOptional ?: return null
        val requestId = context.requestId ?: return null
        val pageSize = context.pageSize ?: return null

        return homeFeedProductsService.searchProducts(
            retailerToken = retailerToken,
            requestId = requestId,
            pageSize = pageSize,
            returnRetrievalAndRankingDebugInfo = request.returnRetrievalAndRankingDebugInfo == true,
            productContainerDefinition = ComponentContainerDefinitionConverter
                .getComponentContainerDefinition(OnClickEventNames.HOME_FEED)
                ?.productContainerDefinition,
        )
    }
}
