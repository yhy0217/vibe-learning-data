package com.faire.catalogs.persistence.pricing_parity
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MsrpDownrankEligibilityResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpDownrankEligibilityResolverTest {

    private val now = DateTime.parse("2026-01-15T00:00:00.000Z")

    private val pastDeadline = now.minusDays(6)
    private val futureDeadline = now.plusDays(9)
    private val appealAfterDeadline = pastDeadline.plusDays(2)
    private val appealBeforeDeadline = pastDeadline.minusDays(2)

    private fun isEligible(
        status: ProductUniverseProductOptionPriceStatus,
        deadline: DateTime? = pastDeadline,
        appealSubmittedAt: DateTime? = null,
        isEgregious: Boolean? = true,
    ): Boolean = MsrpDownrankEligibilityResolver.isDownrankEligible(
        isEgregious = isEgregious,
        status = status,
        deadline = deadline,
        appealSubmittedAt = appealSubmittedAt,
        now = now,
    )

    @Test
    fun `candidate statuses are pending plus the appeal state only`() {
        assertThat(MsrpDownrankEligibilityResolver.DOWNRANK_CANDIDATE_STATUSES).containsExactlyInAnyOrder(
            ProductUniverseProductOptionPriceStatus.PENDING,
            ProductUniverseProductOptionPriceStatus.APPEALED,
        )
    }

    @Test
    fun `non-egregious rows are never eligible`() {
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = false)).isFalse()
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = null)).isFalse()
    }

    @Test
    fun `rows without a deadline are never eligible`() {
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.PENDING, deadline = null)).isFalse()
    }

    @Test
    fun `pending before the deadline is not eligible`() {
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.PENDING, deadline = futureDeadline)).isFalse()
    }

    @Test
    fun `pending is eligible from the deadline itself`() {
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.PENDING, deadline = now)).isTrue()
    }

    @Test
    fun `pending past the deadline with no open brand appeal is eligible`() {
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.PENDING)).isTrue()
    }

    @Test
    fun `pending past the deadline is shielded by a before-deadline open brand appeal`() {
        assertThat(
            isEligible(
                ProductUniverseProductOptionPriceStatus.PENDING,
                appealSubmittedAt = appealBeforeDeadline,
            ),
        ).isFalse()
    }

    @Test
    fun `pending past the deadline stays eligible when the open brand appeal is after the deadline`() {
        assertThat(
            isEligible(
                ProductUniverseProductOptionPriceStatus.PENDING,
                appealSubmittedAt = appealAfterDeadline,
            ),
        ).isTrue()
    }

    @Test
    fun `terminal and review-required statuses are never eligible past the deadline`() {
        listOf(
            ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            ProductUniverseProductOptionPriceStatus.REJECTED,
            ProductUniverseProductOptionPriceStatus.INVALID,
            ProductUniverseProductOptionPriceStatus.RESOLVED,
        ).forEach { status ->
            assertThat(isEligible(status, appealSubmittedAt = appealAfterDeadline))
                .`as`("status=%s", status)
                .isFalse()
        }
    }

    @Test
    fun `appeal submitted after the deadline keeps every appeal state downranked`() {
        ProductUniverseProductOptionPriceStatus.APPEAL_STATUSES.forEach { status ->
            assertThat(isEligible(status, appealSubmittedAt = appealAfterDeadline))
                .`as`("status=%s appealed after deadline", status)
                .isTrue()
        }
    }

    @Test
    fun `appeal submitted before the deadline is not downranked while open`() {
        ProductUniverseProductOptionPriceStatus.APPEAL_STATUSES.forEach { status ->
            assertThat(isEligible(status, appealSubmittedAt = appealBeforeDeadline))
                .`as`("status=%s appealed before deadline", status)
                .isFalse()
        }
    }

    @Test
    fun `candidate status with no open brand appeal is eligible past the deadline`() {
        MsrpDownrankEligibilityResolver.DOWNRANK_CANDIDATE_STATUSES.forEach { status ->
            assertThat(isEligible(status, appealSubmittedAt = null))
                .`as`("status=%s with no open brand appeal", status)
                .isTrue()
        }
    }

    @Test
    fun `appeal submitted exactly at the deadline is treated as before the deadline`() {
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.APPEALED, appealSubmittedAt = pastDeadline))
            .isFalse()
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.PENDING, appealSubmittedAt = pastDeadline))
            .isFalse()
    }

    @Test
    fun `a before-deadline appeal that closed leaving overdue pending is eligible again`() {
        assertThat(
            isEligible(
                ProductUniverseProductOptionPriceStatus.APPEALED,
                appealSubmittedAt = appealBeforeDeadline,
            ),
        ).isFalse()
        assertThat(isEligible(ProductUniverseProductOptionPriceStatus.PENDING, appealSubmittedAt = null)).isTrue()
    }
}
