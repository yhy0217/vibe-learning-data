package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

object ShipmentTrackingCodeValidators {
    val byCarrier: Map<ShipmentTrackingCarrier, ShipmentTrackingCodeValidator> = mapOf(
        ShipmentTrackingCarrier.FEDEX to FedExTrackingCodeValidator,
        ShipmentTrackingCarrier.UPS to UpsTrackingCodeValidator,
        ShipmentTrackingCarrier.CANADA_POST to CanadaPostTrackingCodeValidator,
        ShipmentTrackingCarrier.DHL_ECOMMERCE to DhlEcommerceTrackingCodeValidator,
        ShipmentTrackingCarrier.DHL_EXPRESS to DhlExpressTrackingCodeValidator,
        ShipmentTrackingCarrier.PUROLATOR to PurolatorTrackingCodeValidator,
        ShipmentTrackingCarrier.USPS to UspsTrackingCodeValidator,
        ShipmentTrackingCarrier.POSTNL to PostNlTrackingCodeValidator,
        ShipmentTrackingCarrier.CANPAR to CanparTrackingCodeValidator,
        ShipmentTrackingCarrier.ROYAL_MAIL to RoyalMailTrackingCodeValidator,
        ShipmentTrackingCarrier.DPD to DpdTrackingCodeValidator,
        ShipmentTrackingCarrier.TNT to TntTrackingCodeValidator,
        ShipmentTrackingCarrier.PARCELFORCE to ParcelforceTrackingCodeValidator,
        ShipmentTrackingCarrier.EVRI to EvriTrackingCodeValidator,
        ShipmentTrackingCarrier.AUSTRALIA_POST to AustraliaPostTrackingCodeValidator,
        ShipmentTrackingCarrier.COLISSIMO to ColissimoTrackingCodeValidator,
        ShipmentTrackingCarrier.GLS to GlsTrackingCodeValidator,
        ShipmentTrackingCarrier.GSO to GlsTrackingCodeValidator,
        ShipmentTrackingCarrier.YODEL to YodelTrackingCodeValidator,
    )
}
