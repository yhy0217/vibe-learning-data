package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentListPage
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentPageLister @Inject constructor(
    private val fulfillmentAuthenticationService: FulfillmentAuthenticationService,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
) {
    fun listPageOrNull(
        brandToken: Token<BRAND>,
        page: Int,
        vendorStatuses: List<String>? = null,
        vendorIds: List<String>? = null,
    ): FulfillmentInboundShipmentListPage? {
        return if (fulfillmentAuthenticationService.getAccessToken(brandToken, FulfillmentVendor.SHIPBOB) == null) {
            null
        } else {
            fulfillmentVendorClient.listInboundShipments(
                brandToken = brandToken,
                page = page,
                vendorIds = vendorIds,
                vendorStatuses = vendorStatuses,
            )
        }
    }
}
