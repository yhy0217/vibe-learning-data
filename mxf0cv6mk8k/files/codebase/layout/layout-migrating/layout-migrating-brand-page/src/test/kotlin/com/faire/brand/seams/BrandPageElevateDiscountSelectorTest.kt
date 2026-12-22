package com.faire.brand.seams

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageElevateDiscountSelectorTest {
    private val now = DateTime(2026, 10, 13, 12, 0, 0)

    @Test
    fun `returns null for no candidates`() {
        assertThat(select(listOf())).isNull()
    }

    @Test
    fun `excludes claimed candidates`() {
        val claimed = candidate(claimedAt = now.minusDays(1), expiresAt = now.plusDays(5), amountBps = 1_000)

        assertThat(select(listOf(claimed))).isNull()
    }

    @Test
    fun `excludes expired candidates`() {
        val expired = candidate(expiresAt = now.minusSeconds(1), amountBps = 1_000)

        assertThat(select(listOf(expired))).isNull()
    }

    @Test
    fun `excludes a candidate that expires exactly now`() {
        val expiringNow = candidate(expiresAt = now, amountBps = 1_000)

        assertThat(select(listOf(expiringNow))).isNull()
    }

    @Test
    fun `includes a candidate that expires one millisecond after now`() {
        val expiringSoon = candidate(expiresAt = now.plusMillis(1), amountBps = 1_000)

        assertThat(select(listOf(expiringSoon))?.amountBps).isEqualTo(1_000)
    }

    @Test
    fun `excludes a candidate with no expiry`() {
        val noExpiry = candidate(expiresAt = null, amountBps = 1_000)

        assertThat(select(listOf(noExpiry))).isNull()
    }

    @Test
    fun `picks the latest expiry among the live unclaimed candidates`() {
        val sooner = candidate(expiresAt = now.plusDays(1), amountBps = 1_000)
        val latest = candidate(expiresAt = now.plusDays(9), amountBps = 2_000)
        val middle = candidate(expiresAt = now.plusDays(5), amountBps = 3_000)
        val claimedLater = candidate(claimedAt = now.minusDays(1), expiresAt = now.plusDays(30), amountBps = 4_000)
        val expiredEarlier = candidate(expiresAt = now.minusDays(1), amountBps = 5_000)

        val selected = select(listOf(sooner, claimedLater, latest, expiredEarlier, middle))

        assertThat(selected).isEqualTo(
            BrandPageElevateDiscount(
                amountBps = 2_000,
                maxAmount = latest.maxAmount,
                bonusAmount = latest.bonusAmount,
                expiresAt = latest.expiresAt,
            ),
        )
    }

    @Test
    fun `returns the first of candidates tied on the latest expiry`() {
        val tiedExpiry = now.plusDays(3)
        val first = candidate(expiresAt = tiedExpiry, amountBps = 1_000)
        val second = candidate(expiresAt = tiedExpiry, amountBps = 2_000)

        assertThat(select(listOf(first, second))?.amountBps).isEqualTo(1_000)
    }

    private fun select(candidates: List<BrandPageElevateDiscountCandidate>): BrandPageElevateDiscount? {
        return BrandPageElevateDiscountSelector.selectUnclaimedElevateDiscount(candidates, now)
    }

    private fun candidate(
        claimedAt: DateTime? = null,
        expiresAt: DateTime?,
        amountBps: Long,
    ): BrandPageElevateDiscountCandidate = BrandPageElevateDiscountCandidate(
        claimedAt = claimedAt,
        expiresAt = expiresAt,
        amountBps = amountBps,
        maxAmount = FaireMoney(amountCents = amountBps * 10, currency = "USD"),
        bonusAmount = FaireMoney(amountCents = amountBps, currency = "USD"),
    )
}
