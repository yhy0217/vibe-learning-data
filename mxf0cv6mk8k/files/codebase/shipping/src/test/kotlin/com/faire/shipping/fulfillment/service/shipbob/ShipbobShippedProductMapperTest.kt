package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShippedProductMapper.ShipbobShippedProduct
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_OPTION_TOKEN_ID = "po_aaaabbbbcc"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShippedProductMapperTest {

    @Test
    fun `maps regular product with quantity summed across inventory items`() {
        val identifiers = ShipbobShippedProductMapper.toShippedFulfillmentProductIdentifiers(
            listOf(
                ShipbobShippedProduct(
                    referenceId = PRODUCT_OPTION_TOKEN_ID,
                    inventoryItemQuantities = listOf(2L, 3L),
                ),
            ),
        )

        with(identifiers.single()) {
            assertThat(productOptionToken).isEqualTo(PRODUCT_OPTION_TOKEN_ID.toToken<PRODUCT_OPTION>())
            assertThat(quantity).isEqualTo(5L)
            assertThat(itemType).isEqualTo(FulfillmentRequestItemType.REGULAR)
        }
    }

    @Test
    fun `maps pack product to its prepack vendor match token with quantity summed across inventory items`() {
        val expectedVendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val identifiers = ShipbobShippedProductMapper.toShippedFulfillmentProductIdentifiers(
            listOf(
                ShipbobShippedProduct(
                    referenceId = "pack-${expectedVendorMatchToken.id}",
                    inventoryItemQuantities = listOf(2L, 1L),
                ),
            ),
        )

        with(identifiers.single()) {
            assertThat(productOptionToken).isNull()
            assertThat(prepackVendorMatchToken).isEqualTo(expectedVendorMatchToken)
            assertThat(quantity).isEqualTo(3L)
            assertThat(itemType).isEqualTo(FulfillmentRequestItemType.REGULAR)
        }
    }

    @Test
    fun `maps tester product by stripping the tester prefix`() {
        val identifiers = ShipbobShippedProductMapper.toShippedFulfillmentProductIdentifiers(
            listOf(
                ShipbobShippedProduct(
                    referenceId = "tester-$PRODUCT_OPTION_TOKEN_ID",
                    inventoryItemQuantities = listOf(1L),
                ),
            ),
        )

        with(identifiers.single()) {
            assertThat(productOptionToken).isEqualTo(PRODUCT_OPTION_TOKEN_ID.toToken<PRODUCT_OPTION>())
            assertThat(quantity).isEqualTo(1L)
            assertThat(itemType).isEqualTo(FulfillmentRequestItemType.TESTER)
        }
    }

    @Test
    fun `drops products without a reference ID`() {
        val identifiers = ShipbobShippedProductMapper.toShippedFulfillmentProductIdentifiers(
            listOf(
                ShipbobShippedProduct(referenceId = null, inventoryItemQuantities = listOf(4L)),
                ShipbobShippedProduct(referenceId = PRODUCT_OPTION_TOKEN_ID, inventoryItemQuantities = listOf(1L)),
            ),
        )

        assertThat(identifiers.single().productOptionToken).isEqualTo(PRODUCT_OPTION_TOKEN_ID.toToken<PRODUCT_OPTION>())
    }

    @Test
    fun `returns empty list when no product has a reference ID`() {
        val identifiers = ShipbobShippedProductMapper.toShippedFulfillmentProductIdentifiers(
            listOf(ShipbobShippedProduct(referenceId = null, inventoryItemQuantities = listOf(1L))),
        )

        assertThat(identifiers).isEmpty()
    }

    @Test
    fun `maps product with no inventory items to zero quantity`() {
        val identifiers = ShipbobShippedProductMapper.toShippedFulfillmentProductIdentifiers(
            listOf(ShipbobShippedProduct(referenceId = PRODUCT_OPTION_TOKEN_ID, inventoryItemQuantities = listOf())),
        )

        assertThat(identifiers.single().quantity).isEqualTo(0L)
    }
}
