package com.faire.carts.actions

import com.faire.carts.MembershipTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.api.isCartsException
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Membership
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2FbfBenefitsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Test
    fun `hasFbfBenefits query parameter is correctly used for filtering`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        membershipUtils.configureAllMembershipBuckets()
        membershipUtils.grantMembershipEligibility(
            retailerUserTester.retailerToken,
            MembershipEligibility.USA_P2_1999_0_30,
        )

        testSetupHelper.createMembership(
            retailerToken = retailerUserTester.retailerToken,
            state = Membership.State.ACTIVE,
        )

        val fbfEnabledBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val fbfEnabledProduct = testSetupHelper.publishProduct(brandToken = fbfEnabledBrand.token, unitMultiplier = 1L)
        val fbfEnabledProductOption = testSetupHelper.createProductOption(productToken = fbfEnabledProduct.token)

        val nonFbfBrand = testSetupHelper.createBrand()
        val nonFbfProduct = testSetupHelper.publishProduct(brandToken = nonFbfBrand.token, unitMultiplier = 1L)
        val nonFbfProductOption = testSetupHelper.createProductOption(productToken = nonFbfProduct.token)

        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(
            product = fbfEnabledProduct,
            productOption = fbfEnabledProductOption,
            quantity = 10L,
        )
        retailerUserTester.addToCart(
            product = nonFbfProduct,
            productOption = nonFbfProductOption,
            quantity = 10L,
        )

        // With hasFbfBenefits=true, only FBF-enabled brand should be present
        val cartWithHasFbfBenefitsTrue = retailerUserTester.getCart(
            cartToken = cartToken,
            hasFbfBenefits = true,
        )

        assertThat(cartWithHasFbfBenefitsTrue.token).isEqualTo(cartToken.id)
        assertThat(cartWithHasFbfBenefitsTrue.brandCarts.single().brandToken).isEqualTo(fbfEnabledBrand.token.id)
        assertThat(cartWithHasFbfBenefitsTrue.brandCarts.single().hasFulfilledByFaireBenefits).isTrue()
        assertThat(cartWithHasFbfBenefitsTrue.brandCarts.single().statusBadge).isNotNull()
        assertThat(cartWithHasFbfBenefitsTrue.brandCarts.single().statusBadge!!.text).isEqualTo("Faire Source")
        assertThat(cartWithHasFbfBenefitsTrue.brandCarts.single().statusBadge!!.type)
            .isEqualTo(InformationMessage.Type.FAIRE_SOURCE_BADGE)

        // With hasFbfBenefits=false, only non-FBF-enabled brand should be present
        val cartWithHasFbfBenefitsFalse = retailerUserTester.getCart(
            cartToken = cartToken,
            hasFbfBenefits = false,
        )

        assertThat(cartWithHasFbfBenefitsFalse.token).isEqualTo(cartToken.id)
        assertThat(cartWithHasFbfBenefitsFalse.brandCarts.single().brandToken).isEqualTo(nonFbfBrand.token.id)
        assertThat(cartWithHasFbfBenefitsFalse.brandCarts.single().hasFulfilledByFaireBenefits).isFalse()

        // With hasFbfBenefits=null, both brands should be present
        val cartWithHasFbfBenefitsNull = retailerUserTester.getCart(
            cartToken = cartToken,
            hasFbfBenefits = null,
        )
        assertThat(cartWithHasFbfBenefitsNull.token).isEqualTo(cartToken.id)
        assertThat(cartWithHasFbfBenefitsNull.brandCarts.map { it.brandToken })
            .containsExactlyInAnyOrder(fbfEnabledBrand.token.id, nonFbfBrand.token.id)

        // Verify that each brand cart has the correct hasFbfBenefits value
        val fbfEnabledBrandCart =
            cartWithHasFbfBenefitsNull.brandCarts.single { it.brandToken == fbfEnabledBrand.token.id }
        val nonFbfBrandCart = cartWithHasFbfBenefitsNull.brandCarts.single { it.brandToken == nonFbfBrand.token.id }
        assertThat(fbfEnabledBrandCart.hasFulfilledByFaireBenefits).isTrue()
        assertThat(fbfEnabledBrandCart.statusBadge).isNotNull()
        assertThat(fbfEnabledBrandCart.statusBadge!!.text).isEqualTo("Faire Source")
        assertThat(fbfEnabledBrandCart.statusBadge!!.type).isEqualTo(InformationMessage.Type.FAIRE_SOURCE_BADGE)
        assertThat(nonFbfBrandCart.hasFulfilledByFaireBenefits).isFalse()
        assertThat(nonFbfBrandCart.statusBadge).isNull()
    }

    @Test
    fun `returns 400 if fbf benefits is non null and retailer is not in FBF experiment`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token, unitMultiplier = 1L)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product = product, productOption = productOption, quantity = 1L)

        // Disable the retailer from the FBF experiment
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)

        assertThatThrownBy {
            retailerUserTester.getCart(
                cartToken = cartToken,
                hasFbfBenefits = true,
            )
        }.isCartsException(type = CartServiceException.Type.INVALID_CART_FILTER)
    }

    @Test
    fun `returns saved for later and active carts if SFL not set and hasFbfBenefits is true`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val brand2 = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val product = testSetupHelper.publishProduct(brandToken = brand.token, unitMultiplier = 1L)
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token, unitMultiplier = 1L)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product = product, productOption = productOption, quantity = 1L)
        retailerUserTester.addToCart(product = product2, productOption = productOption2, quantity = 1L)
        retailerUserTester.updateBrandCartSavedForLater(brand2.token)

        val cart = retailerUserTester.getCart(cartToken = cartToken, hasFbfBenefits = true)
        // Both brand carts should be returned (including the saved for later one)
        assertThat(cart.brandCarts).hasSize(2)
        assertThat(cart.brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(brand.token.id, brand2.token.id)
        assertThat(cart.brandCarts).allSatisfy { brandCart ->
            assertThat(brandCart.hasFulfilledByFaireBenefits).isTrue()
        }
    }

    @Test
    fun `returns saved for later if SFL is set and hasFbfBenefits is true`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val brand2 = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val product = testSetupHelper.publishProduct(brandToken = brand.token, unitMultiplier = 1L)
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token, unitMultiplier = 1L)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product = product, productOption = productOption, quantity = 1L)
        retailerUserTester.addToCart(product = product2, productOption = productOption2, quantity = 1L)
        retailerUserTester.updateBrandCartSavedForLater(brand2.token)

        val cart = retailerUserTester.getCart(cartToken = cartToken, hasFbfBenefits = true, savedForLater = true)
        // Both brand carts should be returned (including the saved for later one)
        assertThat(cart.brandCarts).hasSize(1)
        assertThat(cart.brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(brand2.token.id)
        assertThat(cart.brandCarts.single().hasFulfilledByFaireBenefits).isTrue()
    }

    @Test
    fun `returns only active if SFL is set to false and hasFbfBenefits is true`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val brand2 = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val product = testSetupHelper.publishProduct(brandToken = brand.token, unitMultiplier = 1L)
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token, unitMultiplier = 1L)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product = product, productOption = productOption, quantity = 1L)
        retailerUserTester.addToCart(product = product2, productOption = productOption2, quantity = 1L)
        retailerUserTester.updateBrandCartSavedForLater(brand2.token)

        val cart = retailerUserTester.getCart(cartToken = cartToken, hasFbfBenefits = true, savedForLater = false)
        // Both brand carts should be returned (including the saved for later one)
        assertThat(cart.brandCarts).hasSize(1)
        assertThat(cart.brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(brand.token.id)
        assertThat(cart.brandCarts.single().hasFulfilledByFaireBenefits).isTrue()
    }
}
