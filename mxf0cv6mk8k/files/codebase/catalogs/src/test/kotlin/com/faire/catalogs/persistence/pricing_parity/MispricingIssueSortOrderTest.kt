package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MispricingIssueSortOrder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingIssueSortOrderTest {

    @Test
    fun `priority orders status buckets pending, appealed, resolved, rejected`() {
        val egregiousByBucketOrder = listOf(
            ProductUniverseProductOptionPriceStatus.PENDING,
            ProductUniverseProductOptionPriceStatus.APPEALED,
            ProductUniverseProductOptionPriceStatus.RESOLVED,
            ProductUniverseProductOptionPriceStatus.REJECTED,
        ).map { MispricingIssueSortOrder.priority(it, isEgregious = true) }

        assertThat(egregiousByBucketOrder).isEqualTo(listOf(0, 2, 4, 6))
    }

    @Test
    fun `priority sorts egregious before non-egregious within the same status`() {
        ProductUniverseProductOptionPriceStatus.entries.forEach { status ->
            val egregious = MispricingIssueSortOrder.priority(status, isEgregious = true)
            val nonEgregious = MispricingIssueSortOrder.priority(status, isEgregious = false)
            assertThat(egregious).isLessThanOrEqualTo(nonEgregious)
        }
    }

    @Test
    fun `priority treats null isEgregious as non-egregious`() {
        assertThat(MispricingIssueSortOrder.priority(ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = null))
            .isEqualTo(
                MispricingIssueSortOrder.priority(
                    ProductUniverseProductOptionPriceStatus.PENDING,
                    isEgregious = false,
                ),
            )
    }

    @Test
    fun `egregious resolved sorts after non-egregious pending`() {
        val egregiousResolved =
            MispricingIssueSortOrder.priority(ProductUniverseProductOptionPriceStatus.RESOLVED, isEgregious = true)
        val nonEgregiousPending =
            MispricingIssueSortOrder.priority(ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = false)

        assertThat(egregiousResolved).isGreaterThan(nonEgregiousPending)
    }

    @Test
    fun `non-brand-facing statuses sort last`() {
        val lastKnownPriority =
            MispricingIssueSortOrder.priority(ProductUniverseProductOptionPriceStatus.REJECTED, isEgregious = false)

        listOf(
            ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            ProductUniverseProductOptionPriceStatus.INVALID,
        ).forEach { status ->
            assertThat(MispricingIssueSortOrder.priority(status, isEgregious = true))
                .isGreaterThan(lastKnownPriority)
            assertThat(MispricingIssueSortOrder.priority(status, isEgregious = false))
                .isGreaterThan(lastKnownPriority)
        }
    }

    @Test
    fun `SQL priority case is null-safe for is_egregious and covers known statuses`() {
        val sql = MispricingIssueSortOrder.SQL_PRIORITY_CASE

        assertThat(sql).startsWith("CASE")
        assertThat(sql).endsWith("END")
        assertThat(sql).contains("WHEN status = 'PENDING' AND is_egregious = true THEN 0")
        assertThat(sql).contains("WHEN status = 'PENDING' THEN 1")
        assertThat(sql).contains("WHEN status = 'REJECTED' AND is_egregious = true THEN 6")
        assertThat(sql).contains("WHEN status = 'REJECTED' THEN 7")
        assertThat(sql).contains("ELSE 8 END")
    }
}
