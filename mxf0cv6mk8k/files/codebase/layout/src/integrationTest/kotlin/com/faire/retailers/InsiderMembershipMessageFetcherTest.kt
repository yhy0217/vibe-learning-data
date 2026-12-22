package com.faire.retailers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.TestSetupHelper.Companion.SIMPLE_MEMBERSHIP
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.retailers.toInsiderFreeShippingCheckerRetailer
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.Membership
import com.faire.retailers.insider.InsiderMembershipMessageFetcher
import com.faire.retailers.insider.MembershipEligibility
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIDER)
internal class InsiderMembershipMessageFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var insiderMembershipMessageFetcher: InsiderMembershipMessageFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `insiderMembershipMessageFetcher fetches the correct message for insider retailer`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailer.token,
            brandToken = brand.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
        )

        testSetupHelper.updateRetailer(retailer.token) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
                latestMembership = SIMPLE_MEMBERSHIP.copy(
                    active = true,
                    state = Membership.State.ACTIVE,
                ),
            )
        }

        val messaging = insiderMembershipMessageFetcher.getInsiderMessage(
            insiderBenefitsServiceRetailer = retailer.getRetailer().toInsiderFreeShippingCheckerRetailer(),
            brandApplicableBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING),
            ),
        )

        with(messaging!!) {
            assertThat(desktopMessage).isEqualTo("Insider free shipping")
            assertThat(mobileMessage).isEqualTo("Insider")
        }
    }

    @Test
    fun `insiderMembershipMessageFetcher fetches the correct message for non-insider retailer`() {
        val retailer = retailerUserTesterFactory.create()

        val messaging = insiderMembershipMessageFetcher.getInsiderMessage(
            insiderBenefitsServiceRetailer = retailer.getRetailer().toInsiderFreeShippingCheckerRetailer(),
            brandApplicableBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING),
            ),
        )

        assertThat(messaging).isNull()
    }
}
