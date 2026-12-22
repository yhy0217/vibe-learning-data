package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.proto.AddOrIncrementCartItemsRequest.IncrementItem
import com.faire.carts.proto.AddOrIncrementCartItemsResponse
import com.faire.carts.proto.SessionlessAddOrIncrementCartItemsRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.S2sGrpcCartsServiceClientFactory
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.carts.CartItemV2
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SessionlessAddOrIncrementCartItemsActionTest {
    @MiskTestModule
    private val module = ReusableModules.combine(
        TestCartsAppModule(),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var s2sGrpcClientFactory: S2sGrpcClientFactory

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var configVars: ConfigVars

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
    }

    @Test
    fun `caller without a session can add and increment items`() {
        addOrIncrement(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand.token.id,
                    productToken = product.token.id,
                    productOptionToken = productOption.token.id,
                    quantityIncrease = 1,
                ),
            ),
        )
        with(retailerCartItems().single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptionToken).isEqualTo(productOption.token.id)
            assertThat(quantity).isEqualTo(1)
        }

        addOrIncrement(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand.token.id,
                    productToken = product.token.id,
                    productOptionToken = productOption.token.id,
                    quantityIncrease = 2,
                ),
            ),
        )
        assertThat(retailerCartItems().single().quantity).isEqualTo(3)
    }

    private fun retailerCartItems(): List<CartItemV2> {
        return retailerUser.getCart(brandTokens = listOf(brand.token)).getAllCartItems()
    }

    private fun addOrIncrement(
        cartToken: Token<CART>,
        items: List<IncrementItem>,
    ): AddOrIncrementCartItemsResponse {
        return S2sGrpcCartsServiceClientFactory.create(
            s2sGrpcClientFactory = s2sGrpcClientFactory,
            jettyService = jettyService,
            configVars = configVars,
            callingServiceName = "backend",
        )
            .SessionlessAddOrIncrementCartItems()
            .executeBlocking(
                SessionlessAddOrIncrementCartItemsRequest(
                    cartToken = cartToken.id,
                    items = items,
                ),
            )
    }
}
