package com.faire.brand_page

import com.faire.api.BadRequestException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Product
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPagePreviousOrdersCheckerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var checker: LayoutBrandPagePreviousOrdersChecker

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `returns false when the retailer has no order for the brand`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        assertThat(checker.hasPreviousOrders(retailer.token, brand.token)).isFalse()
    }

    @Test
    fun `returns true when the retailer has a delivered order for the brand`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        createOrderItem(brand.token, retailer.token, OrderItem.State.DELIVERED)

        assertThat(checker.hasPreviousOrders(retailer.token, brand.token)).isTrue()
    }

    @Test
    fun `returns true for an order item that has shipped but is not yet delivered`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        createOrderItem(brand.token, retailer.token, OrderItem.State.SHIPPED)

        assertThat(checker.hasPreviousOrders(retailer.token, brand.token)).isTrue()
    }

    @Test
    fun `returns false when the only order item is still pending`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        createOrderItem(brand.token, retailer.token, OrderItem.State.WAITING_ON_ORDER)

        assertThat(checker.hasPreviousOrders(retailer.token, brand.token)).isFalse()
    }

    @Test
    fun `returns false when the ordered product is sales paused`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        createOrderItem(
            brand.token,
            retailer.token,
            OrderItem.State.DELIVERED,
            productState = Product.State.SALES_PAUSED,
        )

        assertThat(checker.hasPreviousOrders(retailer.token, brand.token)).isFalse()
    }

    @Test
    fun `returns false when the ordered product is not published`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        createOrderItem(
            brand.token,
            retailer.token,
            OrderItem.State.DELIVERED,
            productLifecycleState = Product.LifecycleState.UNPUBLISHED,
        )

        assertThat(checker.hasPreviousOrders(retailer.token, brand.token)).isFalse()
    }

    @Test
    fun `does not count orders placed with a different brand`() {
        val brand = testSetupHelper.createBrand()
        val otherBrand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        createOrderItem(otherBrand.token, retailer.token, OrderItem.State.DELIVERED)

        assertThat(checker.hasPreviousOrders(retailer.token, brand.token)).isFalse()
    }

    @Test
    fun `throws bad request for an unknown brand`() {
        val retailer = testSetupHelper.createRetailer()

        assertThatThrownBy { checker.hasPreviousOrders(retailer.token, Token.generate<BRAND>()) }
            .isInstanceOf(BadRequestException::class.java)
    }

    @Test
    fun `returns false for a retailer that is not replicated yet`() {
        val brand = testSetupHelper.createBrand()

        assertThat(checker.hasPreviousOrders(Token.generate<RETAILER>(), brand.token)).isFalse()
    }

    @Test
    fun `keeps counting an ordered product after its order item is cancelled`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brand.token)

        val orderItemToken = Token.generate<ORDER_ITEM>()

        listOf(OrderItem.State.SHIPPED, OrderItem.State.CANCELED).forEachIndexed { version, state ->
            testSetupHelper.createOrderItemEvent(
                orderItemToken = orderItemToken,
                retailerToken = retailer.token,
                productToken = product.token,
                productOptionToken = option.token,
                brandToken = brand.token,
                state = state,
                version = version.toLong(),
            )
        }

        assertThat(checker.hasPreviousOrders(retailer.token, brand.token)).isTrue()
    }

    private fun createOrderItem(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        state: OrderItem.State,
        productState: Product.State = Product.State.FOR_SALE,
        productLifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ) {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            state = productState,
            lifecycleState = productLifecycleState,
        )
        val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brandToken)

        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            productToken = product.token,
            productOptionToken = option.token,
            brandToken = brandToken,
            state = state,
        )
    }
}
