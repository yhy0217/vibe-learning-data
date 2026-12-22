package com.faire.vendor.easypost

import com.faire.proto.easypost.EasyPostShipment.Options.CarrierOptions
import com.faire.proto.easypost.EasyPostShipment.Options.CarrierOptions.UpsOptions

object EasyPostCarrierOptions {
    private const val UPS_CONSIGNEE_TYPE_BUSINESS = "business"

    /**
     * Carrier options attached to every EasyPost create-order request. EasyPost only applies each
     * carrier's options to that carrier, so it is safe to send these on all shipments regardless of
     * which carrier is ultimately selected.
     *
     * Today this only marks the UPS consignee as a business (Faire wholesale shipments are B2B) to
     * satisfy UPS's B2B/B2C requirements. Add options for other carriers here as they are needed.
     */
    val DEFAULT_CARRIER_OPTIONS: CarrierOptions = CarrierOptions(
        ups = UpsOptions(consignee_type = UPS_CONSIGNEE_TYPE_BUSINESS),
    )
}
