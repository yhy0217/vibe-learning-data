package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.fbf.faire_source.FaireSourceShopPageHeaderAssets.SOURCE_SHOP_PAGE_BRAND_REFINEMENT_HEADER_BACKGROUND_COLOR_HEX
import com.faire.insider.FakeInternalRetailerInsiderMembershipStateServiceApi
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_60
import com.faire.proto.data.ColorTokenKey.DECORATIVE_SHADE_60
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.INSIDER_KEY
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import com.faire.proto.data.Retailer.InsiderMembershipState.CHURNED
import com.faire.proto.fbf.FaireSourceCtaButtonType.FAIRE_SOURCE_CTA_BUTTON_TYPE_INSIDER_SIGNUP
import com.faire.proto.fbf.FaireSourceShopPageHeader
import com.faire.retailers.insider.InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS
import com.faire.retailers.insider.MembershipEligibility.NAM_V4_LOW
import com.faire.settings.FulfilledByFaireSetting.MOBILE_FAIRE_SOURCE_SHOP_BRAND_REFINEMENT_261203
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceShopPageHeaderActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var internalRetailerInsiderMembershipStateServiceApi: FakeInternalRetailerInsiderMembershipStateServiceApi

    @Test
    fun `returns better control header for insider eligible retailer on web`() {
        val retailerUser = createInsiderEligibleRetailer()

        val response = retailerUser.getFaireSourceShopPageHeader()

        assertThat(response.snapHeaderAndAboutPageEnabled).isTrue()
        with(response.shopPageHeader!!) {
            assertThat(title).isEqualTo("Faire Source")
            assertThat(subtitle).isEqualTo("The most flexible way to shop wholesale.")
            assertThat(cta!!.text).isEqualTo("Learn more")
            assertThat(cta!!.url).isEqualTo("https://www.faire.com/support/articles/42137907231387")
            assertThat(headerInfos.map { it.title to it.description }).containsExactly(
                "No brand minimums" to "Share the \$50 min across all brands",
                "Multiple brands, one easy order" to "Bundle Faire Source brands into a single order",
                "Free shipping for Insiders" to "Free & fast shipping within 3 days.",
            )
            assertThat(headerInfos[2].icon).isEqualTo(FaireIcon(type = INSIDER_KEY, colorToken = DECORATIVE_ICON_60))
            assertThat(headerInfos[2].titleColorToken).isEqualTo(DECORATIVE_SHADE_60)
            assertThat(headerInfos[2].cta!!.text).isEqualTo("Learn more")
            assertThat(headerInfos[2].cta!!.url).isEqualTo("https://www.faire.com/user/insider/info")
            assertThat(headerInfos[2].cta!!.buttonType).isEqualTo(FAIRE_SOURCE_CTA_BUTTON_TYPE_INSIDER_SIGNUP)
        }
    }

    @Test
    fun `returns brand refinement background color to mobile retailers in treatment`() {
        settingsMutator.writeSingleValue(MOBILE_FAIRE_SOURCE_SHOP_BRAND_REFINEMENT_261203, true)
        val retailerUser = retailerUserTesterFactory.create()

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getFaireSourceShopPageHeader()
        }

        assertThat(response.shopPageHeader!!.backgroundColor)
            .isEqualTo(SOURCE_SHOP_PAGE_BRAND_REFINEMENT_HEADER_BACKGROUND_COLOR_HEX)
    }

    @Test
    fun `uses the replicated retailer and skips the monolith when not refreshing insider membership`() {
        val retailerUser = createInsiderEligibleRetailer()
        internalRetailerInsiderMembershipStateServiceApi.insiderMembershipState = ACTIVE

        val insiderShippingInfo = retailerUser.getInsiderShippingHeaderInfo(refreshInsiderMembership = null)

        assertThat(insiderShippingInfo.cta!!.buttonType).isEqualTo(FAIRE_SOURCE_CTA_BUTTON_TYPE_INSIDER_SIGNUP)
        assertThat(internalRetailerInsiderMembershipStateServiceApi.requestedRetailerTokens).isEmpty()
    }

    @Test
    fun `uses the monolith insider membership state over the replicated retailer when refreshing insider membership`() {
        val retailerUser = createInsiderEligibleRetailer()
        internalRetailerInsiderMembershipStateServiceApi.insiderMembershipState = ACTIVE

        val insiderShippingInfo = retailerUser.getInsiderShippingHeaderInfo(refreshInsiderMembership = true)

        assertThat(insiderShippingInfo.cta).isNull()
        assertThat(insiderShippingInfo.description).isEqualTo("Free & fast shipping within 3 days")
        assertThat(internalRetailerInsiderMembershipStateServiceApi.requestedRetailerTokens)
            .containsExactly(retailerUser.token)
    }

    @Test
    fun `shows the insider enrollment cta when refreshing insider membership and the monolith reports an upsell eligible state`() {
        val retailerUser = retailerUserTesterFactory.create()
        internalRetailerInsiderMembershipStateServiceApi.insiderMembershipState = CHURNED

        val insiderShippingInfo = retailerUser.getInsiderShippingHeaderInfo(refreshInsiderMembership = true)

        assertThat(insiderShippingInfo.cta!!.buttonType).isEqualTo(FAIRE_SOURCE_CTA_BUTTON_TYPE_INSIDER_SIGNUP)
    }

    @Test
    fun `falls back to the replicated retailer when refreshing insider membership and the monolith call fails`() {
        val retailerUser = createInsiderEligibleRetailer()
        internalRetailerInsiderMembershipStateServiceApi.shouldThrowError = true

        val insiderShippingInfo = retailerUser.getInsiderShippingHeaderInfo(refreshInsiderMembership = true)

        assertThat(insiderShippingInfo.cta!!.buttonType).isEqualTo(FAIRE_SOURCE_CTA_BUTTON_TYPE_INSIDER_SIGNUP)
        assertThat(internalRetailerInsiderMembershipStateServiceApi.requestedRetailerTokens)
            .containsExactly(retailerUser.token)
    }

    private fun createInsiderEligibleRetailer(): RetailerUserTester {
        settingsMutator.writeSingleValue(
            setting = AVAILABLE_MEMBERSHIP_OPTIONS,
            value = membershipTestUtils.allMembershipsByName,
        )
        val retailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.grantMembershipEligibility(retailerToken = retailerUser.token, bucketCode = NAM_V4_LOW)
        return retailerUser
    }

    private fun RetailerUserTester.getInsiderShippingHeaderInfo(
        refreshInsiderMembership: Boolean?,
    ): FaireSourceShopPageHeader.FaireSourceShopPageHeaderInfo =
        getFaireSourceShopPageHeader(refreshInsiderMembership).shopPageHeader!!.headerInfos[2]
}
