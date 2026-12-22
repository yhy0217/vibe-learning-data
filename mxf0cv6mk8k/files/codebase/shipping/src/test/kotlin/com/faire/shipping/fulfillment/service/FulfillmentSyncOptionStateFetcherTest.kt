package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncOptionStateFetcherTest {
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val fetcher = FulfillmentSyncOptionStateFetcher(catalogsServiceClient)

    private val optionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `fetches nothing for an empty option list`() {
        assertThat(fetcher.fetchFulfillmentStrategies(listOf())).isEmpty()
    }

    @Test
    fun `drops entries without a strategy`() {
        every { catalogsServiceClient.getProductOptionFulfillmentStrategies(any()) } returns
            GetProductOptionFulfillmentStrategiesResponse(
                fulfillmentStrategies = listOf(
                    ProductOptionFulfillmentStrategyEntry(
                        productOptionToken = optionToken.id,
                        fulfillmentStrategy = FULFILLED_BY_FAIRE,
                    ),
                    ProductOptionFulfillmentStrategyEntry(
                        productOptionToken = Token.generate<PRODUCT_OPTION>().id,
                        fulfillmentStrategy = null,
                    ),
                ),
            )

        assertThat(fetcher.fetchFulfillmentStrategies(listOf(optionToken)))
            .containsExactly(entry(optionToken, FULFILLED_BY_FAIRE))
    }
}
