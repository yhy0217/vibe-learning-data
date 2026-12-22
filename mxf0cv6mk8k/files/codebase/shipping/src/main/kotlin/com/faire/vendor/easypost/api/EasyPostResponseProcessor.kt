package com.faire.vendor.easypost.api

import com.faire.address.Country
import com.faire.common.bpsToRate
import com.faire.common.fromJson
import com.faire.common.roundToTwoDecimalPoints
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.RetrofitResult
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCarrierService
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostRateInflation
import com.faire.proto.easypost.EasyPostShipment
import com.faire.settings.EasyPostSetting.CARRIER_WITH_SELECTED_RATE_DUPLICATION
import com.faire.settings.EasyPostSetting.EASY_POST_RATE_INFLATION
import com.faire.settings.Settings
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.metrics.ShipmentMetrics
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException.Type.SHIPMENT_INSURANCE_ALREADY_PURCHASED
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.eclipse.jetty.http.HttpStatus

// EasyPost error codes
private const val PARAMETER_INVALID_TYPE = "PARAMETER.INVALID_TYPE"
private const val ADDRESS_CHARACTER_INVALID = "ADDRESS.PARAMETERS.INVALID_CHARACTER"
private const val ORDER_ALREADY_PURCHASED = "ORDER.ALREADY_PURCHASED"
private const val SHIPMENT_POSTAGE_FAILURE = "SHIPMENT.POSTAGE.FAILURE"
private const val SHIPMENT_POSTAGE_NO_RESPONSE = "SHIPMENT.POSTAGE.NO_RESPONSE"
private const val SHIPMENT_REFUND_UNAVAILABLE = "SHIPMENT.REFUND.UNAVAILABLE"
private const val INSURANCE_ALREADY_PURCHASED = "SHIPMENT.INSURANCE.ALREADY_PURCHASED"
private const val SHIPMENT_POSTAGE_TIMED_OUT = "SHIPMENT.POSTAGE.TIMED_OUT"
private const val TIMEOUT_EXCEEDED = "TIMEOUT_EXCEEDED"
private const val SHIPMENT_CUSTOMS_INFO_REQUIRED = "SHIPMENT.CUSTOMS_INFO.REQUIRED"
private const val ADDRESS_VERIFY_FAILURE = "ADDRESS.VERIFY.FAILURE"
private const val BAD_REQUEST = "BAD_REQUEST"
private const val SHIPMENT_POSTAGE_CORRUPT_RESPONSE = "SHIPMENT.POSTAGE.CORRUPT_RESPONSE"
private const val HTTP_STATUS_UNPROCESSABLE_ENTITY = "422"

// EasyPost error messages
private const val FEDEX_STREET_LINE_INVALID = "FedEx returned error: Invalid Recipient StreetLine"
private const val FEDEX_SHIPPER_ZIP_PO_BOX = "FedEx returned error: Shipper zip is a P.O. Box"
private const val FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT = "FedEx returned error: Total commodities weight " +
    "is greater than package or shipment weight"
private const val FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT_V2 = "COMMODITYWEIGHT.GREATERTHAN.PACKAGEWEIGHT"
private const val SHIP_TO_POSTAL_CODE_INVALID = "Missing/Invalid ShipTo PostalCode"
private val SENDER_PHONE_PHRASES = listOf(
    "FromAddress phone",
    "from_address.phone",
    "end_shipper.address.phone",
)
private const val NON_ENGLISH_CHARACTER = "non-English character"
private const val RATE_MISMATCH = "Rate mismatch during purchase"
private const val RATE_MISMATCH_FIELD_ERROR_MESSAGE =
    "rate mismatch during purchase: re-rate shipment and retry purchase"
