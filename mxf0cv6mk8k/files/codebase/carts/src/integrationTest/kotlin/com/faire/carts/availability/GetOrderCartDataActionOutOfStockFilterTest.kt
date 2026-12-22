package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.CreateBrandInvoiceCartAction
import com.faire.carts.actions.CreateCartAction
import com.faire.carts.persistence.CartQueries
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.proto.CreateCartRequest
import com.faire.carts.proto.GetOrderCartDataResponse
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetOrderCartDataActionOutOfStockFilterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var createCartAction: CreateCartAction

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var oosProduct: TestSetupProduct

    @BeforeEach
    fun setup() {
        val setup = outOfStockCartItemTestSetup.create()

        retailerUser = setup.retailerUser
        brand = setup.brand
        oosProduct = setup.product
    }

    @Test
    @RunJobs
    fun `GetOrderCartDataAction excludes OOS items when toggle is on`() {
        with(getOrderCartData()) {
            assertThat(cart!!.items).isEmpty()
            assertThat(items).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `GetOrderCartDataAction includes out-of-stock and deleted items for brand-invoice carts`() {
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)
        brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = oosProduct.productEvent,
            productOption = oosProduct.options.single(),
            isForBrandInvoice = true,
        )

        assertProductInOrderCartData(cartToken = cartToken)
        testSetupHelper.updateProductOption(token = oosProduct.options.single().token) {
            it.copy(lifecycleState = SOFT_DELETED)
        }
        assertProductInOrderCartData(cartToken = cartToken)
    }

    @Test
    @RunJobs
    fun `GetOrderCartDataAction includes out-of-stock and deleted items for purchase-order carts`() {
        val purchaseOrderCartToken = createCartAction.CreateCart(
            CreateCartRequest(
                retailerToken = retailerUser.retailerToken.id,
            ),
        ).token!!.toToken<CART>()
        retailerUser.updateCart(
            request = UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productToken = oosProduct.token.id,
                        productOptionToken = oosProduct.options.single().token.id,
                        brandToken = brand.token.id,
                        quantity = 5,
                    ),
                ),
            ),
            cartToken = purchaseOrderCartToken,
        )
        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, purchaseOrderCartToken)
            dbCart.isForPurchaseOrder = true
        }

        assertProductInOrderCartData(cartToken = purchaseOrderCartToken)
        testSetupHelper.updateProductOption(token = oosProduct.options.single().token) {
            it.copy(lifecycleState = SOFT_DELETED)
        }
        assertProductInOrderCartData(cartToken = purchaseOrderCartToken)
    }

    @Test
    @RunJobs
    fun `GetOrderCartDataAction excludes deleted items without failing validation`() {
        testSetupHelper.setProductOptionAvailableQuantity(
            productOptionEvent = oosProduct.options.single(),
            availableQuantity = InventoryQuantity.Quantity(oosProduct.unitMultiplier),
        )
        testSetupHelper.updateProductOption(token = oosProduct.options.single().token) {
            it.copy(lifecycleState = SOFT_DELETED)
        }

        with(getOrderCartData()) {
            assertThat(cart!!.items).isEmpty()
            assertThat(items).isEmpty()
            assertThat(failureReason).isNull()
            assertThat(failedBrandTokens).isEmpty()
            assertThat(failureMessageKey).isNull()
        }
    }

    private fun assertProductInOrderCartData(cartToken: Token<CART>) {
        with(retailerUser.getOrderCartData(cartToken = cartToken, brandTokens = listOf(brand.token))) {
            assertThat(cart!!.items.map { it.productToken!! }).containsExactly(oosProduct.token.id)
            assertThat(items.map { it.cartItem!!.productToken!! }).containsExactly(oosProduct.token.id)
        }
    }

    private fun getOrderCartData(): GetOrderCartDataResponse {
        return retailerUser.getOrderCartData(
            cartToken = retailerUser.cartToken,
            brandTokens = listOf(brand.token),
        )
    }
}
