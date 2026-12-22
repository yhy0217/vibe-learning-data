package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CriticalRestocksThresholds
import com.faire.proto.layout.CriticalRestocksConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksThresholdsTest {
    @Test
    fun `from an empty config keeps the in-place carousel defaults`() {
        val thresholds = CriticalRestocksThresholds.from(CriticalRestocksConfig())

        assertThat(thresholds).isEqualTo(CriticalRestocksThresholds())
        with(thresholds) {
            assertThat(renderGate).isEqualTo(6)
            assertThat(minBrands).isEqualTo(2)
            assertThat(cap).isEqualTo(30)
            assertThat(recencyMonths).isEqualTo(12)
            assertThat(recentOrderExclusionHours).isEqualTo(168)
            assertThat(brandDueFloor).isEqualTo(0.04)
            assertThat(perBrandCap).isEqualTo(2)
            assertThat(firstNWindow).isEqualTo(6)
            assertThat(dlv2ScoreCacheTtlMinutes).isEqualTo(0)
        }
    }

    @Test
    fun `from and toConfig round-trip relaunch fields`() {
        val thresholds = CriticalRestocksThresholds(
            renderGate = 8,
            minBrands = 3,
            recentOrderExclusionHours = 72,
            brandDueFloor = 0.1,
            perBrandCap = 1,
            firstNWindow = 8,
            dlv2ScoreCacheTtlMinutes = 720,
        )

        assertThat(CriticalRestocksThresholds.from(thresholds.toConfig())).isEqualTo(thresholds)
    }

    @Test
    fun `the render gate passes at the configured tile count`() {
        val thresholds = CriticalRestocksThresholds()

        assertThat(thresholds.meetsRenderGate(5)).isFalse()
        assertThat(thresholds.meetsRenderGate(6)).isTrue()
    }

    @Test
    fun `the brand minimum passes at the configured brand count`() {
        val thresholds = CriticalRestocksThresholds()

        assertThat(thresholds.meetsMinBrands(1)).isFalse()
        assertThat(thresholds.meetsMinBrands(2)).isTrue()
    }
}
