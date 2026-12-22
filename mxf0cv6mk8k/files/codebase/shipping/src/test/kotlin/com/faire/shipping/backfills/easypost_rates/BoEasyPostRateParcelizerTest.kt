package com.faire.shipping.backfills.easypost_rates

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class BoEasyPostRateParcelizerTest {
    @Test
    fun `creates identical cube parcels using model guardrails`() {
        val parcels = BoEasyPostRateParcelizer.toParcels(
            weightPredictionLb = 0.1,
            volumePredictionCubicInches = 16.0,
            numberOfParcelsPrediction = 1.6,
        )

        assertThat(parcels).hasSize(2)
        assertThat(parcels.map { it.weight!!.weightValue }).containsOnly(0.125)
        assertThat(parcels.first().dimension!!.length).isCloseTo(4.160167646103808, within(1e-12))
        assertThat(parcels.map { it.dimension!!.length }.distinct()).hasSize(1)
        assertThat(parcels.map { it.dimension!!.width }.distinct()).hasSize(1)
        assertThat(parcels.map { it.dimension!!.height }.distinct()).hasSize(1)
    }

    @Test
    fun `caps each parcel weight at EasyPost maximum`() {
        val parcels = BoEasyPostRateParcelizer.toParcels(
            weightPredictionLb = 400.0,
            volumePredictionCubicInches = 1_000.0,
            numberOfParcelsPrediction = 2.0,
        )

        assertThat(parcels.map { it.weight!!.weightValue }).containsOnly(149.99)
    }
}
