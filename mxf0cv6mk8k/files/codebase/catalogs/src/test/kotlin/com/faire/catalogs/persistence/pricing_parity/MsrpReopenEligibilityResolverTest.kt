package com.faire.catalogs.persistence.pricing_parity
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MsrpReopenEligibilityResolver.isEligibleForReopen
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val NOW = DateTime.parse("2026-09-08T12:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReopenEligibilityResolverTest {

    @Test
    fun `reopens a resolved egregious issue inside the enforcement window`() {
        assertThat(isEligible()).isTrue()
    }

    @Test
    fun `does not reopen once the enforcement deadline has passed`() {
        assertThat(isEligible(deadline = NOW.minusDays(1))).isFalse()
    }

    @Test
    fun `does not reopen on the deadline itself`() {
        assertThat(isEligible(deadline = NOW)).isFalse()
    }

    @Test
    fun `reopens with a second to spare before the deadline`() {
        assertThat(isEligible(deadline = NOW.plusSeconds(1))).isTrue()
    }

    @Test
    fun `does not reopen an issue the brand was never notified about`() {
        assertThat(isEligible(deadline = null)).isFalse()
    }

    @Test
    fun `does not reopen a non-egregious issue`() {
        assertThat(isEligible(isEgregious = false)).isFalse()
        assertThat(isEligible(isEgregious = null)).isFalse()
    }

    @Test
    fun `reopens from RESOLVED and no other status`() {
        for (status in ProductUniverseProductOptionPriceStatus.entries) {
            assertThat(isEligible(status = status))
                .describedAs("status %s", status)
                .isEqualTo(status == ProductUniverseProductOptionPriceStatus.RESOLVED)
        }
    }

    private fun isEligible(
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.RESOLVED,
        isEgregious: Boolean? = true,
        deadline: DateTime? = NOW.plusDays(13),
    ): Boolean = isEligibleForReopen(
        status = status,
        isEgregious = isEgregious,
        deadline = deadline,
        now = NOW,
    )
}
