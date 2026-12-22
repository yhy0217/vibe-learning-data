package com.faire.carts.v2.cart_summary

import com.faire.api.isTooManyRequests
import com.faire.carts.v2.OrderCalculatorRpcClient
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.InternalOrderCalculatorServiceApi
import com.faire.proto.data.ProtoCalculatedOrder
import com.faire.proto.data.ProtoOrderResult
import com.faire.retrofit.FakeCall
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import retrofit2.Response

@TagProductArea(ProductArea.CART)
internal class CartSummaryCalculatedOrderRpcProducerTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val internalOrderCalculatorServiceApi = mockk<InternalOrderCalculatorServiceApi>()
    private val producer = CartSummaryCalculatedOrderRpcProducer(
        orderCalculatorRpcClient = OrderCalculatorRpcClient(internalOrderCalculatorServiceApi),
        cartSummaryOrderBodyFactory = CartSummaryOrderBodyFactory(),
    )

    @Test
    fun `returns the order-calculator result`() {
        val protoResult = ProtoOrderResult(
            mainOrder = ProtoCalculatedOrder(retailerToken = retailerToken.id, retailerCurrencyCode = "USD"),
            individualOrders = listOf(),
        )
        every {
            internalOrderCalculatorServiceApi.calculateOrder(any())
        } returns FakeCall.mock { Response.success(protoResult) }

        assertThat(produce()).isEqualTo(protoResult)
    }

    @Test
    fun `throws when the RPC call is unsuccessful`() {
        stubRpcError(code = 500, body = "boom")

        assertThatThrownBy { produce() }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("500")
            .hasMessageContaining("boom")
    }

    @Test
    fun `throws too many requests when the RPC is rate limited`() {
        stubRpcError(code = 429, body = "rate limited")

        assertThatThrownBy { produce() }.isTooManyRequests("Order-calculator RPC was rate limited")
    }

    private fun stubRpcError(code: Int, body: String) {
        every {
            internalOrderCalculatorServiceApi.calculateOrder(any())
        } returns FakeCall.mock { FakeCall.buildError<ProtoOrderResult>(body, code = code) }
    }

    private fun produce(): ProtoOrderResult {
        return producer.produce(
            cartToken = Token.generate<CART>(),
            eligibleAndAdditionalCartItems = EligibleAndAdditionalCartItems(listOf(), listOf()),
            brandsByToken = mapOf(),
            insiderBenefitsByBrandToken = mapOf(),
            shippingAddressToken = null,
            instrumentLinkToken = null,
            requestedShipDatesByBrandToken = mapOf(),
            promoCodes = listOf(),
            estimateShipping = false,
            displayCurrency = CurrencyUnit.EUR,
            isDutiesTaxesFeesRefreshEnabled = false,
            isSideCart = false,
            requestedBrandTokens = listOf(),
        )
    }
}