private const val INVALID_IOSS_NUMBER = "Missing or Invalid Vendor Collection ID Number"
private const val INVALID_OR_MISSING_TAX_SHIP_FROM = "Invalid or missing ShipFrom tax identification"
private const val INVALID_OR_MISSING_TAX_SHIP_TO = "Missing or Invalid ShipTo tax identification"
private const val TIN_LENGTH_EXCEEDED = "TIN Number can not exceed 18 characters"
private const val SIGNATURE_SERVICE_NOT_AVAILABLE = "The requested Special Service Codes SF is not available"
private const val SHIPMENT_POSTAGE_CORRUPT_RESPONSE_MESSAGE = "Unable to complete shipment purchase: the carrier " +
    "responded incorrectly to our request. Please try again or contact support"
private const val INVALID_NUMBER_OF_PRODUCTS = "Invalid number of products"
private const val SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A =
    "The FTR Exemption or AES Citation you provided is not valid for EEI."
private const val UPS_DAP_MISSING_OR_INVALID_BILLING_ADDRESS = "Missing or Invalid Billing Address."
private const val UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS = "Missing or Invalid Pickup Address."
private const val UPS_DAP_MISSING_OR_INVALID_CONTACT_NAME = "Missing or Invalid Contact Name in Pickup Address."
private const val UPS_DAP_INVALID_OR_AMBIGUOUS_POSTAL_CODE = "Invalid or Ambiguous Postal Code."
private const val UPS_DAP_INVALID_ADDRESS_WITH_CANDIDATES = "Invalid Address, account creation failed. UPS returned address candidate"
private val UPS_DAP_MISSING_PHONE_NUMBER = Pair("phone", "is required but missing")
private val POSTAL_CODE_MISMATCH = Pair("postal code", "is invalid for")
private const val STREET_TOO_SHORT = "STREETLINE1.TOO.SHORT"
private const val CITY_TOO_SHORT = "CITY.TOO.SHORT"
private const val RECIPIENT_TAX_ID_TOO_LONG = "to_address.federal_tax_id: Longer than maximum length 20"
private const val PRINT_CUSTOM_TOO_LONG = "print_custom_1: Longer than maximum length"
private val NAME_LENGTH_INVALID_TYPES = listOf("type 'PersonName'", "type 'CompanyNameValidator'")
private const val SOLD_TO_TAX_ID_INVALID = "Invalid sold to tax identification number"
private const val DECLARED_VALUE_MISSING = "declared value is missing"
private const val CURRENCY_INVALID = "CURRENCY.TYPE.INVALID"
private const val FEDEX_HOME_DELIVERY_PARCEL_TOO_LARGE =
    "GROUND_HOME_DELIVERY parcels have a 108\" max length and a 165\" max length plus girth."
private const val FEDEX_GROUND_PARCEL_TOO_LARGE =
    "FEDEX_GROUND parcels have a 108\" max length and a 165\" max length plus girth."
private const val PARCEL_TOO_HEAVY = "Maximum value exceeded: consignment[0].totalWeight"
private const val FEDEX_ADDRESS_REQUIRES_HOME_DELIVERY =
    "REQUESTEDSHIPMENT.SERVICETYPEANDADDRESS.MISMATCH: Based on the information entered this shipment " +
        "qualifies for FedEx Home Delivery. Please resubmit your request as FedEx Home Delivery to " +
        "continue with the shipment."
private const val SERVICE_UNAVAILABLE_ROUTE = "not available from the origin to the destination"
private val RECIPIENT_EMAIL_INVALID_PHRASES = listOf(
    "to_address.contact.email: Invalid email address",
    "Email Address used for Quantum View Notification",
    "ShipTo EmailAddress",
    "Consignee Email address",
    "notificationDetails.email",
)
private const val NOTIFICATIONS_FIELD = "notifications"
private const val INVALID_EMAIL_FIELD_ERROR = "must be a valid email address"
private const val UPS_DAP_PICKUP_EMAIL_INVALID = "Invalid Email Address in Pickup contact information"
private val CARRIER_OUTAGE_PHRASES = listOf(
    "connection to the carrier",
    "did not respond",
    "unexpected condition",
    "unexpected error",
    "SYSTEM.UNAVAILABLE",
    "system error",
    "DCT exception",
    "internal server error",
    "INTERNAL.SERVER.ERROR",
    "XML Shipping System is unavailable",
    "too many requests",
    "upstream connect error",
)
private const val HTML_PAGE_PREFIX = "<"
private const val CARRIER_ACCOUNT_PROBLEM_SHIPPER_NUMBER = "The Shipper's shipper number cannot be used"
private const val CARRIER_ACCOUNT_PROBLEM_MISSING_SHIPPER_NUMBER = "Missing or invalid shipper number"
private const val CARRIER_ACCOUNT_PROBLEM_INVALID_AUTH = "Invalid Authentication Information"
private const val MALFORMED_SYNTAX_MESSAGE =
    "The request could not be understood by the server due to malformed syntax."
