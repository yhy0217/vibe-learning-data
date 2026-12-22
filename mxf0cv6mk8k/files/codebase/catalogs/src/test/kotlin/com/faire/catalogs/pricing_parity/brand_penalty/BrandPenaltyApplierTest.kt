package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.brands.proto.ApplyBrandPenaltyRequest
import com.faire.brands.proto.BrandPenalty
import com.faire.brands.proto.BrandPenaltyReason
import com.faire.brands.proto.BrandPenaltySource
import com.faire.brands.proto.BrandPenaltyType
import com.faire.brands.proto.GetPenaltyHistoryRequest
import com.faire.brands.proto.RemoveBrandPenaltyRequest
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.io.IOException

@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPenaltyApplierTest {
    private val clock = TestClock()
    private val brandPenaltyClient = FakeBrandPenaltyRPCServiceClient(clock)
    private val transactor = mockk<Transactor> {
        every { inTransaction() } returns false
    }
    private val applier = BrandPenaltyApplier(brandPenaltyClient, transactor, clock)

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `applies a search downrank built from the counted cycles`() {
        val now = clock.currentDateTime()
        val cycles = listOf(
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(30)),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(3)),
            cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(10)),
        )

        applier.apply(brandToken, setOf(WSP_ENFORCEMENT), cycles)

        assertThat(brandPenaltyClient.takeApplyPenaltyRequests()).containsExactly(
            ApplyBrandPenaltyRequest(
                brandToken = brandToken.id,
                penaltyType = BrandPenaltyType.SEARCH_DOWNRANK,
                reason = BrandPenaltyReason.WSP_REPEAT_VIOLATOR,
                source = BrandPenaltySource.CATALOGS_PRICING_PARITY,
                sourceRefs = cycles.map { it.token.id },
                evidenceAsOf = now.minusDays(3).millis,
                startsAt = now.millis,
                endsAt = null,
                idempotencyKey = "WSP_REPEAT_VIOLATOR:${cycles[1].token.id}:SEARCH_DOWNRANK",
            ),
        )
        assertThat(penaltyHistory()).hasSize(1)
    }

    @Test
    fun `reason and idempotency key follow the programs that crossed the threshold`() {
        val now = clock.currentDateTime()
        val msrpCycle = cycle(MSRP_ENFORCEMENT, windowEnd = now.minusDays(1))
        val wspCycle = cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(2))

        applier.apply(brandToken, setOf(MSRP_ENFORCEMENT), listOf(msrpCycle))
        applier.apply(brandToken, setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT), listOf(wspCycle, msrpCycle))

        assertThat(brandPenaltyClient.takeApplyPenaltyRequests().map { it.reason to it.idempotencyKey })
            .containsExactly(
                BrandPenaltyReason.MSRP_REPEAT_VIOLATOR to "MSRP_REPEAT_VIOLATOR:${msrpCycle.token.id}:SEARCH_DOWNRANK",
                BrandPenaltyReason.COMBINED_REPEAT_VIOLATOR to
                    "COMBINED_REPEAT_VIOLATOR:${msrpCycle.token.id}:SEARCH_DOWNRANK",
            )
    }

    @Test
    fun `a retry with the same evidence is treated as success`() {
        val cycles = listOf(cycle(WSP_ENFORCEMENT, windowEnd = clock.currentDateTime().minusDays(1)))

        applier.apply(brandToken, setOf(WSP_ENFORCEMENT), cycles)
        applier.apply(brandToken, setOf(WSP_ENFORCEMENT), cycles)

        assertThat(brandPenaltyClient.takeApplyPenaltyRequests()).hasSize(2)
        assertThat(penaltyHistory()).hasSize(1)
    }

    @Test
    fun `a penalty suppressed by an ops removal is treated as success`() {
        val now = clock.currentDateTime()
        val removed = brandPenaltyClient.addPenalty(brandToken)
        brandPenaltyClient.RemovePenalty().executeBlocking(
            RemoveBrandPenaltyRequest(
                penaltyToken = removed.token,
                removedBy = "ops",
                removalReason = "Violations cleared",
            ),
        )

        applier.apply(brandToken, setOf(WSP_ENFORCEMENT), listOf(cycle(WSP_ENFORCEMENT, windowEnd = now.minusDays(1))))

        assertThat(brandPenaltyClient.takeApplyPenaltyRequests()).hasSize(1)
        assertThat(penaltyHistory().map { it.token }).containsExactly(removed.token)
    }

    @Test
    fun `RPC errors are thrown so the caller can retry`() {
        brandPenaltyClient.failAllCalls { IOException("brands unavailable") }

        assertThatThrownBy {
            applier.apply(
                brandToken,
                setOf(WSP_ENFORCEMENT),
                listOf(cycle(WSP_ENFORCEMENT, windowEnd = clock.currentDateTime().minusDays(1))),
            )
        }.isInstanceOf(IOException::class.java)
    }

    @Test
    fun `refuses to call the brands service inside a transaction`() {
        val cycles = listOf(cycle(WSP_ENFORCEMENT, windowEnd = clock.currentDateTime().minusDays(1)))
        every { transactor.inTransaction() } returns true

        assertThatThrownBy { applier.apply(brandToken, setOf(WSP_ENFORCEMENT), cycles) }
            .isInstanceOf(IllegalStateException::class.java)
        assertThat(brandPenaltyClient.takeApplyPenaltyRequests()).isEmpty()
    }

    @Test
    fun `rejects programs without a repeat-violator reason`() {
        val cycles = listOf(cycle(AMAZON_ENFORCEMENT, windowEnd = clock.currentDateTime().minusDays(1)))

        assertThatThrownBy { applier.apply(brandToken, setOf(AMAZON_ENFORCEMENT), cycles) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(brandPenaltyClient.takeApplyPenaltyRequests()).isEmpty()
    }

    private fun penaltyHistory(): List<BrandPenalty> = brandPenaltyClient.GetPenaltyHistory()
        .executeBlocking(GetPenaltyHistoryRequest(brandToken = brandToken.id))
        .penalties

    private fun cycle(program: PricingProgram, windowEnd: DateTime): BrandPricingIssueCycle {
        return BrandPricingIssueCycle(
            token = Token.generate<BRAND_PRICING_ISSUE_CYCLE>(),
            brandToken = brandToken,
            program = program,
            windowStart = windowEnd.minusDays(14),
            windowEnd = windowEnd,
            closeReason = null,
            cooldownStartsAt = windowEnd,
            actionDeadlineAt = null,
            countAsViolation = true,
        )
    }
}
