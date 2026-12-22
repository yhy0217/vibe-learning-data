package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.UpdateCartRequestV2
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartByBrandCartStateTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `retailers can fetch only active or only saved for later brand carts`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get().build(brand1)

        val brand2 = testSetupHelper.createBrand()
        val product2 = productBuilderProvider.get().build(brand2)

        val brand3 = testSetupHelper.createBrand()
        val product3 = productBuilderProvider.get().build(brand3)

        val brand4 = testSetupHelper.createBrand()
        val product4 = productBuilderProvider.get().build(brand4)

        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product1, product2, product3, product4)

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand4.token.id,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val allBrandCartsResponse = retailerUserTester.getCart(cartToken)
        val savedForLaterBrandCartsResponse = retailerUserTester.getCart(cartToken, savedForLater = true)
        val activeBrandCartsResponse = retailerUserTester.getCart(cartToken, savedForLater = false)

        assertThat(allBrandCartsResponse.brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(
            brand1.token.id,
            brand2.token.id,
            brand3.token.id,
            brand4.token.id,
        )
        assertThat(activeBrandCartsResponse.brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(
            brand1.token.id,
            brand2.token.id,
            brand3.token.id,
        )
        assertThat(savedForLaterBrandCartsResponse.brandCarts.single().brandToken).isEqualTo(brand4.token.id)
    }

    @Test
    fun `fetching brand carts of specific state with no brand carts in that state fetches no brand carts`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)

        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product)

        assertThat(retailerUserTester.getCart(cartToken, savedForLater = true).brandCarts).isEmpty()
        assertThat(retailerUserTester.getCart(cartToken, savedForLater = false).brandCarts.single().brandToken).isEqualTo(
            brand.token.id,
        )
    }

    @Test
    fun `filtering by brand carts by specific state is ignored if specific brand tokens are specified`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get().build(brand1)

        val brand2 = testSetupHelper.createBrand()
        val product2 = productBuilderProvider.get().build(brand2)

        val brand3 = testSetupHelper.createBrand()
        val product3 = productBuilderProvider.get().build(brand3)

        val brand4 = testSetupHelper.createBrand()
        val product4 = productBuilderProvider.get().build(brand4)

        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product1, product2, product3, product4)

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand4.token.id,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val allBrandCartsResponse = retailerUserTester.getCart(cartToken)
        val activeBrandCartsResponse = retailerUserTester.getCart(cartToken, savedForLater = false)
        val activeBrandCartsWithBrandTokenFilterResponse = retailerUserTester.getCart(
            cartToken,
            savedForLater = false,
            brandTokens = listOf(brand1.token, brand2.token, brand4.token),
        )

        assertThat(allBrandCartsResponse.brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(
            brand1.token.id,
            brand2.token.id,
            brand3.token.id,
            brand4.token.id,
        )
        assertThat(activeBrandCartsResponse.brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(
            brand1.token.id,
            brand2.token.id,
            brand3.token.id,
        )
        assertThat(activeBrandCartsWithBrandTokenFilterResponse.brandCarts.map { it.brandToken }).containsExactlyInAnyOrder(
            brand1.token.id,
            brand2.token.id,
            brand4.token.id,
        )
    }

    @Test
    fun `retailers who update state of brand cart can fetch it when filtering for brand carts of new state`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)

        val cartToken = retailerUserTester.cartToken
        retailerUserTester.addToCart(product)

        assertThat(retailerUserTester.getCart(cartToken, savedForLater = false).brandCarts.single().brandToken).isEqualTo(
            brand.token.id,
        )
        assertThat(retailerUserTester.getCart(cartToken, savedForLater = true).brandCarts).isEmpty()

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        assertThat(retailerUserTester.getCart(cartToken, savedForLater = false).brandCarts).isEmpty()
        assertThat(retailerUserTester.getCart(cartToken, savedForLater = true).brandCarts.single().brandToken).isEqualTo(
            brand.token.id,
        )
    }
}
