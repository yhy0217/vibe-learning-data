package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentProductIdentifier
import com.faire.shipping.fulfillment.service.PrepackSkuResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobOrderRequestConverter.Companion.TESTER_PRODUCT_REFERENCE_ID_PREFIX
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType

/**
 * Maps products of a shipped ShipBob shipment to [ShippedFulfillmentProductIdentifier]s, applying the rules shared by
 * the order.shipped webhook handler and the reconciliation flow: `pack-<vendor match token>` reference IDs map to
 * prepack vendor matches, tester reference IDs are prefixed with [TESTER_PRODUCT_REFERENCE_ID_PREFIX], quantity is the
 * sum over the product's inventory items, and products without a reference ID (e.g. promo items added directly in
 * ShipBob) are dropped.
 */
internal object ShipbobShippedProductMapper {

    internal data class ShipbobShippedProduct(
        val referenceId: String?,
        val inventoryItemQuantities: List<Long>,
    )

    fun toShippedFulfillmentProductIdentifiers(
        products: List<ShipbobShippedProduct>,
    ): List<ShippedFulfillmentProductIdentifier> {
        return products.mapNotNull { product ->
            val referenceId = product.referenceId ?: return@mapNotNull null
            val quantity = product.inventoryItemQuantities.sum()
            val prepackVendorMatchToken = PrepackSkuResolver.parseVendorMatchToken(referenceId)
            if (prepackVendorMatchToken != null) {
                return@mapNotNull ShippedFulfillmentProductIdentifier(
                    quantity = quantity,
                    prepackVendorMatchToken = prepackVendorMatchToken,
                )
            }
            val isTester = referenceId.startsWith(TESTER_PRODUCT_REFERENCE_ID_PREFIX)
            val productOptionTokenId = if (isTester) {
                referenceId.removePrefix(TESTER_PRODUCT_REFERENCE_ID_PREFIX)
            } else {
                referenceId
            }
            ShippedFulfillmentProductIdentifier(
                productOptionToken = productOptionTokenId.toToken<PRODUCT_OPTION>(),
                quantity = quantity,
                itemType = if (isTester) FulfillmentRequestItemType.TESTER else FulfillmentRequestItemType.REGULAR,
            )
        }
    }
}
