package com.faire.layout.retailer_assistant

import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider
import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutProduct
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductBiSignalsProducerTest {
    @Test
    fun `returns empty without calling the provider when there are no visible products`() {
        var providerCalls = 0
        val provider = mockk<ProductBISignalsDynamoBackedDataProvider>()
        every { provider.get(any()) } answers {
            providerCalls++
            mapOf()
        }
        val producer = RetailerAssistantProductBiSignalsProducer(provider)

        val result = producer.produces(pageProductsByToken = mapOf())

        assertThat(result).isEmpty()
        assertThat(providerCalls).isEqualTo(0)
    }

    @Test
    fun `fetches BI signals in chunks up to the DynamoDB batch operation limit`() {
        val tokens = List(FaireDynamoDBClient.MAX_BATCH_OPERATION_LIMIT + 1) { Token.generate<PRODUCT>() }
        val requestedChunkSizes = mutableListOf<Int>()
        val trendingEntry = ProductBISignalsEntry(
            isTrending = true,
            bestsellerStoreGroups = listOf("gift_store"),
        )
        val provider = mockk<ProductBISignalsDynamoBackedDataProvider>()
        every { provider.get(any()) } answers {
            val keys = firstArg<Collection<Token<PRODUCT>>>()
            requestedChunkSizes.add(keys.size)
            keys.associateWith { token ->
                if (token == tokens.first()) trendingEntry else ProductBISignalsEntry()
            }
        }
        val producer = RetailerAssistantProductBiSignalsProducer(provider)
        val pageProductsByToken = tokens.associateWith { token ->
            RetailerAssistantPageProduct(product = LayoutProduct(token = token.id), options = listOf())
        }

        val result = producer.produces(pageProductsByToken = pageProductsByToken)

        assertThat(requestedChunkSizes).containsExactly(FaireDynamoDBClient.MAX_BATCH_OPERATION_LIMIT, 1)
        assertThat(result).hasSize(tokens.size)
        assertThat(result[tokens.first()]).isEqualTo(trendingEntry)
        assertThat(result[tokens.last()]).isEqualTo(ProductBISignalsEntry())
    }
}
