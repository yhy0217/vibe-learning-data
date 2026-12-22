package com.faire.direct

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.direct.FaireDirectFirstOrderIncentiveResolver.resolve
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_DIRECT)
internal class FaireDirectFirstOrderIncentiveResolverTest {
    private val now = DateTime("2026-07-30T12:00:00Z")
    private val past = now.minusDays(1)
    private val future = now.plusDays(1)

    @Test
    fun `resolves the percentage and the cap in the retailer currency`() {
        val incentive = resolveIncentive(amountBps = 1500L, maxAmountCents = 250_00L)!!

        with(incentive) {
            assertThat(amountBps).isEqualTo(1500L)
            assertThat(maxPercentageDiscountAmount).isEqualTo(moneyOf(250_00, USD))
        }
    }

    @Test
    fun `labels the cap with the retailer currency rather than converting it`() {
        val incentive = resolveIncentive(amountBps = 1500L, maxAmountCents = 250_00L, retailerCurrency = CAD)!!

        assertThat(incentive.maxPercentageDiscountAmount).isEqualTo(moneyOf(250_00, CAD))
    }

    @Test
    fun `resolves an uncapped incentive when the row has no max amount`() {
        val incentive = resolveIncentive(amountBps = 1500L, maxAmountCents = null)!!

        with(incentive) {
            assertThat(amountBps).isEqualTo(1500L)
            assertThat(maxPercentageDiscountAmount).isNull()
        }
    }

    @Test
    fun `returns null for a fixed-amount discount`() {
        assertThat(resolveIncentive(amountBps = 0L)).isNull()
    }

    @Test
    fun `returns null for a negative percentage`() {
        assertThat(resolveIncentive(amountBps = -100L)).isNull()
    }

    @Test
    fun `does not consult the brand discounts replica for a fixed-amount discount`() {
        var consulted = false

        resolve(
            amountBps = 0L,
            maxAmountCents = 250_00L,
            expiresAt = null,
            claimedAt = null,
            freeShippingUntil = null,
            retailerCurrency = USD,
            now = now,
        ) {
            consulted = true
            false
        }

        assertThat(consulted).isFalse()
    }

    @Test
    fun `resolves when the discount has no expiry`() {
        assertThat(resolveIncentive(amountBps = 1500L, expiresAt = null)).isNotNull()
    }

    @Test
    fun `resolves when the discount expires in the future`() {
        assertThat(resolveIncentive(amountBps = 1500L, expiresAt = future)).isNotNull()
    }

    @Test
    fun `returns null when the discount has expired and was never claimed`() {
        assertThat(resolveIncentive(amountBps = 1500L, expiresAt = past, claimedAt = null)).isNull()
    }

    @Test
    fun `returns null when the discount has expired and was claimed`() {
        assertThat(resolveIncentive(amountBps = 1500L, expiresAt = past, claimedAt = past)).isNull()
    }

    @Test
    fun `treats an expiry exactly at now as expired`() {
        assertThat(resolveIncentive(amountBps = 1500L, expiresAt = now, claimedAt = now)).isNull()
    }

    @Test
    fun `returns null when the retailer already used a Faire Direct percentage discount`() {
        assertThat(resolveIncentive(amountBps = 1500L, hasUsedPercentageDiscount = true)).isNull()
    }

    @Test
    fun `resolves an already-used discount that still carries free shipping`() {
        val incentive = resolveIncentive(
            amountBps = 1500L,
            maxAmountCents = 250_00L,
            hasUsedPercentageDiscount = true,
            freeShippingUntil = future,
        )!!

        with(incentive) {
            assertThat(amountBps).isEqualTo(1500L)
            assertThat(maxPercentageDiscountAmount).isEqualTo(moneyOf(250_00, USD))
        }
    }

    @Test
    fun `resolves a claimed expired discount that still carries free shipping`() {
        assertThat(
            resolveIncentive(
                amountBps = 1500L,
                expiresAt = past,
                claimedAt = past,
                freeShippingUntil = future,
            ),
        ).isNotNull()
    }

    @Test
    fun `returns null for an unclaimed expired discount even when it still carries free shipping`() {
        assertThat(
            resolveIncentive(
                amountBps = 1500L,
                expiresAt = past,
                claimedAt = null,
                freeShippingUntil = future,
            ),
        ).isNull()
    }

    @Test
    fun `treats lapsed free shipping as no free shipping`() {
        assertThat(
            resolveIncentive(amountBps = 1500L, hasUsedPercentageDiscount = true, freeShippingUntil = past),
        ).isNull()
    }

    @Test
    fun `treats free shipping expiring exactly at now as no free shipping`() {
        assertThat(
            resolveIncentive(amountBps = 1500L, hasUsedPercentageDiscount = true, freeShippingUntil = now),
        ).isNull()
    }

    private fun resolveIncentive(
        amountBps: Long,
        maxAmountCents: Long? = 250_00L,
        expiresAt: DateTime? = null,
        claimedAt: DateTime? = null,
        freeShippingUntil: DateTime? = null,
        retailerCurrency: CurrencyUnit = USD,
        hasUsedPercentageDiscount: Boolean = false,
    ): FaireDirectFirstOrderIncentive? = resolve(
        amountBps = amountBps,
        maxAmountCents = maxAmountCents,
        expiresAt = expiresAt,
        claimedAt = claimedAt,
        freeShippingUntil = freeShippingUntil,
        retailerCurrency = retailerCurrency,
        now = now,
    ) { hasUsedPercentageDiscount }
}
