package com.faire.shipments.purchase

import com.faire.core.email.EmailAddress
import com.faire.proto.data.FaireMoney
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.ShippingLabelPreferences.ShippingLabelSize
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.shipping_rates.data.CustomsItemData
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

data class GetShippingRatesRequest(
    // Addresses & parcels
    val validatedAddresses: ValidatedAddresses,
    val parcels: List<Parcel>,

    // Customs & content
    val customsItems: List<CustomsItemData>,
    val contentInfo: ShipmentContentInfo,

    // Order context
    val orderContext: OrderShippingContext,
    val isInternalShipment: Boolean,

    // Pricing & carrier config
    val pricingConfig: ShipmentPricingConfig,

    // Preferences
    val shippingPreferences: ShippingPreferences = ShippingPreferences(),
)

data class GetShippingRatesResponse(
    val rates: List<ShippingRateInfo>,
    val carrierMessages: List<CarrierMessage> = listOf(),
)

data class ShipmentContentInfo(
    val containsAlcohol: Boolean,
    val containsFoodAndBeverageProducts: Boolean,
)

data class ShipmentPricingConfig(
    val dutiesTaxesAndFeesBilledTo: DutiesBillTo,
)

enum class DutiesBillTo {
    FAIRE,
    RETAILER,
}

data class OrderShippingContext(
    val externalReference: String,
    val currency: CurrencyUnit,
    val shipperInformation: ShipmentPurchaserInformation,
    val receiverInformation: ShipmentReceiverInformation,
    val currencyConversionDateTime: DateTime? = null,
    val invoiceNumber: String? = null,
    val contentDescription: String? = null,
    val isFreeShipping: Boolean = false,
)

data class ShipmentPurchaserInformation(
    val userIdentifier: String,
    val eori: String? = null,
    val vat: String? = null,
    val contactEmail: String? = null,
    val contactName: String? = null,
)

data class ShipmentReceiverInformation(
    val userIdentifier: String,
    val emailAddress: EmailAddress?,
    val eori: String? = null,
    val vat: String? = null,
)

data class ShippingPreferences(
    val signatureRequired: Boolean = false,
    val incoterms: Incoterms? = null,
    val labelFormat: String? = null,
    val labelSize: ShippingLabelSize? = null,
)

enum class Incoterms {
    DAP,
    DDP,
}

data class ShippingRateInfo(
    val identifier: String,
    val price: FaireMoney,
    val recommended: Boolean = false,
    val carrier: ShipmentCarrier,
    val serviceName: String,
    val estimatedDuration: ShippingDuration? = null,
    val reasonRequired: Boolean = false,
    val extraInfo: ShipmentRateInformation? = null,
)

data class ShippingDuration(
    val fromDays: Int,
    val toDays: Int,
)

data class ShipmentRateInformation(
    val lowEmission: Boolean = false,
)

data class CarrierMessage(
    val carrier: ShipmentCarrier? = null,
    val message: String,
    val type: String? = null,
)
