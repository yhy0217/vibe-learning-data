package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentTrackingSyncChecker @Inject constructor(
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
) {
    fun isEnabled(brandToken: Token<BRAND>): Boolean {
        return fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configType = FulfillmentConfigType.SHIPMENT_TRACKING_SYNC,
        )
    }
}
