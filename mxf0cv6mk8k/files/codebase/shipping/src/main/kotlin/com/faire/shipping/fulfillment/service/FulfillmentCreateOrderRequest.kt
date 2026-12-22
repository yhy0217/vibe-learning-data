package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import org.joda.time.DateTime

/*
 * This is intended to be a unified interface for creating fulfillment orders
 * across different fulfillment providers. It is not representative of any particular
 * provider's API, but rather a common structure that can be mapped to various provider-specific
 * create order requests through conversion functions/classes.
 */
data class FulfillmentCreateOrderRequest(
    val fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    val fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    val totalOrderValue: FaireMoney,
    val startFulfillmentAt: DateTime,
    val items: List<FulfillmentCreateOrderItem>,
    val shippingAddress: Address,
    val sourceOrderReferenceId: String?,
    val recipientName: String? = null,
    val orderTags: List<String> = listOf(),
)

data class FulfillmentCreateOrderItem(
    val productOptionToken: Token<PRODUCT_OPTION>? = null,
    val quantity: Long,
    val itemType: FulfillmentRequestItemType,
    val prepackVendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>? = null,
) {
    init {
        require((productOptionToken == null) != (prepackVendorMatchToken == null)) {
            "Exactly one of productOptionToken or prepackVendorMatchToken must be set"
        }
        require(prepackVendorMatchToken == null || itemType == FulfillmentRequestItemType.REGULAR) {
            "Prepack items must have itemType REGULAR, but was $itemType"
        }
    }
}
