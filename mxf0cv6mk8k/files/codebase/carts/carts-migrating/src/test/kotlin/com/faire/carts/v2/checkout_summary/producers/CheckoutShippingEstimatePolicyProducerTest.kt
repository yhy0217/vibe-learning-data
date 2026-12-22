package com.faire.carts.v2.checkout_summary.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY
import com.faire.proto.data.ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL
import com.faire.proto.data.ShippingEstimatePolicy.EASYPOST_GUARANTEED_PRELOAD
import com.faire.proto.data.ShippingEstimatePolicy.EASYPOST_PRELOAD
import com.faire.proto.data.ShippingEstimatePolicy.ESTIMATE_ONLY
import com.faire.proto.data.ShippingEstimatePolicy.GUARANTEED_FULL
import com.faire.proto.data.ShippingEstimatePolicy.GUARANTEED_PRELOAD
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutShippingEstimatePolicyProducerTest {

    private val producer = CheckoutShippingEstimatePolicyProducer()

    @Test
    fun `returns ESTIMATE_ONLY request policy when explicitly set - backwards compatibility`() {
        val result = producer.produce(
            requestShippingEstimatePolicy = ESTIMATE_ONLY,
            loadStrategy = LoadStrategy.PRELOAD,
        )

        assertThat(result).isEqualTo(ESTIMATE_ONLY)
    }

    @Test
    fun `returns EASYPOST_GUARANTEED_PRELOAD when LoadStrategy=PRELOAD`() {
        val result = producer.produce(
            requestShippingEstimatePolicy = null,
            loadStrategy = LoadStrategy.PRELOAD,
        )

        assertThat(result).isEqualTo(EASYPOST_GUARANTEED_PRELOAD)
    }

    @Test
    fun `returns EASYPOST_GUARANTEED_FULL when LoadStrategy=FULL`() {
        val result = producer.produce(
            requestShippingEstimatePolicy = null,
            loadStrategy = LoadStrategy.FULL,
        )

        assertThat(result).isEqualTo(EASYPOST_GUARANTEED_FULL)
    }

    @Test
    fun `returns EASYPOST_GUARANTEED_FULL when no loadStrategy and no shippingEstimatePolicy`() {
        // No client hints → no refinement contract, so default to the synchronous FULL policy.
        val result = producer.produce(
            requestShippingEstimatePolicy = null,
            loadStrategy = null,
        )

        assertThat(result).isEqualTo(EASYPOST_GUARANTEED_FULL)
    }

    @Test
    fun `maps requestShippingEstimatePolicy= to EASYPOST_GUARANTEED_PRELOAD`() {
        val result = producer.produce(
            requestShippingEstimatePolicy = GUARANTEED_PRELOAD,
            loadStrategy = null,
        )

        assertThat(result).isEqualTo(EASYPOST_GUARANTEED_PRELOAD)
    }

    @Test
    fun `maps EASYPOST_PRELOAD to EASYPOST_GUARANTEED_PRELOAD`() {
        val result = producer.produce(
            requestShippingEstimatePolicy = EASYPOST_PRELOAD,
            loadStrategy = null,
        )

        assertThat(result).isEqualTo(EASYPOST_GUARANTEED_PRELOAD)
    }

    @Test
    fun `maps requestShippingEstimatePolicy=GUARANTEED_FULL to EASYPOST_GUARANTEED_FULL`() {
        val result = producer.produce(
            requestShippingEstimatePolicy = GUARANTEED_FULL,
            loadStrategy = null,
        )

        assertThat(result).isEqualTo(EASYPOST_GUARANTEED_FULL)
    }

    @Test
    fun `maps requestShippingEstimatePolicy=EASYPOST_ESTIMATES_ONLY to EASYPOST_GUARANTEED_FULL`() {
        val result = producer.produce(
            requestShippingEstimatePolicy = EASYPOST_ESTIMATES_ONLY,
            loadStrategy = null,
        )

        assertThat(result).isEqualTo(EASYPOST_GUARANTEED_FULL)
    }
}
