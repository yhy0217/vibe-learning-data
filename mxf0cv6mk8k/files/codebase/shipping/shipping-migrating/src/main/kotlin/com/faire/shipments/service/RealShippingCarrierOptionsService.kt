package com.faire.shipments.service

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.stripToAlphaNumeric
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.RetailerPalletPreference
import com.faire.proto.data.Shipment.ShipmentType
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShippingCarrier
import com.faire.proto.shipping.api.ShippingCarrierOption
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.allowsPalletShipments
import com.faire.shipments.shipment_tracking.extensions.hasShipmentCarrier
import com.faire.shipments.third_party_billing.ThirdPartyBillingProfileService
import com.faire.shipments.toShipmentTrackingCarrier
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class RealShippingCarrierOptionsService @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val thirdPartyBillingProfileService: ThirdPartyBillingProfileService,
) : ShippingCarrierOptionsService {

  /* Get ShipmentTrackingCarrier from the shipping carrier selection enum entry name
    * If ShipmentTrackingCarrier is not found, try to find it by matching against ShipmentCarrier.easypostName
    * This could potentially occur when the user enters the carrier name manually
   */
    override fun getShipmentTrackingCarrier(carrierSelectionName: String): ShipmentTrackingCarrier? {
        val shipmentTrackingCarrier = ShipmentTrackingCarrier.entries
            .firstOrNull { it.name.equals(carrierSelectionName, true) }

        if (shipmentTrackingCarrier == null) {
            val shipmentCarrier = ShipmentCarrier.fromEasyPostString(carrierSelectionName.stripToAlphaNumeric())

            return shipmentCarrier?.toShipmentTrackingCarrier()
        }

        return shipmentTrackingCarrier
    }

    override fun getBrandShippingCarrierOptions(
        brandToken: Token<BRAND>?,
        shipFromCountry: Country?,
    ): List<ShippingCarrierOption> {
        val standardCarrierOptions = ShipmentCarrier.getStandardCarrierOptions(
            shipFromCountry = shipFromCountry,
            stringTranslator = stringTranslator,
        )
        if (shipFromCountry == null || brandToken == null) {
            return standardCarrierOptions
        }

        val thirdPartyBillingCarrierOptions = getThirdPartyBillingCarrierOptions(
            brandToken = brandToken,
        )
        return thirdPartyBillingCarrierOptions + standardCarrierOptions
    }

    override fun getAdditionalSoyoCarrierOptions(shipFromCountry: Country?): List<ShippingCarrierOption> {
        return ShipmentCarrier.getAdditionalSoyoCarrierOptions(
            shipFromCountry = shipFromCountry,
            stringTranslator = stringTranslator,
        )
    }

    override fun getPalletShippingCarrierOptions(
        brandToken: Token<BRAND>,
        isBrandPalletShippingEligible: Boolean,
        loadRetailerPalletPreference: () -> RetailerPalletPreference?,
    ): List<ShippingCarrierOption> {
        if (!isBrandPalletShippingEligible) return listOf()

        val retailerPalletPreference = runCatching(loadRetailerPalletPreference).getOrElse { throwable ->
            logger.warn(
                throwable,
                "Omitting pallet carrier options because the retailer pallet preference lookup failed",
                mapOf("brandToken" to brandToken.id),
            )
            return listOf()
        }
        if (!retailerPalletPreference.allowsPalletShipments()) return listOf()

        return ShipmentCarrier.getPalletCarrierOptions(stringTranslator)
    }

    private fun getThirdPartyBillingCarrierOptions(
        brandToken: Token<BRAND>,
    ): List<ShippingCarrierOption> {
        val activeThirdPartyBillingProfiles = thirdPartyBillingProfileService.getActiveThirdPartyBillingProfiles(brandToken)
        if (activeThirdPartyBillingProfiles.isEmpty()) return listOf()

        val hasFedexThirdPartyBilling = activeThirdPartyBillingProfiles.hasShipmentCarrier(ShipmentCarrier.FEDEX)
        val hasUpsThirdPartyBilling = activeThirdPartyBillingProfiles.hasShipmentCarrier(ShipmentCarrier.UPS)

        val thirdPartyBillingUps = if (hasUpsThirdPartyBilling) {
            ShippingCarrierOption(
                shippingCarrier = ShippingCarrier(
                    shippingCarrierType = ShipmentTrackingCarrier.UPS,
                    shippingCarrierLabel = stringTranslator.get("ship_on_your_own.carrier_option_label_3pb.ups"),
                    shipmentTypes = listOf(ShipmentType.PARCEL),
                ),
                isThirdPartyBilling = true,
            )
        } else {
            null
        }
        val thirdPartyBillingFedex = if (hasFedexThirdPartyBilling) {
            ShippingCarrierOption(
                shippingCarrier = ShippingCarrier(
                    shippingCarrierType = ShipmentTrackingCarrier.FEDEX,
                    shippingCarrierLabel = stringTranslator.get("ship_on_your_own.carrier_option_label_3pb.fedex"),
                    shipmentTypes = listOf(ShipmentType.PARCEL),
                ),
                isThirdPartyBilling = true,
            )
        } else {
            null
        }
        return listOfNotNull(thirdPartyBillingFedex, thirdPartyBillingUps)
    }
}
