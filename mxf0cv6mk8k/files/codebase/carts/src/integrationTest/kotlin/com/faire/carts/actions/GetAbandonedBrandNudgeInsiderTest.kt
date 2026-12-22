package com.faire.carts.actions

import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.AbandonedBrandCartNudgeResponse
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Membership
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.insider.MembershipEligibility
import com.faire.test.RunJobs
import misk.testing.MiskTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetAbandonedBrandNudgeInsiderWithProducersTest : GetAbandonedBrandNudgeInsiderTest(useProducers = true)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetAbandonedBrandNudgeInsiderWithoutProducersTest : GetAbandonedBrandNudgeInsiderTest(useProducers = false)

@TagProductArea(ProductArea.CART)
internal abstract class GetAbandonedBrandNudgeInsiderTest(
    useProducers: Boolean,
) : GetAbandonedBrandNudgeTestFixture(useProducers) {

    @Test
    fun `Users without permission to place order should not get nudged`() {
        val retailerOwnerUser = retailerUserTesterFactory.create()
        val subUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
        )

        retailerOwnerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 1L,
                ),
            ),
        )

        val cartToken = retailerOwnerUser.cartToken

        assertThat(subUser.getAbandonedBrandCartNudge(cartToken).brandToken).isNull()
        assertThat(retailerOwnerUser.getAbandonedBrandCartNudge(cartToken).brandToken).isEqualTo(brand1.token.id)
    }

    @Test
    fun `non-replicated retailer returns empty response`() {
        val retailerOwnerUser = retailerUserTesterFactory.create(skipRetailerPersistence = true)
        val cartToken = retailerOwnerUser.getCart().token!!.toToken<CART>()

        assertThat(retailerOwnerUser.getAbandonedBrandCartNudge(cartToken))
            .isEqualTo(AbandonedBrandCartNudgeResponse())
    }

    @Test
    @RunJobs
    fun `isFaireSource is true for fbf benefits brand and eligible retailer`() {
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(retailerUserTester.retailerToken, MembershipEligibility.NAM_V4_LOW)

        val fbfBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val fbfProduct = testSetupHelper.publishProduct(brandToken = fbfBrand.token)
        val fbfProductOption = testSetupHelper.createProductOption(fbfProduct.token)

        retailerUserTester.addToCart(fbfProduct, fbfProductOption, 1L)

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(fbfBrand.token.id)
            assertThat(isFaireSource).isTrue()
        }
    }

    @Test
    @RunJobs
    fun `isFaireSource is false for non-fbf benefits brand`() {
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(retailerUserTester.retailerToken, MembershipEligibility.NAM_V4_LOW)

        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 1L)

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(isFaireSource).isFalse()
        }
    }

    @Test
    fun `isFaireSource for fbf brand and non-Insider retailer is true`() {
        val fbfBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val fbfProduct = testSetupHelper.publishProduct(brandToken = fbfBrand.token)
        val fbfProductOption = testSetupHelper.createProductOption(fbfProduct.token)

        retailerUserTester.addToCart(fbfProduct, fbfProductOption, 1L)

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(fbfBrand.token.id)
            assertThat(isFaireSource).isTrue()
        }
    }

    @Test
    fun `nux - trial insider on insider-eligible brand - free shipping title and unlocked message`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(
            retailerUserTester.retailerToken,
            MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.TRIALING,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUserTester.retailerToken,
            brand1.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
        )
        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 10L)

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(title).isEqualTo("Keep shopping for free shipping")
            val insiderMessage = insiderInformationMessages.single()
            assertThat(insiderMessage.title).isEqualTo("Free shipping unlocked with Insider")
            assertThat(insiderMessage.titleColor).isNull()
            assertThat(insiderMessage.backgroundColor).isEqualTo("F2F5F5")
        }
    }

    @Test
    fun `nux - evergreen insider on insider-eligible brand - keep shopping title and unlocked message`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(
            retailerUserTester.retailerToken,
            MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUserTester.retailerToken,
            brand1.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
        )
        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 10L)

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(title).isEqualTo("Keep shopping this brand?")
            val insiderMessage = insiderInformationMessages.single()
            assertThat(insiderMessage.title).isEqualTo("Free shipping unlocked")
            assertThat(insiderMessage.titleColor).isNull()
            assertThat(insiderMessage.backgroundColor).isEqualTo("F2F5F5")
        }
    }

    @Test
    fun `nux - evergreen insider on non-insider brand - keep shopping title and no message`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(
            retailerUserTester.retailerToken,
            MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )
        // No insider benefits seeded for brand1 -> not insider-eligible.
        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 10L)

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(title).isEqualTo("Keep shopping this brand?")
            assertThat(insiderInformationMessages).isEmpty()
        }
    }

    @Test
    fun `nux - out of treatment - no title and no message`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, false)
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.enrollInInsider(
            retailerUserTester.retailerToken,
            MembershipEligibility.NAM_V4_LOW,
            state = Membership.State.TRIALING,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerUserTester.retailerToken,
            brand1.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
        )
        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 10L)

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(title).isNull()
            assertThat(insiderInformationMessages).isEmpty()
        }
    }

    @Test
    fun `nux - unenrolled retailer in treatment - keep shopping title and no message`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 10L)

        with(retailerUserTester.getAbandonedBrandCartNudge(retailerUserTester.cartToken)) {
            assertThat(title).isEqualTo("Keep shopping this brand?")
            assertThat(insiderInformationMessages).isEmpty()
        }
    }
}
