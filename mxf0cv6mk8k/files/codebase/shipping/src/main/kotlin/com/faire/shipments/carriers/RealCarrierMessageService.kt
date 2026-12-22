package com.faire.shipments.carriers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.Parcel
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.brand_orders.ShipmentServiceException
import com.faire.shipments.brand_orders.ShipmentServiceException.Type.DESTINATION_STATE_POSTAL_CODE_MISMATCH
import com.faire.shipments.brand_orders.ShipmentServiceException.Type.GENERAL_STATE_POSTAL_CODE_MISMATCH
import com.faire.shipments.brand_orders.ShipmentServiceException.Type.ORIGIN_STATE_POSTAL_CODE_MISMATCH
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Fedex
private const val FEDEX_DESTINATION_POSTAL_STATE_MISMATCH = "Destination Postal-State Mismatch."
private const val FEDEX_FAIL = "Connection to the carrier failed. Please try again later."
private const val FEDEX_GENERAL_FAILURE = "General Failure"
private const val FEDEX_INVALID_CHARACTERS = "Sender/recipient address or store name contains invalid character"
private const val FEDEX_INVALID_POSTAL_CODE_DESTINATION = "Destination postal code missing or invalid."
private const val FEDEX_INVALID_POSTAL_CODE_ORIGIN = "Origin postal code missing or invalid."
private const val FEDEX_INVALID_SENDER_PHONE_NUMBER = "Invalid sender phone number"
private const val FEDEX_INVALID_STREET_LINE = "FedEx returned error: Invalid Recipient StreetLine"
private const val FEDEX_ITEM_LIMIT = "FedEx has a limit of 123 items per shipment. If the order has more than this, " +
    "they will need to split the order."
private const val FEDEX_MISSING_CUSTOMS_INFO = "Unable to proceed, 'customs_info' is required for international " +
    "shipments, shipments bound for US military bases, or US territories. Please see " +
    "https://docs.easypost.com/docs/customs-infos for more information."
private const val FEDEX_NONE_IS_NOT_ALLOWED_VALUE = "charge_type: none is not an allowed value"
private const val FEDEX_ORIGIN_POSTAL_STATE_MISMATCH = "Origin Postal-State Mismatch."
private const val FEDEX_PO_BOX = "Unable to retrieve FedEx rates for a PO Box destination address."
private const val FEDEX_RATING_UNAVAILABLE = "Rating is temporarily unavailable\\, please try again later."
private const val FEDEX_TIMEOUT = "Connection to the carrier timed out. Please try again later."
private const val FEDEX_UNPROCESSABLE_RESPONSE = "The carrier returned a response we were not able to process. " +
    "Please try again later."

// DHL
private const val DHL_ALCOHOL = "options.0.code: 'ALCOHOL' is not a valid option code"
private const val DHL_INVALID_DESTINATION = "The destination location is invalid. Please check the data."
private const val DHL_INVALID_ORIGIN = "The origin location is invalid. Please check the data."
private const val DHL_INVALID_TARIFF = "customs.line_items.0.hs_tariff_number: Shorter than minimum length 2"
private const val DHL_INVALID_ZIP = "to_address: Invalid zip. Must be in the format"
private const val DHL_MISSING_CUSTOMS_INFO = "Customs info required for DHLExpress international rates."
private const val DHL_NO_SERVICES = "No products available"
private const val DHL_PICKUP_UNAVAILABLE = "Pick-up service is not provided on this day"
private const val DHL_PO_BOX = "to_address: Cannot ship to POBOX"
private const val DHL_POSTAL_CODE_NOT_FOUND = "Postcode not found. Expected formats:" +
    " \u003ccountry specific post code format\u003e"
private const val DHL_PRODUCTS_NOT_AVAILABLE = "Products not available between this origin and destination " +
    "(network segment)"

// UPS
private const val UPS_ADDRESS_ISSUE = "UPS has indicated there is an issue with your origin or destination " +
    "address. Please verify the addresses and try again."
