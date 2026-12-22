package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.carts.GetFaireSourceCartSummaryRequest
import com.faire.proto.data.FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetFaireSourceCartSummaryActionTest {
    @MiskTestModule
    val module = ReusableModules.combine(
        TestCartsAppModule(bindUserSessionAuthorizationInterceptor = true),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `rejects a request with no brand tokens`() {
        val retailerUser = retailerUserTesterFactory.create()
        assertThatThrownBy { retailerUser.getFaireSourceCartSummary(brandTokens = listOf()) }.isBadRequest()
    }

    @Test
    fun `rejects a brand without FBF benefits`() {
        val retailerUser = retailerUserTesterFactory.create()
        val fbfBenefitsBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
        val brand = testSetupHelper.createBrand()

        assertThatThrownBy {
            retailerUser.getFaireSourceCartSummary(brandTokens = listOf(fbfBenefitsBrand.token.id, brand.token.id))
        }.isBadRequest("Brand tokens provided without FBF Benefits [${brand.token.id}]")
    }

    @Test
    fun `rejects a retailer without Faire Source eligibility`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)
        val retailerUser = retailerUserTesterFactory.create()
        val fbfBenefitsBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)

        assertThatThrownBy { retailerUser.getFaireSourceCartSummary(brandTokens = listOf(fbfBenefitsBrand.token.id)) }
            .isBadRequest("Retailer does not have FBF benefits")
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART`() {
        val owner = retailerUserTesterFactory.create()
        val retailerWithoutCartAccess = retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
            teamEnums = listOf(RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto()),
        )

        assertThatThrownBy { retailerWithoutCartAccess.getFaireSourceCartSummary() }.isForbidden()
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART over the RPC`() {
        val owner = retailerUserTesterFactory.create()
        val retailerWithoutCartAccess = retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
            teamEnums = listOf(RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto()),
        )

        val request = GetFaireSourceCartSummaryRequest(brandTokens = listOf(Token.generate<BRAND>().id))

        assertThatThrownBy { retailerWithoutCartAccess.getFaireSourceCartSummaryOverRpc(request) }.isForbidden()
    }
}
