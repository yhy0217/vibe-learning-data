package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.UpdateRequestCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.FakeInternalImageServiceApi
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.retailers.internal_service.InternalImage
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CreateNewBrandInvoiceCartItemsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Test
    fun `adds an item to an existing BrandCart`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUser.addToCart(product1, productOption1)
        val response = retailerUser.createNewBrandInvoiceCartItems(
            listOf(
                UpdateRequestCartItem(
                    productOptionToken = productOption2.token.id,
                    quantity = 1L,
                ),
            ),
        )

        assertThat(response.itemTokens.single()).isNotNull()
        with(retailerUser.getCart()) {
            assertThat(brandCarts.single().cartItems).hasSize(2)
            assertThat(brandCarts.single().cartItems.map { (_, item) -> item.productOptionToken!! })
                .containsExactlyInAnyOrder(productOption1.token.id, productOption2.token.id)
        }
    }

    @Test
    fun `fails if the item already exists`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption, includesTester = false)
        assertThrows<Error> {
            retailerUser.createNewBrandInvoiceCartItems(
                listOf(
                    UpdateRequestCartItem(
                        productOptionToken = productOption.token.id,
                        quantity = 1L,
                        includesTester = true,
                    ),
                ),
            )
        }
    }

    @Test
    fun `rejects an IMAGE customization whose file another retailer uploaded`() {
        val retailerUser = retailerUserTesterFactory.create()
        val otherRetailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.IMAGE,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = listOf(),
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val fileToken = Token.generate<IMAGE>()
        internalImageServiceApi.images[fileToken] = InternalImage(
            token = fileToken.id,
            version = 0,
            url = "https://cdn.faire.com/images/${fileToken.id}.png",
            ownerUserToken = otherRetailerUser.userToken.id,
        )

        assertThatThrownBy {
            retailerUser.createNewBrandInvoiceCartItems(
                listOf(
                    UpdateRequestCartItem(
                        productOptionToken = productOption.token.id,
                        quantity = 1L,
                        customizations = listOf(
                            ItemCustomization(
                                productCustomizationToken = customizationToken.id,
                                type = CustomizationType.IMAGE,
                                value_ = "",
                                fileToken = fileToken.id,
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest()
    }
}
