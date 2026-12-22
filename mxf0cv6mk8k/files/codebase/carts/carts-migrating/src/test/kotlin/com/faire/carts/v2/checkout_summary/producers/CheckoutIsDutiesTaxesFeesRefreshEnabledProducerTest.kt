package com.faire.carts.v2.checkout_summary.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.ShippingEstimatePolicy
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class CheckoutIsDutiesTaxesFeesRefreshEnabledProducerTest {

    private val producer = CheckoutIsDutiesTaxesFeesRefreshEnabledProducer()

    @Test
    fun `returns false when loadStrategy is PRELOAD`() {
        assertThat(produce(loadStrategy = LoadStrategy.PRELOAD)).isFalse()
    }

    @Test
    fun `returns false when loadStrategy is LOAD_STRATEGY_UNKNOWN`() {
        assertThat(produce(loadStrategy = LoadStrategy.LOAD_STRATEGY_UNKNOWN)).isFalse()
    }

    @Test
    fun `returns false when shippingEstimatePolicy is preload-style and loadStrategy is null`() {
        assertThat(produce(shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_PRELOAD)).isFalse()
        assertThat(produce(shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_PRELOAD)).isFalse()
        assertThat(produce(shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_PRELOAD))
            .isFalse()
    }

    @Test
    fun `returns true when loadStrategy is FULL regardless of shippingEstimatePolicy`() {
        assertThat(
            produce(
                shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_PRELOAD,
                loadStrategy = LoadStrategy.FULL,
            ),
        ).isTrue()
    }

    @Test
    fun `returns true when loadStrategy is FULL`() {
        assertThat(produce(loadStrategy = LoadStrategy.FULL)).isTrue()
    }

    @Test
    fun `returns true when shippingEstimatePolicy is a full load policy and loadStrategy is null`() {
        assertThat(produce(shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY)).isTrue()
        assertThat(produce(shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL)).isTrue()
        assertThat(produce(shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FREE_SHIPPING_ONLY))
            .isTrue()
        assertThat(produce(shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL)).isTrue()
    }

    @Test
    fun `returns false when both loadStrategy and shippingEstimatePolicy are null`() {
        assertThat(produce()).isFalse()
    }

    private fun produce(
        shippingEstimatePolicy: ShippingEstimatePolicy? = null,
        loadStrategy: LoadStrategy? = null,
    ): Boolean {
        return producer.produce(
            loadStrategy = loadStrategy,
            requestShippingEstimatePolicy = shippingEstimatePolicy,
        )
    }
}
