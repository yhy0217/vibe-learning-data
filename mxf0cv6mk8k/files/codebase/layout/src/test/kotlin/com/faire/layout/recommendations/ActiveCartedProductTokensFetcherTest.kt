package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProductData
import com.faire.proto.rfc3339.Timestamp
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class ActiveCartedProductTokensFetcherTest {
    private val streamingFeatureStore = mockk<StreamingFeatureStore>()
    private val fetcher = ActiveCartedProductTokensFetcher(streamingFeatureStore)
    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `returns only non-checked-out carted product tokens`() {
        val activeProductToken = Token.generate<PRODUCT>()
        val checkedOutProductToken = Token.generate<PRODUCT>()
        stubCartedProducts(
            cartedProduct(activeProductToken),
            cartedProduct(checkedOutProductToken, isCheckedOut = true),
        )

        assertThat(fetcher.getNonCheckedOutProductTokens(retailerToken))
            .containsExactly(activeProductToken)
    }

    @Test
    fun `orders non-checked-out product tokens most recently carted first without duplicates`() {
        val olderProductToken = Token.generate<PRODUCT>()
        val newerProductToken = Token.generate<PRODUCT>()
        stubCartedProducts(
            cartedProduct(olderProductToken, cartedAtSeconds = 100),
            cartedProduct(newerProductToken, cartedAtSeconds = 200),
            cartedProduct(olderProductToken, cartedAtSeconds = 50),
        )

        assertThat(fetcher.getNonCheckedOutProductTokens(retailerToken))
            .containsExactly(newerProductToken, olderProductToken)
    }

    @Test
    fun `returns no tokens when carted products are missing`() {
        every {
            streamingFeatureStore.getNonFeature(
                nonFeatureType = NonFeatureTypes.CartedProducts,
                identifier = retailerToken.id,
            )
        } returns null

        assertThat(fetcher.getNonCheckedOutProductTokens(retailerToken)).isEmpty()
    }

    private fun stubCartedProducts(vararg cartedProducts: StreamingCartedProduct) {
        every {
            streamingFeatureStore.getNonFeature(
                nonFeatureType = NonFeatureTypes.CartedProducts,
                identifier = retailerToken.id,
            )
        } returns StreamingCartedProductData(cartedProducts = cartedProducts.toList())
    }

    private fun cartedProduct(
        productToken: Token<PRODUCT>,
        isCheckedOut: Boolean = false,
        cartedAtSeconds: Long? = null,
    ): StreamingCartedProduct = StreamingCartedProduct(
        product = ProductForStreamingCartedProduct(
            productToken = productToken.id,
            isCheckedOut = isCheckedOut,
        ),
        timestamp = cartedAtSeconds?.let { Timestamp(seconds = it) },
    )
}