private const val UPS_ACCESS_POINT = "UPS Access Point Economy Service shipments must have a Hold for Pickup at " +
    "UPS Access Point or UPS Access Point Delivery Shipment Indication Type or must be a Return shipment."
private const val UPS_ILLEGAL_COMBINATION = "Missing/Illegal Combination of Package/Dimensions"
private const val UPS_INVALID_AUTH = "Invalid Authentication Information."
private const val UPS_INVALID_ORIGIN = "The requested service is invalid from the selected origin."
private const val UPS_INVALID_RESPONSE = "UPS did not return a valid response for rate account data"
private const val UPS_MAX_LENGTH_CM = "Package exceeds the maximum length constraint of 274 cm. Length is the " +
    "longest side of a package."
private const val UPS_MAX_LENGTH_INCHES = "Package exceeds the maximum length constraint of 108 inches. Length" +
    " is the longest side of a package."
private const val UPS_MAX_SIZE = "Package exceeds the maximum size total constraints of 400 cm " +
    "(length + girth where girth is 2 x width plus 2 x height)."
private const val UPS_MAX_SIZE_INCHES = "Package exceeds the maximum size total constraints of 165 inches" +
    " (length + girth where girth is 2 x width plus 2 x height)."
private const val UPS_MAX_SIZE_DIMENSIONS = "Package dimensions exceed maximum size limits."
private const val UPS_MAX_SIZE_TOTAL_CONSTRAINTS =
    "UPS returned the error message: Package exceeds the maximum size total constraints."
private const val UPS_MAXIMUM_PACKAGE_WEIGHT = "The maximum per package weight for the selected service" +
    " from the selected country or territory" // 70 kg or 150 pounds
private const val UPS_MIN_WEIGHT = "is less than minimum value 0.001"
private const val UPS_NO_RESPONSE = "No rate response received."
private const val UPS_PO_BOX = "Unable to retrieve rates for a PO Box destination address."
private const val UPS_POSTAL_CODE = "The postal code"
private const val UPS_UNABLE_TO_RATE_DESTINATION = "Unable to retrieve rates for destination address. Please " +
    "verify shipment parameters."
private const val UPS_UNAVAILABLE_BETWEEN_LOCATIONS = "The requested service is unavailable between the" +
    " selected locations."
private const val UPS_UNAVAILABLE_TO_RESIDENTIAL = "The requested service is unavailable to residential destinations."

// UPS Surepost
private const val UPS_SUREPOST_MAXIMUM_LENGTH = "Package exceeds the maximum length constraint of 60 inches. " +
    "Length is the longest side of a package."
private const val UPS_SUREPOST_MAXIMUM_SIZE = "Package exceeds the maximum size total constraints of 130 inches " +
    "(length + girth where girth is 2 x width plus 2 x height)."
private const val UPS_SUREPOST_PO_BOX = "Unable to retrieve UPSSurePost rates for a PO Box origin address."
private const val UPS_SUREPOST_WEIGHT = "The package weight for the selected service must be " +
    "between 1.00 and 70.00 pounds."

// Sendle
private const val SENDLE_INVALID_RECEIVER_POSTAL_CODE_STATE = "does not match Receiver Postcode"
private const val SENDLE_INVALID_SENDER_POSTAL_CODE_STATE = "does not match Sender Postcode"
private const val SENDLE_MAX_DIMENSION = "ensure this value is less than or equal to 30"
private const val SENDLE_MAX_WEIGHT = "shipment.parcel.weight: ensure this value is less than or equal to 776"
private const val SENDLE_NOT_SERVICED = "is not yet serviced by Sendle"
private const val SENDLE_PO_BOX = "we can't pick up from or deliver to PO boxes"

