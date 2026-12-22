package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentRequestService
import com.faire.shipping.fulfillment.service.ParsedFulfillmentItem
import com.faire.shipping.proto.FulfillmentItem
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.ValidateFulfillmentRequestReadyRpcRequest
import com.faire.shipping.proto.ValidateFulfillmentRequestReadyRpcResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ValidateFulfillmentRequestReadyRPCActionTest {
    private val service = mockk<FulfillmentRequestService>()
    private val action = ValidateFulfillmentRequestReadyRPCAction(service)

    @Test
    fun `returns ready when all product options are mapped for the requested vendor`() {
        val option = Token.generate<PRODUCT_OPTION>()
        every {
            service.findUnmappedProductOptionTokens(listOf(option), FulfillmentVendor.SHIPBOB)
        } returns listOf()

        assertThat(
            action.ValidateFulfillmentRequestReady(
                ValidateFulfillmentRequestReadyRpcRequest(
                    productOptionTokens = listOf(option.id),
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                ),
            ),
        ).isEqualTo(ValidateFulfillmentRequestReadyRpcResponse(isReady = true))
    }

    @Test
    fun `defaults to ShipBob and returns only unmapped option tokens`() {
        val mappedOption = Token.generate<PRODUCT_OPTION>()
        val unmappedOption = Token.generate<PRODUCT_OPTION>()
        every {
            service.findUnmappedProductOptionTokens(listOf(mappedOption, unmappedOption), FulfillmentVendor.SHIPBOB)
        } returns listOf(unmappedOption)

        assertThat(
            action.ValidateFulfillmentRequestReady(
                ValidateFulfillmentRequestReadyRpcRequest(
                    productOptionTokens = listOf(mappedOption.id, unmappedOption.id),
                ),
            ),
        ).isEqualTo(
            ValidateFulfillmentRequestReadyRpcResponse(
                isReady = false,
                unmappedProductOptionTokens = listOf(unmappedOption.id),
            ),
        )
    }

    @Test
    fun `checks readiness using parsed fulfillment items when provided`() {
        val option = Token.generate<PRODUCT_OPTION>()
        val parsedItem = ParsedFulfillmentItem(productOptionToken = option, quantity = 1L)
        every {
            service.findUnmappedProductOptionTokensForItems(listOf(parsedItem), FulfillmentVendor.SHIPBOB)
        } returns listOf()

        assertThat(
            action.ValidateFulfillmentRequestReady(
                ValidateFulfillmentRequestReadyRpcRequest(
                    fulfillmentItems = listOf(FulfillmentItem(productOptionToken = option.id, quantity = parsedItem.quantity)),
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                ),
            ),
        ).isEqualTo(ValidateFulfillmentRequestReadyRpcResponse(isReady = true))
    }

    @Test
    fun `fails when fulfillmentVendor is UNKNOWN`() {
        val option = Token.generate<PRODUCT_OPTION>()

        assertThatThrownBy {
            action.ValidateFulfillmentRequestReady(
                ValidateFulfillmentRequestReadyRpcRequest(
                    productOptionTokens = listOf(option.id),
                    fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                ),
            )
        }.isBadRequest("fulfillmentVendor must not be UNKNOWN")
    }

    @Test
    fun `fails when both product option tokens and fulfillment items are empty`() {
        assertThatThrownBy {
            action.ValidateFulfillmentRequestReady(ValidateFulfillmentRequestReadyRpcRequest())
        }.isBadRequest("Either productOptionTokens or fulfillmentItems must not be empty")
    }

    @Test
    fun `fails when both product option tokens and fulfillment items are set`() {
        val option = Token.generate<PRODUCT_OPTION>()

        assertThatThrownBy {
            action.ValidateFulfillmentRequestReady(
                ValidateFulfillmentRequestReadyRpcRequest(
                    productOptionTokens = listOf(option.id),
                    fulfillmentItems = listOf(FulfillmentItem(productOptionToken = option.id, quantity = 1L)),
                ),
            )
        }.isBadRequest("Cannot specify both productOptionTokens and fulfillmentItems")
    }
}