private const val UNABLE_TO_VERIFY_ADDRESS = "Unable to verify address."
private const val ADDRESS_VERIFY_ADDRESS_NOT_FOUND = "Address not found"
private const val ADDRESS_VERIFY_HOUSE_NUMBER_INVALID = "House number is invalid"
private const val ADDRESS_VERIFY_HOUSE_NUMBER_MISSING = "House number is missing"
private val ADDRESS_VERIFY_STREET_REQUIRED = Pair("street1", "Required")

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/** Processes errors and makes adjustments to the responses from the easypost API to translate for Faire's usage */
@Singleton
internal class EasyPostResponseProcessor @Inject constructor(
    private val settings: Settings,
    private val gson: Gson,
    private val shipmentMetrics: ShipmentMetrics,
) {
    @Suppress("UNCHECKED_CAST")
    fun <T> handleEasyPostResponse(
        response: RetrofitResult<T, String>,
        apiSource: ShipmentMetrics.CarrierMessageApiSource,
    ): T {
        val easyPostError = try {
            response.failure?.let { gson.fromJson<EasyPostError>(it) }?.error
                ?: (response.success as? EasyPostOrder)?.error
        } catch (e: JsonSyntaxException) {
            null
        } catch (e: ClassCastException) {
            null
        }

        if (easyPostError == null && response.isSuccess()) {
            return handleEasyPostSuccessResponse(response, apiSource)
        }

        val httpStatus = mapErrorEasyPostResponseToHttpStatus(response)
        throw validateEasyPostExceptionAndThrow(easyPostError, httpStatus)
    }

    private fun <T> handleEasyPostSuccessResponse(
        response: RetrofitResult<T, String>,
        apiSource: ShipmentMetrics.CarrierMessageApiSource,
    ): T {
        return if (response.success is EasyPostOrder) {
            val carriers = settings.get(CARRIER_WITH_SELECTED_RATE_DUPLICATION)
            val successfulEasyPostOrder = (response.success as EasyPostOrder)
            recordCarrierRateMetric(successfulEasyPostOrder, apiSource)
            successfulEasyPostOrder
                .fixRates(carriersWithDuplicatedRate = carriers)
                .inflateRates() as T
        } else {
            response.success!!
        }
    }

    private fun validateEasyPostExceptionAndThrow(
        easyPostError: EasyPostError.Error?,
        httpStatus: HttpStatus.Code,
    ): EasyPostShipmentServiceException {
        val errorCode = easyPostError?.code
        if (errorCode == null) {
            return EasyPostShipmentServiceException(
                type = EasyPostShipmentServiceException.Type.UNKNOWN,
                debugMessage = buildEasyPostDebugMessage(
                    errorCode = null,
                    errorMessage = easyPostError?.message,
                    fieldErrors = easyPostError?.errors.orEmpty(),
                ),
                httpStatus = httpStatus,
            )
        }
        val errorMessage = easyPostError.message
        val searchableText = easyPostError.searchableText()
        logger.warn("EasyPost error message: $errorMessage")
        logger.warn("EasyPost error errors: ${easyPostError.errors}")
        val mappedType = when {
            errorMessage?.contains(INVALID_IOSS_NUMBER) == true ->
                EasyPostShipmentServiceException.Type.INVALID_IOSS_NUMBER
            errorCode == PARAMETER_INVALID_TYPE ->
                EasyPostShipmentServiceException.Type.PARAMETERS_INVALID
            errorCode == ADDRESS_CHARACTER_INVALID ->
                EasyPostShipmentServiceException.Type.ADDRESS_CHARACTER_INVALID
            errorCode == ORDER_ALREADY_PURCHASED ->
                EasyPostShipmentServiceException.Type.ORDER_ALREADY_PURCHASED
            errorCode == SHIPMENT_POSTAGE_NO_RESPONSE ->
                EasyPostShipmentServiceException.Type.SHIPMENT_POSTAGE_NO_RESPONSE
            errorCode == SHIPMENT_POSTAGE_TIMED_OUT || errorCode == TIMEOUT_EXCEEDED ->
                EasyPostShipmentServiceException.Type.CARRIER_UNAVAILABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(FEDEX_STREET_LINE_INVALID) == true ->
                EasyPostShipmentServiceException.Type.FEDEX_STREET_LINE_INVALID
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(FEDEX_SHIPPER_ZIP_PO_BOX) == true ->
                EasyPostShipmentServiceException.Type.FEDEX_SHIPPER_ZIP_PO_BOX
            errorCode == SHIPMENT_POSTAGE_FAILURE
                && (
                    errorMessage?.contains(FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT) == true ||
                        errorMessage?.contains(FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT_V2) == true
                    ) ->
                EasyPostShipmentServiceException.Type.FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(SHIP_TO_POSTAL_CODE_INVALID) == true ->
                EasyPostShipmentServiceException.Type.SHIP_TO_POSTAL_CODE_INVALID
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(RATE_MISMATCH) == true ->
                EasyPostShipmentServiceException.Type.RATE_MISMATCH
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(SIGNATURE_SERVICE_NOT_AVAILABLE) == true ->
                EasyPostShipmentServiceException.Type.SIGNATURE_SERVICE_NOT_AVAILABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(INVALID_NUMBER_OF_PRODUCTS) == true ->
                EasyPostShipmentServiceException.Type.INVALID_NUMBER_OF_PRODUCTS
            errorCode == SHIPMENT_POSTAGE_FAILURE
                && errorMessage?.contains(SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A) == true ->
                EasyPostShipmentServiceException.Type.SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A
            errorCode == SHIPMENT_POSTAGE_FAILURE
                && errorMessage?.contains(POSTAL_CODE_MISMATCH.first) == true
                && errorMessage.contains(POSTAL_CODE_MISMATCH.second) ->
                EasyPostShipmentServiceException.Type.POSTAL_CODE_MISMATCH
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(STREET_TOO_SHORT) == true ->
                EasyPostShipmentServiceException.Type.STREET_TOO_SHORT
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(CITY_TOO_SHORT) == true ->
                EasyPostShipmentServiceException.Type.CITY_TOO_SHORT
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(FEDEX_ADDRESS_REQUIRES_HOME_DELIVERY) == true ->
                EasyPostShipmentServiceException.Type.ADDRESS_REQUIRES_HOME_DELIVERY
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(FEDEX_HOME_DELIVERY_PARCEL_TOO_LARGE) == true ->
                EasyPostShipmentServiceException.Type.FEDEX_HOME_DELIVERY_PARCEL_TOO_LARGE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(FEDEX_GROUND_PARCEL_TOO_LARGE) == true ->
                EasyPostShipmentServiceException.Type.FEDEX_GROUND_PARCEL_TOO_LARGE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(PARCEL_TOO_HEAVY) == true ->
                EasyPostShipmentServiceException.Type.PARCEL_TOO_HEAVY
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(SERVICE_UNAVAILABLE_ROUTE) == true ->
                EasyPostShipmentServiceException.Type.SERVICE_UNAVAILABLE_ROUTE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(CURRENCY_INVALID) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(RECIPIENT_TAX_ID_TOO_LONG) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(SOLD_TO_TAX_ID_INVALID) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(DECLARED_VALUE_MISSING) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(CARRIER_ACCOUNT_PROBLEM_SHIPPER_NUMBER) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE
                && errorMessage?.contains(CARRIER_ACCOUNT_PROBLEM_MISSING_SHIPPER_NUMBER) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(CARRIER_ACCOUNT_PROBLEM_INVALID_AUTH) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_CUSTOMS_INFO_REQUIRED ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_REFUND_UNAVAILABLE ->
                EasyPostShipmentServiceException.Type.REFUND_UNAVAILABLE
            errorMessage?.contains(TIN_LENGTH_EXCEEDED) == true ->
                EasyPostShipmentServiceException.Type.TIN_LENGTH_EXCEEDED
            errorMessage?.contains(INVALID_OR_MISSING_TAX_SHIP_FROM) == true ->
                EasyPostShipmentServiceException.Type.INVALID_OR_MISSING_TAX_SHIP_FROM
            errorMessage?.contains(INVALID_OR_MISSING_TAX_SHIP_TO) == true ->
                EasyPostShipmentServiceException.Type.INVALID_OR_MISSING_TAX_SHIP_TO
            errorMessage?.contains(SHIPMENT_POSTAGE_CORRUPT_RESPONSE_MESSAGE) == true ->
                EasyPostShipmentServiceException.Type.SHIPMENT_POSTAGE_CORRUPT_RESPONSE
            errorCode == SHIPMENT_POSTAGE_CORRUPT_RESPONSE ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == INSURANCE_ALREADY_PURCHASED ->
                SHIPMENT_INSURANCE_ALREADY_PURCHASED
            errorMessage?.contains(UPS_DAP_MISSING_OR_INVALID_BILLING_ADDRESS) == true ->
                EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_BILLING_ADDRESS
            errorMessage?.contains(UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS) == true ->
                EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS
            errorMessage?.contains(UPS_DAP_MISSING_OR_INVALID_CONTACT_NAME) == true ->
                EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_CONTACT_NAME
            errorMessage?.contains(UPS_DAP_INVALID_OR_AMBIGUOUS_POSTAL_CODE) == true ->
                EasyPostShipmentServiceException.Type.UPS_DAP_INVALID_OR_AMBIGUOUS_POSTAL_CODE
            errorMessage?.contains(UPS_DAP_INVALID_ADDRESS_WITH_CANDIDATES) == true ->
                EasyPostShipmentServiceException.Type.UPS_DAP_INVALID_ADDRESS_WITH_CANDIDATES
            easyPostError.errors.any { error ->
                error.field_ == UPS_DAP_MISSING_PHONE_NUMBER.first && error.message == UPS_DAP_MISSING_PHONE_NUMBER.second
            } -> EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_PHONE_NUMBER
            errorCode == BAD_REQUEST
                && errorMessage?.contains(MALFORMED_SYNTAX_MESSAGE) == true
                && easyPostError.errors.any { error ->
                    error.message?.contains(RATE_MISMATCH_FIELD_ERROR_MESSAGE, ignoreCase = true) == true
                } ->
                EasyPostShipmentServiceException.Type.RATE_MISMATCH
            errorCode == ADDRESS_VERIFY_FAILURE && errorMessage == UNABLE_TO_VERIFY_ADDRESS ->
                mapAddressVerifyFailureType(easyPostError.errors)
            httpStatus.code >= HttpStatus.Code.INTERNAL_SERVER_ERROR.code ||
                httpStatus == HttpStatus.Code.TOO_MANY_REQUESTS ->
                EasyPostShipmentServiceException.Type.CARRIER_UNAVAILABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage.isCarrierOutageMessage() ->
                EasyPostShipmentServiceException.Type.CARRIER_UNAVAILABLE
            SENDER_PHONE_PHRASES.any { phrase -> searchableText.contains(phrase, ignoreCase = true) } ->
                EasyPostShipmentServiceException.Type.SHIP_FROM_PHONE_NUMBER_INVALID
            errorMessage?.contains(NON_ENGLISH_CHARACTER, ignoreCase = true) == true ->
                EasyPostShipmentServiceException.Type.ADDRESS_CHARACTER_INVALID
            RECIPIENT_EMAIL_INVALID_PHRASES.any { phrase -> searchableText.contains(phrase, ignoreCase = true) } ||
                easyPostError.hasInvalidNotificationEmail() ->
                EasyPostShipmentServiceException.Type.RECIPIENT_EMAIL_INVALID
            errorMessage?.contains(UPS_DAP_PICKUP_EMAIL_INVALID) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            // print_custom_1 holds the retailer's EORI ("EORI: <number>", see EasyPostShippingService). Only the
            // retailer can change their EORI, so there is nothing the brand can fix.
            errorCode == SHIPMENT_POSTAGE_FAILURE && errorMessage?.contains(PRINT_CUSTOM_TOO_LONG) == true ->
                EasyPostShipmentServiceException.Type.UNACTIONABLE
            errorCode == SHIPMENT_POSTAGE_FAILURE &&
                NAME_LENGTH_INVALID_TYPES.any { type -> errorMessage?.contains(type) == true } ->
                EasyPostShipmentServiceException.Type.INVALID_ADDRESS_DATA
            else -> null
        }

        if (mappedType == null) {
            logger.warn(
                message = "unmapped EasyPost error",
                metadata = mapOf(
                    "easyPostErrorCode" to errorCode,
                    "easyPostErrorMessage" to errorMessage.orEmpty(),
                    "httpStatus" to httpStatus.code,
                    "errors" to easyPostError.errors,
                ),
            )
        }

        return EasyPostShipmentServiceException(
            type = mappedType ?: EasyPostShipmentServiceException.Type.UNKNOWN,
            debugMessage = buildEasyPostDebugMessage(
                errorCode = errorCode,
                errorMessage = errorMessage,
                fieldErrors = easyPostError.errors,
            ),
            httpStatus = mappedType?.httpStatus ?: httpStatus,
        )
    }

    private fun mapAddressVerifyFailureType(
        fieldErrors: List<EasyPostError.Error.FieldError>,
    ): EasyPostShipmentServiceException.Type? {
        val fieldErrorMessages = fieldErrors.mapNotNull { it.message }
        return when {
            fieldErrorMessages.any { it == ADDRESS_VERIFY_HOUSE_NUMBER_MISSING } ->
                EasyPostShipmentServiceException.Type.ADDRESS_VERIFY_HOUSE_NUMBER_MISSING
            fieldErrorMessages.any { it == ADDRESS_VERIFY_HOUSE_NUMBER_INVALID } ->
                EasyPostShipmentServiceException.Type.ADDRESS_VERIFY_HOUSE_NUMBER_INVALID
            fieldErrorMessages.any { it == ADDRESS_VERIFY_ADDRESS_NOT_FOUND } ->
                EasyPostShipmentServiceException.Type.ADDRESS_VERIFY_ADDRESS_NOT_FOUND
            fieldErrors.any { error ->
                error.field_ == ADDRESS_VERIFY_STREET_REQUIRED.first &&
                    error.message == ADDRESS_VERIFY_STREET_REQUIRED.second
            } -> EasyPostShipmentServiceException.Type.INVALID_ADDRESS_DATA
            else -> null
        }
    }

    private fun String?.isCarrierOutageMessage(): Boolean {
        if (this == null) {
            return false
        }
        return trimStart().startsWith(HTML_PAGE_PREFIX) ||
            CARRIER_OUTAGE_PHRASES.any { phrase -> contains(phrase, ignoreCase = true) }
    }

    private fun EasyPostError.Error.searchableText(): String {
        val fieldErrorText = errors.flatMap { listOfNotNull(it.field_, it.message) }
        return (listOfNotNull(message) + fieldErrorText).joinToString(separator = " ")
    }

    private fun EasyPostError.Error.hasInvalidNotificationEmail(): Boolean {
        return errors.any { error ->
            error.field_?.startsWith(NOTIFICATIONS_FIELD) == true &&
                error.message?.contains(INVALID_EMAIL_FIELD_ERROR) == true
        }
    }

    private fun buildEasyPostDebugMessage(
        errorCode: String?,
        errorMessage: String?,
        fieldErrors: List<EasyPostError.Error.FieldError>,
    ): String {
        val baseMessage = "easyPostCode=$errorCode; easyPostMessage=$errorMessage"
        if (fieldErrors.isEmpty()) {
            return baseMessage
        }
        return "$baseMessage; ${gson.toJson(object { val errors = fieldErrors })}"
    }

    private fun mapErrorEasyPostResponseToHttpStatus(response: RetrofitResult<*, String>): HttpStatus.Code {
        val responseCode = response.response?.code() ?: return HttpStatus.Code.SERVICE_UNAVAILABLE

        return when (responseCode) {
            401 -> HttpStatus.Code.UNAUTHORIZED
            403 -> HttpStatus.Code.FORBIDDEN
            422 -> HttpStatus.Code.UNPROCESSABLE_ENTITY
            429 -> HttpStatus.Code.TOO_MANY_REQUESTS
            503 -> HttpStatus.Code.SERVICE_UNAVAILABLE
            HttpStatus.Code.OK.code, in 400..499 -> HttpStatus.Code.BAD_REQUEST
            else -> HttpStatus.Code.INTERNAL_SERVER_ERROR
        }
    }

    private fun recordCarrierRateMetric(
        successfulEasyPostOrder: EasyPostOrder,
        apiSource: ShipmentMetrics.CarrierMessageApiSource,
    ) {
        val shipsFromCountry = Country.fromIsoCode(successfulEasyPostOrder.fromAddress?.country)?.iso3166alpha3
        successfulEasyPostOrder.messages.forEach { message ->
            if (message.carrier != null && message.message != null) {
                shipmentMetrics.recordCarrierMessage(
                    shippingProvider = ShipmentCarrier.fromEasyPostString(message.carrier),
                    carrierMessage = message.message!!,
                    apiSource = apiSource,
                    shipsFromCountry = shipsFromCountry,
                )
            }
        }
    }

    private fun EasyPostOrder.inflateRates(): EasyPostOrder {
        return this.copy(
            shipments = this.shipments.map { shipment ->
                // selected_rate already has original rates populated
                val inflatedSelectedRate = shipment.selected_rate?.let { inflateRate(shipment, it) }
                shipment.copy(
                    selected_rate = shipment.selected_rate?.copy(
                        rate = inflatedSelectedRate ?: shipment.selected_rate?.rate,
                    ),
                    rates = shipment.rates.map { rate ->
                        val inflatedRate = inflateRate(shipment, rate)
                        rate.copy(
                            rate = inflatedRate ?: rate.rate,
                            uninflated_rate = rate.rate,
                        )
                    },
                )
            },
        )
    }

    private fun inflateRate(shipment: EasyPostShipment, rate: EasyPostRate): String? {
        val uninflatedRate = rate.rate?.toDouble() ?: return null
        val listRate = rate.list_rate?.toDouble()

        // Return early if rate is greater than list_rate
        if (uninflatedRate >= (listRate ?: 0.0)) {
            return String.format("%.2f", uninflatedRate)
        }

        val easyPostRateInflation = settings.get(EASY_POST_RATE_INFLATION)

        val shipmentRateInflationKey = EasyPostRateInflation(
            carrierService = EasyPostCarrierService(
                carrier = rate.carrier,
            ),
            fromAddress = EasyPostAddress(
                country = shipment.from_address?.country,
            ),
        )
        val inflationBps = easyPostRateInflation[shipmentRateInflationKey]
        // Formula: rate * (1 + inflation) or null if rate is null
        val inflatedRate = (uninflatedRate * (1 + (inflationBps?.bpsToRate() ?: 0.0))).roundToTwoDecimalPoints()

        val finalRate = if (inflationBps == null) {
            // If we don't have an inflation rate, we don't inflate the rate
            uninflatedRate
        } else if (inflatedRate > (listRate ?: 0.0)) {
            // We only use the adjusted rate if it's less than the list rate the retailer would get
            listRate
        } else {
            // If the inflated rate is less than the list rate, we use the inflated rate
            inflatedRate
        }
        return String.format("%.2f", finalRate)
    }
}
