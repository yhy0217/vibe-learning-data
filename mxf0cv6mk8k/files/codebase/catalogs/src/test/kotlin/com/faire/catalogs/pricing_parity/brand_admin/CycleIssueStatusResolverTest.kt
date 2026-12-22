package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.brand_admin.service.CycleIssueStatusResolver
import com.faire.catalogs.pricing_parity.brand_admin.service.ResolvedCycleIssueStatus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.admin.CycleIssueStatusEnum.CycleIssueStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class CycleIssueStatusResolverTest {
    @Test
    fun `MSRP statuses map to the tab's statuses and only pending or appealed issues are open`() {
        val expected = mapOf(
            ProductUniverseProductOptionPriceStatus.PENDING to open(CycleIssueStatus.ACTION_REQUIRED),
            ProductUniverseProductOptionPriceStatus.APPEALED to open(CycleIssueStatus.APPEALED),
            ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED to closed(CycleIssueStatus.IN_REVIEW),
            ProductUniverseProductOptionPriceStatus.RESOLVED to closed(CycleIssueStatus.RESOLVED),
            ProductUniverseProductOptionPriceStatus.REJECTED to closed(CycleIssueStatus.DISMISSED),
            ProductUniverseProductOptionPriceStatus.INVALID to closed(CycleIssueStatus.DISMISSED),
            ProductUniverseProductOptionPriceStatus.STALE to closed(CycleIssueStatus.STALE),
        )

        assertThat(ProductUniverseProductOptionPriceStatus.entries.associateWith(CycleIssueStatusResolver::forMsrp))
            .isEqualTo(expected)
    }

    @Test
    fun `WSP violations are open until resolved`() {
        assertThat(CycleIssueStatusResolver.forWsp(ViolationState.NEEDS_REVIEW, null))
            .isEqualTo(open(CycleIssueStatus.ACTION_REQUIRED))
        assertThat(CycleIssueStatusResolver.forWsp(ViolationState.IN_REVIEW, null))
            .isEqualTo(open(CycleIssueStatus.IN_REVIEW))
        assertThat(CycleIssueStatusResolver.forWsp(ViolationState.DELISTED, null))
            .isEqualTo(open(CycleIssueStatus.DELISTED))
        assertThat(CycleIssueStatusResolver.forWsp(ViolationState.RESOLVED, ResolutionType.PRICES_FIXED))
            .isEqualTo(closed(CycleIssueStatus.RESOLVED))
    }

    @Test
    fun `a WSP violation resolved by an approved appeal is closed`() {
        assertThat(CycleIssueStatusResolver.forWsp(ViolationState.RESOLVED, ResolutionType.APPEALED))
            .isEqualTo(closed(CycleIssueStatus.RESOLVED))
    }

    private fun open(status: CycleIssueStatus): ResolvedCycleIssueStatus =
        ResolvedCycleIssueStatus(status, isOpen = true)

    private fun closed(status: CycleIssueStatus): ResolvedCycleIssueStatus =
        ResolvedCycleIssueStatus(status, isOpen = false)
}
