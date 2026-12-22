package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.NO_SCORES
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.REQUEST
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProductData
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCartProductsProducerTest {
    private val streamingFeatureStore = mockk<StreamingFeatureStore>()
    private val producer = CriticalRestocksCartProductsProducer(streamingFeatureStore)

    @Test
    fun `only carted products still in the cart are returned`() {
        val active = Token.generate<PRODUCT>()
        val unknownQuantity = Token.generate<PRODUCT>()
        val checkedOut = Token.generate<PRODUCT>()
        val removed = Token.generate<PRODUCT>()
        givenCartedProducts(
            carted(active, quantity = 2L),
            carted(unknownQuantity, quantity = null),
            carted(checkedOut, quantity = 1L, isCheckedOut = true),
            carted(removed, quantity = 0L),
        )

        val result = producer.produces(scored())

        assertThat(result.productTokens).containsExactlyInAnyOrder(active, unknownQuantity)
    }

    @Test
    fun `a retailer with no carted products data returns nothing`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, REQUEST.retailerToken.id)
        } returns null

        assertThat(producer.produces(scored())).isEqualTo(CriticalRestocksCartProducts.NONE)
    }

    @Test
    fun `a failed or stopped due-score gate reads nothing`() {
        val stopped = Result.success(CriticalRestocksDueScoreGateResult.Suppressed(NO_SCORES))
        val failed = Result.failure<CriticalRestocksDueScoreGateResult>(IllegalStateException("dynamo"))

        assertThat(producer.produces(stopped)).isEqualTo(CriticalRestocksCartProducts.NONE)
        assertThat(producer.produces(failed)).isEqualTo(CriticalRestocksCartProducts.NONE)
        verify(exactly = 0) { streamingFeatureStore.getNonFeature(any<NonFeatureTypes<*>>(), any<String>()) }
    }

    private fun givenCartedProducts(vararg cartedProducts: StreamingCartedProduct) {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, REQUEST.retailerToken.id)
        } returns StreamingCartedProductData(cartedProducts = cartedProducts.toList())
    }

    private fun carted(
        productToken: Token<PRODUCT>,
        quantity: Long?,
        isCheckedOut: Boolean = false,
    ): StreamingCartedProduct = StreamingCartedProduct(
        product = ProductForStreamingCartedProduct(
            productToken = productToken.id,
            isCheckedOut = isCheckedOut,
            quantity = quantity,
        ),
    )

    private fun scored(): Result<CriticalRestocksDueScoreGateResult> = Result.success(
        CriticalRestocksDueScoreGateResult.Passed(
            request = REQUEST,
            thresholds = THRESHOLDS,
            computedAt = NOW.minusHours(6),
            candidateScores = mapOf(),
            candidateBrands = mapOf(),
        ),
    )
}
