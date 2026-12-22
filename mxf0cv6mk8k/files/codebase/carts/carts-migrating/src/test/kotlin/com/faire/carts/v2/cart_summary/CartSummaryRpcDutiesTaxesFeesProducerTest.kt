package com.faire.carts.v2.cart_summary

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProtoOrderResult
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class CartSummaryRpcDutiesTaxesFeesProducerTest {
    @Test
    fun `throws when the RPC returns no duties block`() {
        assertThatThrownBy { CartSummaryRpcDutiesTaxesFeesProducer().produce(ProtoOrderResult()) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }
}
