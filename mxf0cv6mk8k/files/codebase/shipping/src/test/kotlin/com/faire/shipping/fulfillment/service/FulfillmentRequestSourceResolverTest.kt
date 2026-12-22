package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val INVALID_TOKEN = "invalid_token"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentRequestSourceResolverTest {
    private val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
    private val otherFulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
    private val brandOrderToken = Token.generate<BRAND_ORDER>()

    @Test
    fun `is batched fulfillment order only when source equals this FO token`() {
        assertThat(FulfillmentRequestSourceResolver.isBatchedFulfillmentOrder(fulfillmentOrderToken.id, fulfillmentOrderToken)).isTrue()
        assertThat(FulfillmentRequestSourceResolver.isBatchedFulfillmentOrder(otherFulfillmentOrderToken.id, fulfillmentOrderToken))
            .isFalse()
        assertThat(FulfillmentRequestSourceResolver.isBatchedFulfillmentOrder(brandOrderToken.id, fulfillmentOrderToken)).isFalse()
        assertThat(FulfillmentRequestSourceResolver.isBatchedFulfillmentOrder(null, fulfillmentOrderToken)).isFalse()
        assertThat(FulfillmentRequestSourceResolver.isBatchedFulfillmentOrder(INVALID_TOKEN, fulfillmentOrderToken)).isFalse()
    }

    @Test
    fun `is fulfillment order reference for any fo token including a different FO`() {
        assertThat(FulfillmentRequestSourceResolver.isFulfillmentOrderReference(fulfillmentOrderToken.id)).isTrue()
        assertThat(FulfillmentRequestSourceResolver.isFulfillmentOrderReference(otherFulfillmentOrderToken.id)).isTrue()
        assertThat(FulfillmentRequestSourceResolver.isFulfillmentOrderReference(brandOrderToken.id)).isFalse()
        assertThat(FulfillmentRequestSourceResolver.isFulfillmentOrderReference(null)).isFalse()
        assertThat(FulfillmentRequestSourceResolver.isFulfillmentOrderReference(INVALID_TOKEN)).isFalse()
    }

    @Test
    fun `is brand order reference only for brand order tokens`() {
        assertThat(FulfillmentRequestSourceResolver.isBrandOrderReference(brandOrderToken.id)).isTrue()
        assertThat(FulfillmentRequestSourceResolver.isBrandOrderReference(fulfillmentOrderToken.id)).isFalse()
        assertThat(FulfillmentRequestSourceResolver.isBrandOrderReference(null)).isFalse()
        assertThat(FulfillmentRequestSourceResolver.isBrandOrderReference(INVALID_TOKEN)).isFalse()
    }
}
