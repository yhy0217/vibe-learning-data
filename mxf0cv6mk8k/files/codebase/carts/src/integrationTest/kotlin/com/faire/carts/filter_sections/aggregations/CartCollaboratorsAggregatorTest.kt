package com.faire.carts.filter_sections.aggregations

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartCollaboratorsAggregatorTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var cartCollaboratorsAggregator: CartCollaboratorsAggregator

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var retailerSubUser1: RetailerUserTester
    private lateinit var retailerSubUser2: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        retailerSubUser1 = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
            firstName = "Sub",
            lastName = "User1",
        )
        retailerSubUser2 = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
            firstName = "Sub",
            lastName = "User2",
        )

        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
    }

    @Test
    fun `cartCollaborators is empty for empty cart`() {
        val emptyCartUserTester = retailerUserTesterFactory.create()

        val result = cartCollaboratorsAggregator.computeAggregations(
            retailerToken = emptyCartUserTester.retailerToken,
            cartToken = emptyCartUserTester.cartToken,
        )

        assertThat(result.collaboratorUserTokens).isEmpty()
    }

    @Test
    fun `cartCollaborators includes main user when they have modified brand carts`() {
        retailerUserTester.addToCart(product, productOption, 10)

        val result = cartCollaboratorsAggregator.computeAggregations(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
        )

        assertThat(result.collaboratorUserTokens.single()).isEqualTo(retailerUserTester.userToken)
    }

    @Test
    fun `cartCollaborators returns subusers when multiple subusers have modified brand carts`() {
        retailerSubUser1.addToCart(product, productOption, 5)
        retailerSubUser2.addToCart(product, productOption, 3)

        val result = cartCollaboratorsAggregator.computeAggregations(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
        )

        assertThat(result.collaboratorUserTokens).containsExactlyInAnyOrder(retailerSubUser1.userToken, retailerSubUser2.userToken)
    }
}
