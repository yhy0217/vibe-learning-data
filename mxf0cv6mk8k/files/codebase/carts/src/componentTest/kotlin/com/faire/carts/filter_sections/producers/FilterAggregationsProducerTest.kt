package com.faire.carts.filter_sections.producers

import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.carts.filter_sections.aggregations.AggregationResult
import com.faire.carts.filter_sections.aggregations.CartAggregator
import com.faire.carts.filter_sections.producers.CachedFilterSectionsProducer.CachedFilterSectionsResult
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class FilterAggregationsProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {}

    @Inject
    private lateinit var filterAggregationsProducer: FilterAggregationsProducer

    @Test
    fun `produces returns aggregation results when shouldComputeAggregations is true`() {
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(maxResults = 1)
        val fakeAggregator = FakeCartAggregator()
        val cachedResult = CachedFilterSectionsResult(listOf(), shouldComputeAggregations = true)

        assertThat(
            filterAggregationsProducer.produces(
                cachedResult = cachedResult,
                cartAggregators = setOf(fakeAggregator),
                request = validatedGetCartRequest,
            ),
        ).containsExactly("${validatedGetCartRequest.retailerToken}${validatedGetCartRequest.cartToken}" to 1L)
    }

    @Test
    fun `produces empty results when shouldComputeAggregations is false`() {
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(maxResults = 1)
        val fakeAggregator = FakeCartAggregator()
        val cachedResult = CachedFilterSectionsResult(listOf(), shouldComputeAggregations = false)

        assertThat(
            filterAggregationsProducer.produces(
                cachedResult = cachedResult,
                cartAggregators = setOf(fakeAggregator),
                request = validatedGetCartRequest,
            ),
        ).isEmpty()
    }

    private class FakeCartAggregator : CartAggregator {
        override fun computeAggregations(
            retailerToken: Token<TokenType.RETAILER>,
            cartToken: Token<TokenType.CART>,
        ): FakeAggregationResult {
            return FakeAggregationResult(retailerToken, cartToken)
        }
    }

    private data class FakeAggregationResult(
        val retailerToken: Token<TokenType.RETAILER>,
        val cartToken: Token<TokenType.CART>,
    ) : AggregationResult {
        override val resultCountsByOptionKey: Map<String, Long> = mapOf(
            "$retailerToken$cartToken" to 1L,
        )
    }
}