// DPDUK
private const val DPDUK_INVALID_POSTCODE = "Invalid postcode value: deliveryDetails.address.postcode"
private const val DPDUK_MAXIMUM_WEIGHT = "ensure this value is less than or equal to 1102"
private const val DPDUK_MINIMUM_WEIGHT = "ensure this value is greater than or equal to 0.01"
private const val DPDUK_MULTI_SHIP = "DPDUK multi-shipment rate includes this shipment."
private const val DPDUK_NO_SERVICES = "No suitable Products/Services found: None"
private const val DPDUK_UNAUTHORIZED = "Unauthorized"

// USPS
private const val USPS_NO_RATES = "No matching rates were found. Please refer to our USPS carrier documentation for" +
    " more information: https://docs.easypost.com/carriers/usps-guide"

// Other
private const val CARRIER_FAILED_TO_RESPOND = "The carrier failed to respond, please try again."
private const val GENERAL_TIMEOUT = "Carrier did not respond within"
private const val MULTI_SHIPMENT_RATE = "multi-shipment rate includes this shipment."
private const val TEMPORARILY_DISABLED = "account is temporarily disabled"
private const val CANNOT_SHIP_PO_BOX = "Cannot ship to POBOX"

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class RealCarrierMessageService @Inject constructor(
    private val shipWithFaireService: ShipWithFaireService,
    private val stringTranslator: StringTranslator,
) : CarrierMessageService {
    override fun handleCarrierMessages(
        carrierMessages: List<CarrierMessage>,
        carriersWithRates: Set<String>,
        fromAddress: ExpandedAddress,
        toAddress: ExpandedAddress,
        parcels: List<Parcel>?,
        brandToken: Token<BRAND>,
    ): List<CarrierMessage> {
        val availableCarriers = shipWithFaireService.getApplicableCarrierAccounts(
            apiVendor = ShippingApiVendor.EASYPOST,
            fromAddressToken = fromAddress.address.token?.toToken(),
            fromCountry = fromAddress.countryCode,
            toCountry = toAddress.countryCode,
            parcels = parcels,
        ).mapNotNullToSet { ShipmentCarrier.carrierFromString(it.carrier) }
        val shipmentCarriersWithRates = carriersWithRates.mapNotNullToSet { ShipmentCarrier.carrierFromString(it) }
        val noRateCarriers = availableCarriers - shipmentCarriersWithRates

        val mappedCarrierMessages = mutableListOf<CarrierMessage>()
        val noRateCarriersWithErrorMessage = mutableSetOf<ShipmentCarrier>()
        for (message in carrierMessages) {
            val carrier = ShipmentCarrier.carrierFromString(message.carrierName) ?: continue

            if (carrier !in shipmentCarriersWithRates) {
                noRateCarriersWithErrorMessage.add(carrier)
                mappedCarrierMessages.add(
                    getTranslatedCarrierMessage(
                        message = message.message,
                        carrier = carrier,
                        fromPostalCode = fromAddress.address.postalCode,
                        toPostalCode = toAddress.address.postalCode,
                    ),
                )
            }
        }

        // add default message for any no rate carriers that didn't have an easypost error message returned
        for (noRateCarrier in noRateCarriers - noRateCarriersWithErrorMessage) {
            mappedCarrierMessages.add(
                CarrierMessage(
                    carrierName = noRateCarrier.easyPostName.lowercase(),
                    message = CarrierMessageType.SWF_ERROR_FALLBACK.toStringMessage(stringTranslator),
                    type = CarrierMessageType.SWF_ERROR_FALLBACK.name,
                ),
            )
        }

        val shipmentCarriersWithMessages = mappedCarrierMessages
            .mapNotNullToSet { ShipmentCarrier.carrierFromString(it.carrierName) }

        // make sure that carriers with rates are not included in the set of carriers with messages
        val carriersWithOnlyMessages = shipmentCarriersWithMessages - shipmentCarriersWithRates
        if (carriersWithOnlyMessages != shipmentCarriersWithMessages) {
            logger.warn(
                "Shipment carrier has both rates and messages:\n" +
                    "Carriers with messages: $shipmentCarriersWithMessages" +
                    "Carriers with rates: $shipmentCarriersWithRates",
            )
        }

        return mappedCarrierMessages
    }

    private fun getTranslatedCarrierMessage(
        message: String?,
        carrier: ShipmentCarrier,
        fromPostalCode: String?,
        toPostalCode: String?,
    ): CarrierMessage {
        // checking if postal code and state are mismatched
        checkPostalStateMismatch(
            message = message,
            fromPostalCode = fromPostalCode,
            toPostalCode = toPostalCode,
        )

        val carrierName = carrier.easyPostName.lowercase()

        // handling exact matches
        if (message in carrierMessageMap) {
            val carrierMessageType = carrierMessageMap.getValue(message!!)
            return CarrierMessage(
                carrierName = carrierName,
                message = carrierMessageType.toStringMessage(stringTranslator),
                type = carrierMessageType.name,
            )
        }

        // matching based on substring
        for ((subsetOfCarrierMessage, translatedMessage) in carrierMessageMap) {
            if (message?.contains(subsetOfCarrierMessage) == true) {
                return CarrierMessage(
                    carrierName = carrierName,
                    message = translatedMessage.toStringMessage(stringTranslator),
                    type = translatedMessage.name,
                )
            }
        }

        // else, resort to fallback message
        logger.info(
            "unmapped carrier message",
            mapOf(
                "carrierMessage" to message.toString(),
                "carrier" to carrier,
            ),
        )

        return CarrierMessage(
            carrierName = carrierName,
            message = CarrierMessageType.SWF_ERROR_FALLBACK.toStringMessage(stringTranslator),
            type = CarrierMessageType.SWF_ERROR_FALLBACK.name,
        )
    }

    private fun checkPostalStateMismatch(
        message: String?,
        fromPostalCode: String?,
        toPostalCode: String?,
    ) {
        when {
            (
                message == FEDEX_DESTINATION_POSTAL_STATE_MISMATCH ||
                    message == FEDEX_ORIGIN_POSTAL_STATE_MISMATCH ||
                    message?.contains(UPS_POSTAL_CODE) == true
                ) -> {
                handlePostalStateMismatch(
                    message = message,
                    fromPostalCode = fromPostalCode,
                    toPostalCode = toPostalCode,
                )
            }
        }
    }

    private fun handlePostalStateMismatch(
        message: String?,
        fromPostalCode: String?,
        toPostalCode: String?,
    ): String {
        when {
            (
                !fromPostalCode.isNullOrEmpty() &&
                    (message?.contains(fromPostalCode) == true || message == FEDEX_ORIGIN_POSTAL_STATE_MISMATCH)
                ) ->
                throw ShipmentServiceException(
                    type = ORIGIN_STATE_POSTAL_CODE_MISMATCH,
                    localizedMessage = ORIGIN_STATE_POSTAL_CODE_MISMATCH.localizedMessageWithFormatArgs(fromPostalCode),
                )
            (
                !toPostalCode.isNullOrEmpty() &&
                    (message?.contains(toPostalCode) == true || message == FEDEX_DESTINATION_POSTAL_STATE_MISMATCH)
                ) ->
                throw ShipmentServiceException(
                    type = DESTINATION_STATE_POSTAL_CODE_MISMATCH,
                    localizedMessage = DESTINATION_STATE_POSTAL_CODE_MISMATCH.localizedMessageWithFormatArgs(toPostalCode),
                )
            else ->
                throw ShipmentServiceException(GENERAL_STATE_POSTAL_CODE_MISMATCH)
        }
    }
}

