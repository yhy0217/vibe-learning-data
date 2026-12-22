package com.faire.shipments.shipment_tracking

import com.faire.common.removeAllWhitespaces
import com.faire.common.stripToAlphaNumeric
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.toShipmentTrackingCarrier

private const val DHL_TRACKING_URL_TEMPLATE = "https://www.dhl.com/tracking?tracking-id=%s"

/**
 * Static carrier reference data for tracking a shipment through a third-party (ie. carrier-specific) tracking page.
 */
object ThirdPartyShipmentTrackingResolver {
    private val carrierToThirdPartyTrackingDetails = listOf(
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.AUSTRALIA_POST,
            thirdPartyUrlTemplate = "https://auspost.com.au/mypost/beta/track/details/%s",
            brandProvidedCarrierNameLike = "australiapost",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.ROYAL_MAIL,
            thirdPartyUrlTemplate = "https://www.royalmail.com/track-your-item#/tracking-results/%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.DHL_ECOMMERCE,
            thirdPartyUrlTemplate = DHL_TRACKING_URL_TEMPLATE,
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.DHL_EXPRESS,
            thirdPartyUrlTemplate = DHL_TRACKING_URL_TEMPLATE,
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.COLISSIMO,
            thirdPartyUrlTemplate = "https://www.laposte.fr/outils/track-a-parcel?code=%s",
            brandProvidedCarrierNameLike = "colissimo",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.GSO,
            thirdPartyUrlTemplate = "https://gls-group.eu/EU/en/parcel-tracking?match=%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.GLS,
            thirdPartyUrlTemplate = "https://gls-group.eu/EU/en/parcel-tracking?match=%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.POSTNL,
            thirdPartyUrlTemplate = "https://tracking.postnl.nl/track-and-trace/?barcode=%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.PARCELFORCE,
            thirdPartyUrlTemplate = "https://www.parcelforce.com/track-trace?trackNumber=%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.EVRI,
            thirdPartyUrlTemplate = "https://www.evri.com/track#/parcel/%s/details",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.YODEL,
            thirdPartyUrlTemplate = "https://www.yodel.co.uk/track?parcel_id=%s",
            brandProvidedCarrierNameLike = "yodel",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.ONTRAC,
            thirdPartyUrlTemplate = "https://www.ontrac.com/tracking/?number=%s",
            brandProvidedCarrierNameLike = "ontrac",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.VEHO,
            thirdPartyUrlTemplate = "https://track.veho.com/track/%s",
            brandProvidedCarrierNameLike = "veho",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.BETTER_TRUCKS,
            thirdPartyUrlTemplate = "https://tracking.bettertrucks.com/tracking?trackingNumber=%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.AMAZON_SHIPPING,
            thirdPartyUrlTemplate = "https://track.amazon.com/tracking/%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.UPS,
            thirdPartyUrlTemplate = "https://www.ups.com/track?tracknum=%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.FEDEX,
            thirdPartyUrlTemplate = "https://www.fedex.com/fedextrack/?trknbr=%s",
        ),
        ThirdPartyShipmentTrackingDetails(
            shipmentTrackingCarrier = ShipmentTrackingCarrier.USPS,
            thirdPartyUrlTemplate = "https://tools.usps.com/go/TrackConfirmAction?qtc_tLabels1=%s",
        ),
    )

    /**
     * Maps a carrier to its third-party tracking URL template. Each template includes a "%s" format specifier to allow
     * the tracking code to be inserted; prefer [resolveThirdPartyTrackingUrl] over formatting a template by hand.
     */
    val carrierToThirdPartyTrackingUrlMap: Map<ShipmentTrackingCarrier, String> = carrierToThirdPartyTrackingDetails
        .associate { it.shipmentTrackingCarrier to it.thirdPartyUrlTemplate }

    private val normalizedBrandProvidedNameToCarrier: Map<String, ShipmentTrackingCarrier> =
        carrierToThirdPartyTrackingDetails.mapNotNull { details ->
            details.brandProvidedCarrierNameLike?.let { it to details.shipmentTrackingCarrier }
        }.toMap()

    /**
     * Returns the carrier-specific tracking URL for [trackingCode], or `null` if we don't track [carrier] through a
     * third-party page.
     */
    fun resolveThirdPartyTrackingUrl(carrier: ShipmentTrackingCarrier?, trackingCode: String): String? {
        return carrierToThirdPartyTrackingUrlMap[carrier]?.format(trackingCode)
    }

    fun normalizeToShipmentTrackingCarrier(carrier: ShipmentCarrier?): ShipmentTrackingCarrier? =
        if (carrier in ShipmentCarrier.upsFamilyCarriers) {
            ShipmentTrackingCarrier.UPS
        } else {
            carrier?.toShipmentTrackingCarrier()
        }

    /**
     * EasyPost can misidentify the carrier for a shipment, ex. they currently classify all Colissimo shipments as being
     * handled by Royal Mail. So, we need to check the brand-provided carrier in these cases. This resolves a
     * `Shipment.brandProvidedShippingProviderName` to a [ShipmentTrackingCarrier], normalizing the brand-provided
     * string so that all of "Australia Post", "AustraliaPost", "australia post", etc. match.
     */
    fun resolveCarrierFromBrandProvidedName(brandProvidedCarrierName: String?): ShipmentTrackingCarrier? {
        val normalized = brandProvidedCarrierName?.lowercase()?.removeAllWhitespaces()?.stripToAlphaNumeric()
        return normalizedBrandProvidedNameToCarrier[normalized]
    }

    /**
     * Holds the information required to enable tracking a shipment through a third-party carrier's URL.
     */
    private data class ThirdPartyShipmentTrackingDetails(
        val shipmentTrackingCarrier: ShipmentTrackingCarrier,
        /**
         * The third-party tracking URL which includes a "%s" format specifier to allow the tracking code to be inserted.
         */
        val thirdPartyUrlTemplate: String,
        /**
         * A string to compare against if the carrier needs to be determined from the
         * `Shipment.brandProvidedShippingProviderName`.
         * */
        val brandProvidedCarrierNameLike: String? = null,
    )
}
