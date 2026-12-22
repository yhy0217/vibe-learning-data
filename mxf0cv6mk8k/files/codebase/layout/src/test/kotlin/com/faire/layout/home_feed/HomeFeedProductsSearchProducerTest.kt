package com.faire.layout.home_feed

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.HomeFeedProductsService
import com.faire.homepage.HomeFeedProductsService.FeedCachedResultsWithSettings
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "test-request-id"

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedProductsSearchProducerTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val homeFeedProductsService = mockk<HomeFeedProductsService>()
    private val producer = HomeFeedProductsSearchProducer(homeFeedProductsService)

    @Test
    fun `produces searches with the home feed product container definition`() {
        val expected = FeedCachedResultsWithSettings(cachedResults = null, settingsToAssignOnView = listOf())
        every {
            homeFeedProductsService.searchProducts(
                retailerToken = retailerToken,
                requestId = REQUEST_ID,
                pageSize = 30,
                returnRetrievalAndRankingDebugInfo = false,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns expected

        val context = TestHomeFeedCompilerContext(retailerToken)
        context
            .setRequest(HomeFeedLayoutRequest())
            .setRequestId(REQUEST_ID)
            .setPageNumber(1)
            .setPageSize(30)

        assertThat(producer.produces(context)).isSameAs(expected)
    }

    private class TestHomeFeedCompilerContext(
        private val retailerTokenArg: Token<RETAILER>,
    ) : UnimplementedLayoutCompilerContext() {
        override val retailerTokenOptional: Token<RETAILER>?
            get() = retailerTokenArg
    }
}
