package com.faire.carts.actions

import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.retailers.insider.MembershipEligibility
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateCartApiFbfTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Test
    fun `fulfilledByFaireBenefitsType is populated when a non-fbf brand joins and updates their cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester.enrollInInsider()

        val nonFbfBrand = testSetupHelper.createBrand()
        val nonFbfProduct = testSetupHelper.publishProduct(brandToken = nonFbfBrand.token, unitMultiplier = 1L)
        val nonFbfProductOption = testSetupHelper.createProductOption(productToken = nonFbfProduct.token)

        val cart1 = retailerUserTester.addToCart(
            product = nonFbfProduct,
            productOption = nonFbfProductOption,
            quantity = 10L,
        )
        assertThat(cart1.brandCarts.single().fulfilledByFaireBenefitsType).isNull()

        testSetupHelper.updateBrand(nonFbfBrand.token) { brandEvent ->
            brandEvent.copy(
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            )
        }

        val cart2 = retailerUserTester.addToCart(
            product = nonFbfProduct,
            productOption = nonFbfProductOption,
            quantity = 10L,
        )
        assertThat(cart2.brandCarts.single().fulfilledByFaireBenefitsType)
            .isEqualTo(FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
    }

    @Test
    fun `fulfilledByFaireBenefitsType is cleared when an fbf brand leaves fbf and updates their cart`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester.enrollInInsider()
        val fbfBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val fbfProduct = testSetupHelper.publishProduct(brandToken = fbfBrand.token, unitMultiplier = 1L)
        val fbfProductOption = testSetupHelper.createProductOption(productToken = fbfProduct.token)

        val cart3 = retailerUserTester.addToCart(
            product = fbfProduct,
            productOption = fbfProductOption,
            quantity = 10L,
        )
        assertThat(cart3.brandCarts.single().fulfilledByFaireBenefitsType)
            .isEqualTo(FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)

        testSetupHelper.updateBrand(fbfBrand.token) { brandEvent ->
            brandEvent.copy(
                fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
            )
        }
        val cart4 = retailerUserTester.addToCart(
            product = fbfProduct,
            productOption = fbfProductOption,
            quantity = 10L,
        )
        assertThat(cart4.brandCarts.single().fulfilledByFaireBenefitsType).isNull()
    }

    private fun RetailerUserTester.enrollInInsider() {
        membershipTestUtils.configureAllMembershipBuckets()
        membershipTestUtils.grantMembershipEligibility(retailerToken, MembershipEligibility.NAM_V4_LOW)
        membershipTestUtils.enrollInInsider(retailerToken, MembershipEligibility.NAM_V4_LOW)
    }
}
