package com.faire.carts.v2.checkout_summary.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProtoInsiderCheckoutData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class CheckoutSummaryRpcIsFirstTimeInsiderSelectedProducerTest {
    private val producer = CheckoutSummaryRpcIsFirstTimeInsiderSelectedProducer()

    @Test
    fun `returns the RPC's first time Insider selected flag`() {
        assertThat(producer.produce(ProtoInsiderCheckoutData(isFirstTimeInsiderSelected = true))).isTrue()
    }

    @Test
    fun `defaults to not first time when the RPC leaves the flag unset`() {
        assertThat(producer.produce(ProtoInsiderCheckoutData())).isFalse()
    }
}
