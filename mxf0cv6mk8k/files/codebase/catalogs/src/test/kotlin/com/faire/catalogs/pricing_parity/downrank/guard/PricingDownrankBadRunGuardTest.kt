package com.faire.catalogs.pricing_parity.downrank.guard

import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankBadRunGuardTrippedMetric.Reason
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankBadRunGuard
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankBadRunGuardConfig
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankBadRunGuardEvaluation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingDownrankBadRunGuardTest {
    private val defaultConfig = PricingDownrankBadRunGuardConfig(
        maxChangedProducts = 500L,
        maxChangePercent = 50L,
        minBaselineForPercentGuard = 20L,
        maxInitialActiveProducts = 2500L,
    )

    @Test
    fun `allows steady-state delta within both absolute count and percentage limits`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 1000,
            nextActiveCount = 1000,
            addedCount = 250,
            removedCount = 250,
            config = defaultConfig,
        )

        assertThat(evaluation).isEqualTo(PricingDownrankBadRunGuardEvaluation.Allowed)
    }

    @Test
    fun `trips when steady-state changed count exceeds maxChangedProducts only`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 2000,
            nextActiveCount = 2501,
            addedCount = 501,
            removedCount = 0,
            config = defaultConfig,
        )

        assertThat(evaluation).isInstanceOf(PricingDownrankBadRunGuardEvaluation.Tripped::class.java)
        val tripped = evaluation as PricingDownrankBadRunGuardEvaluation.Tripped
        assertThat(tripped.reason).isEqualTo(Reason.EXCEEDED_MAX_CHANGED_PRODUCTS)
        assertThat(tripped.changedCount).isEqualTo(501)
    }

    @Test
    fun `trips when steady-state percentage exceeds maxChangePercent only`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 100,
            nextActiveCount = 151,
            addedCount = 51,
            removedCount = 0,
            config = defaultConfig,
        )

        assertThat(evaluation).isInstanceOf(PricingDownrankBadRunGuardEvaluation.Tripped::class.java)
        val tripped = evaluation as PricingDownrankBadRunGuardEvaluation.Tripped
        assertThat(tripped.reason).isEqualTo(Reason.EXCEEDED_MAX_CHANGE_PERCENT)
        assertThat(tripped.changePercent).isEqualTo(51.0)
    }

    @Test
    fun `trips with EXCEEDED_BOTH when steady-state exceeds both count and percentage limits`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 800,
            nextActiveCount = 0,
            addedCount = 0,
            removedCount = 800,
            config = defaultConfig,
        )

        assertThat(evaluation).isInstanceOf(PricingDownrankBadRunGuardEvaluation.Tripped::class.java)
        val tripped = evaluation as PricingDownrankBadRunGuardEvaluation.Tripped
        assertThat(tripped.reason).isEqualTo(Reason.EXCEEDED_BOTH)
    }

    @Test
    fun `blocks sudden full wipeout of steady-state rows above min baseline`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 25,
            nextActiveCount = 0,
            addedCount = 0,
            removedCount = 25,
            config = defaultConfig,
        )

        assertThat(evaluation).isInstanceOf(PricingDownrankBadRunGuardEvaluation.Tripped::class.java)
        val tripped = evaluation as PricingDownrankBadRunGuardEvaluation.Tripped
        assertThat(tripped.reason).isEqualTo(Reason.EXCEEDED_MAX_CHANGE_PERCENT)
    }

    @Test
    fun `empty initial state does not permanently trip steady-state delta guard during normal bootstrap`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 0,
            nextActiveCount = 900,
            addedCount = 900,
            removedCount = 0,
            config = defaultConfig,
        )

        assertThat(evaluation).isEqualTo(PricingDownrankBadRunGuardEvaluation.Allowed)
    }

    @Test
    fun `empty initial state trips initial active cap on runaway first run`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 0,
            nextActiveCount = 2501,
            addedCount = 2501,
            removedCount = 0,
            config = defaultConfig,
        )

        assertThat(evaluation).isInstanceOf(PricingDownrankBadRunGuardEvaluation.Tripped::class.java)
        val tripped = evaluation as PricingDownrankBadRunGuardEvaluation.Tripped
        assertThat(tripped.reason).isEqualTo(Reason.EXCEEDED_MAX_INITIAL_ACTIVE_PRODUCTS)
        assertThat(tripped.changePercent).isNull()
    }

    @Test
    fun `empty initial state with zero eligible products is allowed without clearing active rows`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 0,
            nextActiveCount = 0,
            addedCount = 0,
            removedCount = 0,
            config = defaultConfig,
        )

        assertThat(evaluation).isEqualTo(PricingDownrankBadRunGuardEvaluation.Allowed)
    }

    @Test
    fun `empty initial state defensively trips if removals are somehow present`() {
        val evaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 0,
            nextActiveCount = 0,
            addedCount = 0,
            removedCount = 1,
            config = defaultConfig,
        )

        assertThat(evaluation).isInstanceOf(PricingDownrankBadRunGuardEvaluation.Tripped::class.java)
        val tripped = evaluation as PricingDownrankBadRunGuardEvaluation.Tripped
        assertThat(tripped.reason).isEqualTo(Reason.EXCEEDED_MAX_CHANGE_PERCENT)
    }

    @Test
    fun `small baseline below minBaselineForPercentGuard skips percentage guard but enforces count limit`() {
        val smallCountConfig = defaultConfig.copy(maxChangedProducts = 10L)

        val allowed = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 5,
            nextActiveCount = 15,
            addedCount = 10,
            removedCount = 0,
            config = smallCountConfig,
        )
        assertThat(allowed).isEqualTo(PricingDownrankBadRunGuardEvaluation.Allowed)

        val tripped = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = 5,
            nextActiveCount = 16,
            addedCount = 11,
            removedCount = 0,
            config = smallCountConfig,
        )
        assertThat(tripped).isInstanceOf(PricingDownrankBadRunGuardEvaluation.Tripped::class.java)
        assertThat((tripped as PricingDownrankBadRunGuardEvaluation.Tripped).reason)
            .isEqualTo(Reason.EXCEEDED_MAX_CHANGED_PRODUCTS)
    }
}
