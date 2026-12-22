package com.faire.catalogs.pricing_parity.brand_penalty.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.brands.proto.BrandPenalty
import com.faire.brands.proto.GetPenaltyHistoryRequest
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.pricing_parity.brand_penalty.FakeBrandPenaltyRPCServiceClient
import com.faire.catalogs.pricing_parity.brand_penalty.endpoint.RestoreBrandStandingAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.pricing_parity.brand_penalties.RestoreBrandStandingRequest
import com.faire.proto.pricing_parity.brand_penalties.RestoreBrandStandingResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val REASON = "Brand cleared its violations"
private const val BLANK_REASON_MESSAGE = "A reason is required to restore a brand's standing"
private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [RESTORE_BRAND_STANDING]"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RestoreBrandStandingActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandPenaltyRPCServiceClient: FakeBrandPenaltyRPCServiceClient

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `lifts the brand's penalties and records the session user as the remover`() {
        val admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.RESTORE_BRAND_STANDING))
        val penalty = brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken)

        val response = admin.restore(brandToken)

        assertThat(response.outcome).isEqualTo(RestoreBrandStandingResponse.Outcome.RESTORED)
        assertThat(response.outstandingViolations).isEmpty()
        assertThat(response.removedPenaltyTokens).containsExactly(penalty.token)
        with(history().single()) {
            assertThat(removedBy).isEqualTo(admin.userToken.id)
            assertThat(removalReason).isEqualTo(REASON)
            assertThat(removedAt).isNotNull()
        }
    }

    @Test
    fun `is forbidden without the restore capability`() {
        val admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS))
        brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken)

        assertThatThrownBy {
            admin.restore(brandToken)
        }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        assertThat(history().single().removedAt).isNull()
    }

    @Test
    fun `rejects a blank reason before touching any penalty`() {
        val admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.RESTORE_BRAND_STANDING))
        brandPenaltyRPCServiceClient.addPenalty(brandToken = brandToken)

        assertThatThrownBy {
            admin.restore(brandToken, reason = " ")
        }.isBadRequest(BLANK_REASON_MESSAGE, field = "reason")
        assertThat(history().single().removedAt).isNull()
    }

    private fun history(): List<BrandPenalty> = brandPenaltyRPCServiceClient.GetPenaltyHistory()
        .executeBlocking(GetPenaltyHistoryRequest(brandToken = brandToken.id))
        .penalties
}

private fun AdminUserTester.restore(brandToken: Token<BRAND>, reason: String = REASON): RestoreBrandStandingResponse {
    return action<RestoreBrandStandingAction>().restoreBrandStanding(
        brandToken = brandToken,
        request = RestoreBrandStandingRequest(reason = reason),
    )
}