private val carrierMessageMap = mapOf(
    FEDEX_PO_BOX to CarrierMessageType.PO_BOX,
    CANNOT_SHIP_PO_BOX to CarrierMessageType.PO_BOX,
    UPS_PO_BOX to CarrierMessageType.PO_BOX,
    DHL_PO_BOX to CarrierMessageType.PO_BOX,
    FEDEX_ITEM_LIMIT to CarrierMessageType.FEDEX_ITEM_LIMIT,
    FEDEX_INVALID_CHARACTERS to CarrierMessageType.FEDEX_INVALID_CHARACTERS,
    FEDEX_INVALID_SENDER_PHONE_NUMBER to CarrierMessageType.FEDEX_INVALID_SENDER_PHONE_NUMBER,
    FEDEX_INVALID_STREET_LINE to CarrierMessageType.FEDEX_INVALID_STREET_LINE,
    FEDEX_INVALID_POSTAL_CODE_DESTINATION to CarrierMessageType.INVALID_DESTINATION_POSTAL_CODE,
    FEDEX_INVALID_POSTAL_CODE_ORIGIN to CarrierMessageType.INVALID_ORIGIN_POSTAL_CODE,
    FEDEX_ORIGIN_POSTAL_STATE_MISMATCH to CarrierMessageType.INVALID_ORIGIN_POSTAL_CODE_STATE,
    FEDEX_DESTINATION_POSTAL_STATE_MISMATCH to CarrierMessageType.INVALID_DESTINATION_POSTAL_CODE_STATE,
    UPS_POSTAL_CODE to CarrierMessageType.INVALID_POSTAL_CODE,
    FEDEX_MISSING_CUSTOMS_INFO to CarrierMessageType.CUSTOMS,
    DHL_MISSING_CUSTOMS_INFO to CarrierMessageType.CUSTOMS,
    DHL_PRODUCTS_NOT_AVAILABLE to CarrierMessageType.PRODUCTS_NOT_AVAILABLE,
    DHL_ALCOHOL to CarrierMessageType.DHL_ALCOHOL,
    UPS_MAX_LENGTH_CM to CarrierMessageType.UPS_MAX_LENGTH,
    UPS_MAX_LENGTH_INCHES to CarrierMessageType.UPS_MAX_LENGTH,
    UPS_MAX_SIZE to CarrierMessageType.MAX_SIZE,
    UPS_MAX_SIZE_INCHES to CarrierMessageType.MAX_SIZE,
    UPS_MAX_SIZE_DIMENSIONS to CarrierMessageType.MAX_SIZE,
    UPS_MAX_SIZE_TOTAL_CONSTRAINTS to CarrierMessageType.MAX_SIZE,
    UPS_MIN_WEIGHT to CarrierMessageType.UPS_MIN_WEIGHT,
    DPDUK_INVALID_POSTCODE to CarrierMessageType.INVALID_POSTAL_CODE,
    UPS_INVALID_RESPONSE to CarrierMessageType.SWF_ERROR_FALLBACK,
    USPS_NO_RATES to CarrierMessageType.SWF_ERROR_FALLBACK,
    FEDEX_NONE_IS_NOT_ALLOWED_VALUE to CarrierMessageType.SWF_ERROR_FALLBACK,
    DPDUK_MULTI_SHIP to CarrierMessageType.SWF_ERROR_FALLBACK,
    FEDEX_TIMEOUT to CarrierMessageType.CARRIER_NOT_RESPONDING,
    UPS_UNAVAILABLE_TO_RESIDENTIAL to CarrierMessageType.UPS_RESIDENTIAL_ADDRESS,
    UPS_UNAVAILABLE_BETWEEN_LOCATIONS to CarrierMessageType.UPS_UNSUPPORTED_ADDRESS,
    UPS_ILLEGAL_COMBINATION to CarrierMessageType.UPS_MAX_LENGTH,
    FEDEX_RATING_UNAVAILABLE to CarrierMessageType.SWF_ERROR_FALLBACK,
    FEDEX_FAIL to CarrierMessageType.SWF_ERROR_FALLBACK,
    FEDEX_GENERAL_FAILURE to CarrierMessageType.SWF_ERROR_FALLBACK,
    UPS_ACCESS_POINT to CarrierMessageType.SWF_ERROR_FALLBACK,
    DHL_PICKUP_UNAVAILABLE to CarrierMessageType.SWF_ERROR_FALLBACK,
    DPDUK_NO_SERVICES to CarrierMessageType.PRODUCTS_NOT_AVAILABLE,
    DHL_NO_SERVICES to CarrierMessageType.PRODUCTS_NOT_AVAILABLE,
    UPS_NO_RESPONSE to CarrierMessageType.CARRIER_NOT_RESPONDING,
    UPS_INVALID_ORIGIN to CarrierMessageType.UPS_INVALID_ORIGIN,
    DHL_POSTAL_CODE_NOT_FOUND to CarrierMessageType.INVALID_POSTAL_CODE,
    UPS_INVALID_AUTH to CarrierMessageType.SWF_ERROR_FALLBACK,
    DPDUK_UNAUTHORIZED to CarrierMessageType.SWF_ERROR_FALLBACK,
    GENERAL_TIMEOUT to CarrierMessageType.CARRIER_NOT_RESPONDING,
    MULTI_SHIPMENT_RATE to CarrierMessageType.SWF_ERROR_FALLBACK,
    TEMPORARILY_DISABLED to CarrierMessageType.SWF_ERROR_FALLBACK,
    SENDLE_NOT_SERVICED to CarrierMessageType.SWF_ERROR_FALLBACK,
    SENDLE_PO_BOX to CarrierMessageType.PO_BOX,
    DHL_INVALID_ORIGIN to CarrierMessageType.INVALID_ORIGIN_ADDRESS,
    DHL_INVALID_DESTINATION to CarrierMessageType.INVALID_DESTINATION_ADDRESS,
    SENDLE_INVALID_RECEIVER_POSTAL_CODE_STATE to CarrierMessageType.INVALID_DESTINATION_POSTAL_CODE_STATE,
    SENDLE_INVALID_SENDER_POSTAL_CODE_STATE to CarrierMessageType.INVALID_ORIGIN_POSTAL_CODE_STATE,
    SENDLE_MAX_WEIGHT to CarrierMessageType.SENDLE_MAX_WEIGHT,
    SENDLE_MAX_DIMENSION to CarrierMessageType.SENDLE_MAX_DIMENSION,
    DPDUK_MINIMUM_WEIGHT to CarrierMessageType.DPDUK_MIN_WEIGHT,
    DPDUK_MAXIMUM_WEIGHT to CarrierMessageType.DPDUK_MAX_WEIGHT,
    DHL_INVALID_ZIP to CarrierMessageType.INVALID_POSTAL_CODE,
    UPS_MAXIMUM_PACKAGE_WEIGHT to CarrierMessageType.UPS_MAX_WEIGHT,
    DHL_INVALID_TARIFF to CarrierMessageType.DHL_INVALID_TARIFF,
    UPS_SUREPOST_PO_BOX to CarrierMessageType.PO_BOX,
    UPS_SUREPOST_MAXIMUM_LENGTH to CarrierMessageType.UPS_SUREPOST_MAX_LENGTH,
    UPS_SUREPOST_MAXIMUM_SIZE to CarrierMessageType.MAX_SIZE,
    UPS_SUREPOST_WEIGHT to CarrierMessageType.UPS_SUREPOST_MAX_WEIGHT,
    UPS_UNABLE_TO_RATE_DESTINATION to CarrierMessageType.INVALID_DESTINATION_ADDRESS,
    CARRIER_FAILED_TO_RESPOND to CarrierMessageType.CARRIER_NOT_RESPONDING,
    FEDEX_UNPROCESSABLE_RESPONSE to CarrierMessageType.CARRIER_NOT_RESPONDING,
    UPS_ADDRESS_ISSUE to CarrierMessageType.INVALID_ADDRESS,
)
