package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.GetBrandsInCartResponse
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.FreeShippingInformation
import com.faire.retailers.insider.MembershipEligibility
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandsInCartActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `retailers can fetch just brand info about their cart`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product, productOption)

        val cartToken = retailerUser.cartToken

        with(retailerUser.getBrandsInCart(cartToken)) {
            assertThat(brandInfo).hasSize(1)
            assertThat(brandInfo.getValue(brand.token.id)).isEqualTo(
                GetBrandsInCartResponse.BrandInfo(
                    token = brand.token.id,
                    name = brand.name,
                    shouldShowInsiderFreeShippingBadge = false,
                ),
            )
        }

        setupInsiderMembership(retailerUser.retailerToken, brand.token)

        with(retailerUser.getBrandsInCart(cartToken)) {
            assertThat(brandInfo).hasSize(1)
            assertThat(brandInfo.getValue(brand.token.id)).isEqualTo(
                GetBrandsInCartResponse.BrandInfo(
                    token = brand.token.id,
                    name = brand.name,
                    shouldShowInsiderFreeShippingBadge = true,
                ),
            )
        }
    }

    @Test
    fun `retailers can fetch brand info about their cart filtered by brand tokens`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand3 = testSetupHelper.createBrand()
        val brand1product = testSetupHelper.publishProduct(brandToken = brand1.token)
        val brand2product = testSetupHelper.publishProduct(brandToken = brand2.token)
        val brand1ProductOption = testSetupHelper.createProductOption(productToken = brand1product.token)
        val brand2ProductOption = testSetupHelper.createProductOption(productToken = brand2product.token)
        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(brand1product, brand1ProductOption)
        retailerUser.addToCart(brand2product, brand2ProductOption)

        val cartToken = retailerUser.cartToken

        with(retailerUser.getBrandsInCart(cartToken)) {
            assertThat(brandInfo).containsOnlyKeys(brand1.token.id, brand2.token.id)
        }

        with(retailerUser.getBrandsInCart(cartToken, listOf(brand2.token, brand3.token))) {
            assertThat(brandInfo).containsOnlyKeys(brand2.token.id)
            assertThat(brandInfo.getValue(brand2.token.id)).isEqualTo(
                GetBrandsInCartResponse.BrandInfo(
                    token = brand2.token.id,
                    name = brand2.name,
                    shouldShowInsiderFreeShippingBadge = false,
                ),
            )
        }

        with(retailerUser.getBrandsInCart(cartToken, listOf(brand3.token))) {
            assertThat(brandInfo).isEmpty()
        }
    }

    @Test
    fun `item-level saved-for-later only brands are excluded from brands in cart`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand1product = testSetupHelper.publishProduct(brandToken = brand1.token)
        val brand2product = testSetupHelper.publishProduct(brandToken = brand2.token)
        val brand1ProductOption = testSetupHelper.createProductOption(productToken = brand1product.token)
        val brand2ProductOption = testSetupHelper.createProductOption(productToken = brand2product.token)
        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(brand1product, brand1ProductOption)
        val savedItemToken = retailerUser.addToCart(brand2product, brand2ProductOption).singleAddedItemToken()
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = savedItemToken.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(retailerUser.getBrandsInCart(retailerUser.cartToken)) {
            assertThat(brandInfo).containsOnlyKeys(brand1.token.id)
        }
    }

    private fun setupInsiderMembership(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>) {
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken,
            brandToken,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP1_USA,
        )
        testSetupHelper.grantMembershipEligibility(retailerToken, MembershipEligibility.NAM_V3_1999)
    }
}
