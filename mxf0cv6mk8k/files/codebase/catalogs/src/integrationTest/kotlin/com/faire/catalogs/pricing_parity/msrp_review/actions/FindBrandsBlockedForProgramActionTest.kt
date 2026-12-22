package com.faire.catalogs.pricing_parity.msrp_review.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.PricingParityRPCServiceClientsTestModule
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.FindBrandsBlockedForProgramRequest
import com.faire.proto.pricing_parity.msrp_review.FindBrandsBlockedForProgramResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewRPCServiceClient
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown.PricingProgram
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val MAX_BRAND_TOKENS_PER_REQUEST: Int = 500
private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")

@TagProductArea(ProductArea.PRICING_PARITY)
@MiskTest(startService = true)
internal class FindBrandsBlockedForProgramActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        PricingParityRPCServiceClientsTestModule,
    )

    @Inject
    private lateinit var msrpReviewRPCServiceClient: MsrpReviewRPCServiceClient

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Test
    fun `returns each brand blocked for the requested program once`() {
        clock.setNow(NOW)
        val wspBlockedBrandToken = Token.generate<BRAND>()
        val msrpBlockedBrandToken = Token.generate<BRAND>()
        val unblockedBrandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = wspBlockedBrandToken,
                cooldownPrograms = setOf(WSP_ENFORCEMENT),
                cooldownExpirations = mapOf(WSP_ENFORCEMENT to NOW.plusDays(1)),
            )
            cooldownFactory.create(
                session = session,
                brandToken = msrpBlockedBrandToken,
                cooldownPrograms = setOf(MSRP_ENFORCEMENT),
                cooldownExpirations = mapOf(MSRP_ENFORCEMENT to NOW.plusDays(1)),
            )
        }

        val response = findBrandsBlockedForProgram(
            FindBrandsBlockedForProgramRequest(
                program = PricingProgram.WSP_ENFORCEMENT,
                brandTokens = listOf(
                    wspBlockedBrandToken.id,
                    wspBlockedBrandToken.id,
                    msrpBlockedBrandToken.id,
                    unblockedBrandToken.id,
                ),
            ),
        )

        assertThat(response.blockedBrands).containsExactly(wspBlockedBrandToken.id)
    }

    @Test
    fun `empty request returns empty response`() {
        val response = findBrandsBlockedForProgram(
            FindBrandsBlockedForProgramRequest(program = PricingProgram.WSP_ENFORCEMENT),
        )

        assertThat(response.blockedBrands).isEmpty()
    }

    @Test
    fun `over-cap request is rejected with INVALID_ARGUMENT`() {
        val tooMany = (0..MAX_BRAND_TOKENS_PER_REQUEST).map { tokenGenerator.generateToken<BRAND>(BRAND).id }

        assertThatThrownBy {
            findBrandsBlockedForProgram(
                FindBrandsBlockedForProgramRequest(program = PricingProgram.WSP_ENFORCEMENT, brandTokens = tooMany),
            )
        }.isGrpcInvalidArgument("Too many brand tokens in request: ${tooMany.size} > $MAX_BRAND_TOKENS_PER_REQUEST")
    }

    @Test
    fun `request without a program is rejected with INVALID_ARGUMENT`() {
        assertThatThrownBy {
            findBrandsBlockedForProgram(
                FindBrandsBlockedForProgramRequest(brandTokens = listOf(tokenGenerator.generateToken<BRAND>(BRAND).id)),
            )
        }.isGrpcInvalidArgument("A pricing program is required")
    }

    @Test
    fun `request with an unknown program is rejected with INVALID_ARGUMENT`() {
        assertThatThrownBy {
            findBrandsBlockedForProgram(
                FindBrandsBlockedForProgramRequest(program = PricingProgram.PRICING_PROGRAM_UNKNOWN),
            )
        }.isGrpcInvalidArgument("A pricing program is required")
    }

    private fun findBrandsBlockedForProgram(request: FindBrandsBlockedForProgramRequest): FindBrandsBlockedForProgramResponse =
        msrpReviewRPCServiceClient.FindBrandsBlockedForProgram().executeBlocking(request)
}
