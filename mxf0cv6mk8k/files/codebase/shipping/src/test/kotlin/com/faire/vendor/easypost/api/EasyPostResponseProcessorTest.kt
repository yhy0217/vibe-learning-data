package com.faire.vendor.easypost.api

import com.faire.api.isInstanceOf
import com.faire.core.localization.FakeExplicitLocaleStringTranslator
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.retrofit.RetrofitResult
import com.faire.localization.LocaleKey
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.easypost.EasyPostMessage
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.settings.EasyPostSetting
import com.faire.settings.FakeSettings
import com.faire.shipments.metrics.CarrierErrorByCountryMetric
import com.faire.shipments.metrics.CarrierRateErrorReceivedMetric
import com.faire.shipments.metrics.ShipmentMetrics
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException.Type
import com.google.gson.Gson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.eclipse.jetty.http.HttpStatus
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import retrofit2.Response

private const val PARAMETER_INVALID_TYPE = "PARAMETER.INVALID_TYPE"
private const val SHIPMENT_POSTAGE_FAILURE = "SHIPMENT.POSTAGE.FAILURE"
private const val MAPPED_ERROR_MESSAGE = "Invalid parameter"
private const val UNMAPPED_ERROR_CODE = "EASYPOST.UNMAPPED"
private const val UNMAPPED_ERROR_MESSAGE = "Unexpected carrier failure"
private const val UPS_DAP_ERROR_MESSAGE = "Missing or Invalid Pickup Address."
private const val UNKNOWN_LOCALIZED_MESSAGE =
    "Something went wrong. Please try again, and contact support if the problem persists."

private val JSON_MEDIA_TYPE = "application/json".toMediaType()

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostResponseProcessorTest {
    private val gson = Gson()
    private val rawErrors = listOf(
        EasyPostError.Error.FieldError(
            field_ = "parcel",
            message = "is invalid",
            code = "FIELD.INVALID",
        ),
    )

    private lateinit var settings: FakeSettings
    private lateinit var processor: EasyPostResponseProcessor
    private var previousLogLevel: LogLevel = Logger.filterLogLevel

    @BeforeEach
    fun setUp() {
        settings = FakeSettings.create(definitions = setOf(EasyPostSetting))
        processor = EasyPostResponseProcessor(
            settings = settings,
            gson = gson,
            shipmentMetrics = ShipmentMetrics(),
        )
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        Logger.filterLogLevel = LogLevel.WARN
        TestWarningAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        Logger.filterLogLevel = previousLogLevel
        TestWarningAppender.reset()
    }

    @Test
    fun `mapped EasyPost errors throw typed exception without structured warning`() {
        TestWarningAppender.reset()
        val error = easyPostError(code = PARAMETER_INVALID_TYPE, message = MAPPED_ERROR_MESSAGE)

        assertEasyPostException(
            expectedType = Type.PARAMETERS_INVALID,
            expectedDebugMessage = easyPostDebugMessage(error),
            expectedHttpStatus = HttpStatus.Code.BAD_REQUEST,
        ) {
            handle(failureResponse(status = 422, error = error))
        }
        assertUnstructuredWarnings(errorMessage = MAPPED_ERROR_MESSAGE)
        assertNoStructuredEasyPostWarnings()
    }

    @Test
    fun `mapped UPS DAP error preserves debug message`() {
        val error = easyPostError(code = "422", message = UPS_DAP_ERROR_MESSAGE)

        assertEasyPostException(
            expectedType = Type.UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS,
            expectedDebugMessage = easyPostDebugMessage(error),
            expectedHttpStatus = HttpStatus.Code.BAD_REQUEST,
        ) {
            handle(failureResponse(status = 422, error = error))
        }
        assertNoStructuredEasyPostWarnings()
    }

    @Test
    fun `unmapped EasyPost error throws UNKNOWN and preserves upstream status`() {
        val error = easyPostError(code = UNMAPPED_ERROR_CODE, message = UNMAPPED_ERROR_MESSAGE)

        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = easyPostDebugMessage(UNMAPPED_ERROR_CODE, UNMAPPED_ERROR_MESSAGE, rawErrors),
            expectedHttpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        ) {
            handle(failureResponse(status = 422, error = error))
        }
        assertUnstructuredWarnings(errorMessage = UNMAPPED_ERROR_MESSAGE)
        assertStructuredWarning(
            message = "unmapped EasyPost error",
            expectedErrorCode = UNMAPPED_ERROR_CODE,
            expectedErrorMessage = UNMAPPED_ERROR_MESSAGE,
            expectedHttpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        )

        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = easyPostDebugMessage(UNMAPPED_ERROR_CODE, UNMAPPED_ERROR_MESSAGE, rawErrors),
            expectedHttpStatus = HttpStatus.Code.BAD_REQUEST,
        ) {
            handle(failureResponse(status = 409, error = error))
        }
    }

    @Test
    fun `EasyPost server errors map to CARRIER_UNAVAILABLE`() {
        listOf(500, 502, 503, 504, 429).forEach { status ->
            val error = easyPostError(code = "SERVICE_UNAVAILABLE", message = "EasyPost is currently unavailable.")
            TestWarningAppender.reset()

            assertEasyPostException(
                expectedType = Type.CARRIER_UNAVAILABLE,
                expectedDebugMessage = easyPostDebugMessage(error),
                expectedHttpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
            ) {
                handle(failureResponse(status = status, error = error))
            }
            assertUnstructuredWarnings(errorMessage = error.message!!)
            assertNoStructuredEasyPostWarnings()
        }
    }

    @Test
    fun `carrier outage messages under SHIPMENT POSTAGE FAILURE map to CARRIER_UNAVAILABLE`() {
        listOf(
            "Connection to the carrier timed out. Please try again later.",
            "Connection to the carrier failed. Please try again later.",
            "The carrier did not respond to the label request. Please try again later.",
            "Server encountered an unexpected condition that prevented it from fulfilling the request.",
            "Unexpected error: XML payload must not be null",
            "SYSTEM.UNAVAILABLE.EXCEPTION: We are unable to process this request.",
            " System error. Please contact system administrator.",
            "DCT exception while processing shipmet. Please contact help desk.",
            "Internal server error",
            "Too Many Requests",
            "upstream connect error or disconnect/reset before headers. reset reason: connection termination",
            "<html><head><title>502 Bad Gateway</title></head></html>",
        ).forEach { message ->
            assertMappedError(
                expectedType = Type.CARRIER_UNAVAILABLE,
                error = easyPostError(code = SHIPMENT_POSTAGE_FAILURE, message = message),
                expectedHttpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
            )
        }
    }

    @Test
    fun `FedEx validation errors with try again later text are not treated as carrier outages`() {
        val error = easyPostError(
            code = SHIPMENT_POSTAGE_FAILURE,
            message = "SHIPMENT.UNKNOWN.VALIDATION: We are unable to process this request. " +
                "Please try again later or contact FedEx Customer Service.",
        )

        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = easyPostDebugMessage(error),
            expectedHttpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        ) {
            handle(failureResponse(status = 422, error = error))
        }
    }

    @Test
    fun `EasyPost call with no response throws UNKNOWN with service unavailable status`() {
        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = "easyPostCode=null; easyPostMessage=null",
            expectedHttpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
        ) {
            handle(
                RetrofitResult(
                    response = null,
                    failure = "connection timed out",
                ),
            )
        }
    }

    @Test
    fun `unmapped EasyPost error in success body throws UNKNOWN with bad request status`() {
        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = easyPostDebugMessage(UNMAPPED_ERROR_CODE, UNMAPPED_ERROR_MESSAGE, rawErrors),
            expectedHttpStatus = HttpStatus.Code.BAD_REQUEST,
        ) {
            handle(successOrderResponse(EasyPostOrder(error = easyPostError())))
        }
        assertUnstructuredWarnings(errorMessage = UNMAPPED_ERROR_MESSAGE)
        assertStructuredWarning(
            message = "unmapped EasyPost error",
            expectedErrorCode = UNMAPPED_ERROR_CODE,
            expectedErrorMessage = UNMAPPED_ERROR_MESSAGE,
            expectedHttpStatus = HttpStatus.Code.BAD_REQUEST,
        )
    }

    @Test
    fun `null EasyPost error throws UNKNOWN and emits no warnings`() {
        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = "easyPostCode=null; easyPostMessage=null",
            expectedHttpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
        ) {
            handle(failureResponse(status = 503, rawFailure = "not-json"))
        }
        assertNoEasyPostWarnings()
    }

    @Test
    fun `null EasyPost error code throws UNKNOWN and emits no warnings`() {
        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = "easyPostCode=null; easyPostMessage=$UNMAPPED_ERROR_MESSAGE",
            expectedHttpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        ) {
            handle(failureResponse(status = 422, error = EasyPostError.Error(message = UNMAPPED_ERROR_MESSAGE)))
        }
        assertNoEasyPostWarnings()
    }

    @Test
    fun `UNKNOWN exception type resolves to English localized message`() {
        val translator = FakeExplicitLocaleStringTranslator()

        assertThat(translator.get(LocaleKey.ENGLISH, Type.UNKNOWN.localizationKey!!))
            .isEqualTo(UNKNOWN_LOCALIZED_MESSAGE)
    }

    @Test
    fun `SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A exception type resolves to English localized message`() {
        val translator = FakeExplicitLocaleStringTranslator()

        assertThat(
            translator.get(LocaleKey.ENGLISH, Type.SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A.localizationKey!!),
        ).isEqualTo(
            "Ship with Faire does not support exports from the US over $2500 USD. To proceed, please split your shipment",
        )
    }

    @Test
    fun `success response is unchanged`() {
        val response = RetrofitResult<String, String>(
            response = Response.success("ok"),
            success = "ok",
        )

        assertThat(handle(response)).isEqualTo("ok")
    }

    @Test
    fun `carrier messages on a successful order response record the rate error metric`() {
        val carrierMessage = "Package exceeds the maximum length constraint of 274 cm."
        val order = EasyPostOrder(
            shipments = listOf(EasyPostShipment()),
            messages = listOf(EasyPostMessage(carrier = "UPS", message = carrierMessage)),
        )
        val response = RetrofitResult<EasyPostOrder, String>(
            response = Response.success(order),
            success = order,
        )

        handle(response)

        assertThatMetric(CarrierRateErrorReceivedMetric)
            .withLabels(
                CarrierRateErrorReceivedMetric.Labels.PROVIDER withValue "UPS",
                CarrierRateErrorReceivedMetric.Labels.MESSAGE withValue carrierMessage,
                CarrierRateErrorReceivedMetric.Labels.API_SOURCE withValue
                    ShipmentMetrics.CarrierMessageApiSource.CREATE_ORDER,
            )
            .hasCountOf(1)
    }

    @Test
    fun `carrier messages record the carrier error metric by ships-from country`() {
        val order = EasyPostOrder(
            fromAddress = EasyPostAddress(country = "DE"),
            shipments = listOf(EasyPostShipment()),
            messages = listOf(
                EasyPostMessage(carrier = "FedEx", message = "RATE.LOCATION.NOSERVICE: FedEx service is not available"),
            ),
        )
        val response = RetrofitResult<EasyPostOrder, String>(
            response = Response.success(order),
            success = order,
        )

        handle(response)

        assertThatMetric(CarrierErrorByCountryMetric)
            .withLabels(
                CarrierErrorByCountryMetric.Labels.PROVIDER withValue "FEDEX",
                CarrierErrorByCountryMetric.Labels.API_SOURCE withValue
                    ShipmentMetrics.CarrierMessageApiSource.CREATE_ORDER,
                CarrierErrorByCountryMetric.Labels.SHIPS_FROM_COUNTRY withValue ISO3166Alpha3.DEU,
            )
            .hasCountOf(1)
    }

    @Test
    fun `SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "SHIPMENTVALIDATION.EEIEDIT.ERROR: The FTR Exemption or AES Citation you provided is not valid for EEI.",
            ),
        )
    }

    @Test
    fun `POSTAL_CODE_MISMATCH maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.POSTAL_CODE_MISMATCH,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "The postal code 90210 is invalid for the state CA",
            ),
        )
    }

    @Test
    fun `STREET_TOO_SHORT maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.STREET_TOO_SHORT,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "STREETLINE1.TOO.SHORT: street line must be at least 3 characters",
            ),
        )
    }

    @Test
    fun `CITY_TOO_SHORT maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.CITY_TOO_SHORT,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "CITY.TOO.SHORT: We are unable to process this request. Please try again later or contact FedEx Customer Service.",
            ),
        )
    }

    @Test
    fun `RECIPIENT_EMAIL_INVALID maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.RECIPIENT_EMAIL_INVALID,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "to_address.contact.email: Invalid email address",
            ),
        )
    }

    @Test
    fun `RECIPIENT_EMAIL_INVALID maps from carrier recipient email messages`() {
        listOf(
            "The first Email Address used for Quantum View Notification - Ship Notification " +
                "exceeds the maximum length of 50 characters",
            "ShipTo EmailAddress cannot exceed a length of 50 characters",
            "Consignee Email address field consists of invalid email format",
            "Invalid email address: consignment[0].deliveryDetails.notificationDetails.email",
        ).forEach { message ->
            assertMappedError(
                expectedType = Type.RECIPIENT_EMAIL_INVALID,
                error = easyPostError(code = SHIPMENT_POSTAGE_FAILURE, message = message),
            )
        }
    }

    @Test
    fun `RECIPIENT_EMAIL_INVALID maps from a notification email field error`() {
        assertMappedError(
            expectedType = Type.RECIPIENT_EMAIL_INVALID,
            error = easyPostError(
                code = "SHIPMENT.OPTIONS.INVALID",
                message = "The provided options are not valid.",
                errors = listOf(
                    EasyPostError.Error.FieldError(
                        field_ = "notifications[1]destination",
                        message = "[\"invalid value, must be a valid email address\"]",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `UPS DAP pickup contact email errors map to UNACTIONABLE`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = "422",
                message = "Missing or Invalid Email Address in Pickup contact information.",
            ),
        )
    }

    @Test
    fun `other errors that mention email are not mapped to RECIPIENT_EMAIL_INVALID`() {
        listOf(
            easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "Email notifications are not available for this service.",
            ),
            easyPostError(
                code = "PARAMETER.INVALID",
                message = "Invalid parameter.",
                errors = listOf(
                    EasyPostError.Error.FieldError(
                        field_ = "from_address.email",
                        message = "[\"invalid value, must be a valid email address\"]",
                    ),
                ),
            ),
        ).forEach { error ->
            assertEasyPostException(
                expectedType = Type.UNKNOWN,
                expectedDebugMessage = easyPostDebugMessage(error),
                expectedHttpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
            ) {
                handle(failureResponse(status = 422, error = error))
            }
        }
    }

    @Test
    fun `print_custom_1 length errors map to UNACTIONABLE`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "print_custom_1: Longer than maximum length 35",
            ),
        )
    }

    @Test
    fun `UPS name and company length errors map to INVALID_ADDRESS_DATA`() {
        listOf(
            "Error in parsing request XML:Error: cvc-minLength-valid: Value 's' with length = '1' is not " +
                "facet-valid with respect to minLength '2' for type 'PersonName'. at line 35, column 43",
            "Error in parsing request XML:Error: cvc-minLength-valid: Value 'X' with length = '1' is not " +
                "facet-valid with respect to minLength '2' for type 'CompanyNameValidator'. at line 25, column 45",
        ).forEach { message ->
            assertMappedError(
                expectedType = Type.INVALID_ADDRESS_DATA,
                error = easyPostError(code = SHIPMENT_POSTAGE_FAILURE, message = message),
            )
        }
    }

    @Test
    fun `ADDRESS_REQUIRES_HOME_DELIVERY maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.ADDRESS_REQUIRES_HOME_DELIVERY,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "REQUESTEDSHIPMENT.SERVICETYPEANDADDRESS.MISMATCH: Based on the information " +
                    "entered this shipment qualifies for FedEx Home Delivery. Please resubmit your request as " +
                    "FedEx Home Delivery to continue with the shipment.",
            ),
        )
    }

    @Test
    fun `FEDEX_HOME_DELIVERY_PARCEL_TOO_LARGE maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.FEDEX_HOME_DELIVERY_PARCEL_TOO_LARGE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "GROUND_HOME_DELIVERY parcels have a 108\" max length and a 165\" max length plus girth.",
            ),
        )
    }

    @Test
    fun `FEDEX_GROUND_PARCEL_TOO_LARGE maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.FEDEX_GROUND_PARCEL_TOO_LARGE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "FEDEX_GROUND parcels have a 108\" max length and a 165\" max length plus girth.",
            ),
        )
    }

    @Test
    fun `PARCEL_TOO_HEAVY maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.PARCEL_TOO_HEAVY,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "Maximum value exceeded: consignment[0].totalWeight",
            ),
        )
    }

    @Test
    fun `SERVICE_UNAVAILABLE_ROUTE maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.SERVICE_UNAVAILABLE_ROUTE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "The selected service is not available from the origin to the destination.",
            ),
        )
    }

    @Test
    fun `CURRENCY_INVALID maps to UNACTIONABLE`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "CURRENCY.TYPE.INVALID: The currency type you selected is invalid. Please select another currency type.",
            ),
        )
    }

    @Test
    fun `CUSTOMS_INFO_REQUIRED maps to UNACTIONABLE`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = "SHIPMENT.CUSTOMS_INFO.REQUIRED",
                message = "Unable to proceed, 'customs_info' is required for international shipments, shipments bound for US military bases, or US territories. Please see https://docs.easypost.com/docs/customs-infos for more information.",
            ),
        )
    }

    @Test
    fun `RECIPIENT_TAX_ID_TOO_LONG maps to UNACTIONABLE`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "to_address.federal_tax_id: Longer than maximum length 20",
            ),
        )
    }

    @Test
    fun `SOLD_TO_TAX_ID_INVALID maps to UNACTIONABLE`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "Invalid sold to tax identification number",
            ),
        )
    }

    @Test
    fun `DECLARED_VALUE_MISSING maps to UNACTIONABLE`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "declared value is missing for customs",
            ),
        )
    }

    @Test
    fun `INVALID_OR_MISSING_TAX_SHIP_FROM maps from message`() {
        assertMappedError(
            expectedType = Type.INVALID_OR_MISSING_TAX_SHIP_FROM,
            error = easyPostError(
                code = "BAD_REQUEST",
                message = "Invalid or missing ShipFrom tax identification",
            ),
        )
    }

    @Test
    fun `INVALID_OR_MISSING_TAX_SHIP_TO maps from message`() {
        assertMappedError(
            expectedType = Type.INVALID_OR_MISSING_TAX_SHIP_TO,
            error = easyPostError(
                code = "BAD_REQUEST",
                message = "Missing or Invalid ShipTo tax identification",
            ),
        )
    }

    @Test
    fun `FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT maps from shipment postage failure message`() {
        assertMappedError(
            expectedType = Type.FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "COMMODITYWEIGHT.GREATERTHAN.PACKAGEWEIGHT: Total commodities weight is greater than the " +
                    "package weight. Please check each commodities weight entered.",
            ),
        )
    }

    @Test
    fun `TIN_LENGTH_EXCEEDED still maps for UPS 18 character limit`() {
        assertMappedError(
            expectedType = Type.TIN_LENGTH_EXCEEDED,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "TIN Number can not exceed 18 characters",
            ),
        )
    }

    @Test
    fun `CARRIER_UNAVAILABLE maps from SHIPMENT POSTAGE TIMED OUT code`() {
        assertMappedError(
            expectedType = Type.CARRIER_UNAVAILABLE,
            error = easyPostError(
                code = "SHIPMENT.POSTAGE.TIMED_OUT",
                message = "Postage purchase timed out",
            ),
            expectedHttpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
        )
    }

    @Test
    fun `CARRIER_UNAVAILABLE maps from TIMEOUT_EXCEEDED 504`() {
        val error = easyPostError(
            code = "TIMEOUT_EXCEEDED",
            message = "The request could not be completed because an internal timeout was exceeded.",
        )
        TestWarningAppender.reset()
        assertEasyPostException(
            expectedType = Type.CARRIER_UNAVAILABLE,
            expectedDebugMessage = easyPostDebugMessage(error),
            expectedHttpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
        ) {
            handle(failureResponse(status = 504, error = error))
        }
        assertUnstructuredWarnings(errorMessage = error.message!!)
        assertNoStructuredEasyPostWarnings()
    }

    @Test
    fun `CARRIER_UNAVAILABLE maps from XML shipping system unavailable message`() {
        assertMappedError(
            expectedType = Type.CARRIER_UNAVAILABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "XML Shipping System is unavailable, please try again later",
            ),
            expectedHttpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
        )
    }

    @Test
    fun `CARRIER_UNAVAILABLE maps from INTERNAL SERVER ERROR message`() {
        assertMappedError(
            expectedType = Type.CARRIER_UNAVAILABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "INTERNAL.SERVER.ERROR: carrier internal error",
            ),
            expectedHttpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
        )
    }

    @Test
    fun `UNACTIONABLE maps from shipper number cannot be used message`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "The Shipper's shipper number cannot be used for this shipment",
            ),
        )
    }

    @Test
    fun `UNACTIONABLE maps from missing or invalid shipper number message`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "Missing or invalid shipper number",
            ),
        )
    }

    @Test
    fun `UNACTIONABLE maps from invalid authentication information message`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "Invalid Authentication Information",
            ),
        )
    }

    @Test
    fun `BAD_REQUEST with malformed syntax and rate mismatch field error maps to RATE_MISMATCH`() {
        assertMappedError(
            expectedType = Type.RATE_MISMATCH,
            error = easyPostError(
                code = "BAD_REQUEST",
                message = "The request could not be understood by the server due to malformed syntax.",
                errors = listOf(
                    EasyPostError.Error.FieldError(
                        message = """400 Bad Request, response: {"code":"BAD_REQUEST","message":"The request could not be understood by the server due to malformed syntax.","errors":["rate mismatch during purchase: re-rate shipment and retry purchase."]}""",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `ADDRESS VERIFY FAILURE with address not found field error maps to ADDRESS_VERIFY_ADDRESS_NOT_FOUND`() {
        assertAddressVerifyFailureMapped(
            expectedType = Type.ADDRESS_VERIFY_ADDRESS_NOT_FOUND,
            fieldErrorMessages = listOf("Address not found"),
        )
    }

    @Test
    fun `ADDRESS VERIFY FAILURE with house number invalid field error maps to ADDRESS_VERIFY_HOUSE_NUMBER_INVALID`() {
        assertAddressVerifyFailureMapped(
            expectedType = Type.ADDRESS_VERIFY_HOUSE_NUMBER_INVALID,
            fieldErrorMessages = listOf("House number is invalid"),
        )
    }

    @Test
    fun `ADDRESS VERIFY FAILURE with house number missing field error maps to ADDRESS_VERIFY_HOUSE_NUMBER_MISSING`() {
        assertAddressVerifyFailureMapped(
            expectedType = Type.ADDRESS_VERIFY_HOUSE_NUMBER_MISSING,
            fieldErrorMessages = listOf("House number is missing"),
        )
    }

    @Test
    fun `ADDRESS VERIFY FAILURE prioritizes house number missing over other field errors`() {
        assertAddressVerifyFailureMapped(
            expectedType = Type.ADDRESS_VERIFY_HOUSE_NUMBER_MISSING,
            fieldErrorMessages = listOf(
                "Address not found",
                "House number is invalid",
                "House number is missing",
            ),
        )
    }

    @Test
    fun `ADDRESS VERIFY FAILURE prioritizes house number invalid over address not found`() {
        assertAddressVerifyFailureMapped(
            expectedType = Type.ADDRESS_VERIFY_HOUSE_NUMBER_INVALID,
            fieldErrorMessages = listOf(
                "Address not found",
                "House number is invalid",
            ),
        )
    }

    @Test
    fun `ADDRESS VERIFY FAILURE without field errors remains unmapped`() {
        val error = addressVerifyFailureError()
        TestWarningAppender.reset()

        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = easyPostDebugMessage(error),
            expectedHttpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        ) {
            handle(failureResponse(status = 422, error = error))
        }
        assertUnstructuredWarnings(errorMessage = error.message!!)
        val entry = TestWarningAppender.takeLastEntryContaining { it.message == "unmapped EasyPost error" }
        assertThat(entry).isNotNull()
        with(entry?.metadata.orEmpty()) {
            assertThat(this).containsEntry("easyPostErrorCode", "ADDRESS.VERIFY.FAILURE")
            assertThat(this).containsEntry("easyPostErrorMessage", "Unable to verify address.")
            assertThat(this).containsEntry("httpStatus", HttpStatus.Code.UNPROCESSABLE_ENTITY.code)
            assertThat(this).containsEntry("errors", listOf<EasyPostError.Error.FieldError>())
        }
    }

    @Test
    fun `ADDRESS VERIFY FAILURE with unrecognized field error remains unmapped`() {
        val fieldErrors = listOf(
            EasyPostError.Error.FieldError(message = "Unrecognized verification issue"),
        )
        val error = addressVerifyFailureError(fieldErrors = fieldErrors)
        TestWarningAppender.reset()

        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = easyPostDebugMessage(error),
            expectedHttpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        ) {
            handle(failureResponse(status = 422, error = error))
        }
        assertUnstructuredWarnings(errorMessage = error.message!!)
        val entry = TestWarningAppender.takeLastEntryContaining { it.message == "unmapped EasyPost error" }
        assertThat(entry).isNotNull()
        with(entry?.metadata.orEmpty()) {
            assertThat(this).containsEntry("easyPostErrorCode", "ADDRESS.VERIFY.FAILURE")
            assertThat(this).containsEntry("easyPostErrorMessage", "Unable to verify address.")
            assertThat(this).containsEntry("httpStatus", HttpStatus.Code.UNPROCESSABLE_ENTITY.code)
            assertThat(this).containsEntry("errors", fieldErrors)
        }
    }

    @Test
    fun `ADDRESS VERIFY FAILURE with a required street field error maps to INVALID_ADDRESS_DATA`() {
        assertMappedError(
            expectedType = Type.INVALID_ADDRESS_DATA,
            error = addressVerifyFailureError(
                fieldErrors = listOf(EasyPostError.Error.FieldError(field_ = "street1", message = "Required")),
            ),
        )
    }

    @Test
    fun `SHIP_FROM_PHONE_NUMBER_INVALID maps from SHIPMENT POSTAGE FAILURE message`() {
        assertMappedError(
            expectedType = Type.SHIP_FROM_PHONE_NUMBER_INVALID,
            error = easyPostError(
                code = SHIPMENT_POSTAGE_FAILURE,
                message = "Invalid FromAddress phone number",
            ),
        )
    }

    @Test
    fun `SHIP_FROM_PHONE_NUMBER_INVALID maps from a missing end shipper phone field error`() {
        assertMappedError(
            expectedType = Type.SHIP_FROM_PHONE_NUMBER_INVALID,
            error = easyPostError(
                code = "PARAMETER.REQUIRED",
                message = "Missing required parameter.",
                errors = listOf(
                    EasyPostError.Error.FieldError(
                        field_ = "end_shipper.address.phone",
                        message = "is required but missing",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `SHIP_FROM_PHONE_NUMBER_INVALID maps from a malformed request with a from address phone field error`() {
        assertMappedError(
            expectedType = Type.SHIP_FROM_PHONE_NUMBER_INVALID,
            error = easyPostError(
                code = "BAD_REQUEST",
                message = "The request could not be understood by the server due to malformed syntax.",
                errors = listOf(
                    EasyPostError.Error.FieldError(message = "Invalid FromAddress phone number: must be 10 digits."),
                ),
            ),
        )
    }

    @Test
    fun `ADDRESS_CHARACTER_INVALID maps from non-English character message`() {
        assertMappedError(
            expectedType = Type.ADDRESS_CHARACTER_INVALID,
            error = easyPostError(
                code = "422",
                message = "Request contains non-English character or invalid string length",
            ),
        )
    }

    @Test
    fun `ADDRESS VERIFY FAILURE with mismatched error message remains unmapped`() {
        val error = easyPostError(
            code = "ADDRESS.VERIFY.FAILURE",
            message = "Different verification failure message",
            errors = listOf(EasyPostError.Error.FieldError(message = "Address not found")),
        )
        TestWarningAppender.reset()

        assertEasyPostException(
            expectedType = Type.UNKNOWN,
            expectedDebugMessage = easyPostDebugMessage(error),
            expectedHttpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        ) {
            handle(failureResponse(status = 422, error = error))
        }
        assertUnstructuredWarnings(errorMessage = error.message!!)
        val entry = TestWarningAppender.takeLastEntryContaining { it.message == "unmapped EasyPost error" }
        assertThat(entry).isNotNull()
        with(entry?.metadata.orEmpty()) {
            assertThat(this).containsEntry("easyPostErrorCode", "ADDRESS.VERIFY.FAILURE")
            assertThat(this).containsEntry("easyPostErrorMessage", "Different verification failure message")
            assertThat(this).containsEntry("httpStatus", HttpStatus.Code.UNPROCESSABLE_ENTITY.code)
            assertThat(this).containsEntry("errors", error.errors)
        }
    }

    @Test
    fun `UNACTIONABLE maps from SHIPMENT POSTAGE CORRUPT RESPONSE code with JSON blob`() {
        assertMappedError(
            expectedType = Type.UNACTIONABLE,
            error = easyPostError(
                code = "SHIPMENT.POSTAGE.CORRUPT_RESPONSE",
                message = "{\"error\":{\"code\":\"SYSTEM.UNEXPECTED.ERROR\",\"message\":\"An unexpected error occurred\"}}",
            ),
        )
    }

    @Test
    fun `SHIPMENT POSTAGE CORRUPT RESPONSE message substring maps to SHIPMENT_POSTAGE_CORRUPT_RESPONSE`() {
        val corruptResponseMessage = "Unable to complete shipment purchase: the carrier " +
            "responded incorrectly to our request. Please try again or contact support"
        assertMappedError(
            expectedType = Type.SHIPMENT_POSTAGE_CORRUPT_RESPONSE,
            error = easyPostError(
                code = "SHIPMENT.POSTAGE.CORRUPT_RESPONSE",
                message = corruptResponseMessage,
            ),
        )
    }

    private fun assertAddressVerifyFailureMapped(
        expectedType: Type,
        fieldErrorMessages: List<String>,
    ) {
        val fieldErrors = fieldErrorMessages.map { message ->
            EasyPostError.Error.FieldError(message = message)
        }
        assertMappedError(
            expectedType = expectedType,
            error = addressVerifyFailureError(fieldErrors = fieldErrors),
        )
    }

    private fun addressVerifyFailureError(
        fieldErrors: List<EasyPostError.Error.FieldError> = listOf(),
    ): EasyPostError.Error {
        return easyPostError(
            code = "ADDRESS.VERIFY.FAILURE",
            message = "Unable to verify address.",
            errors = fieldErrors,
        )
    }

    private fun assertMappedError(
        expectedType: Type,
        error: EasyPostError.Error,
        expectedHttpStatus: HttpStatus.Code = HttpStatus.Code.BAD_REQUEST,
    ) {
        TestWarningAppender.reset()
        assertEasyPostException(
            expectedType = expectedType,
            expectedDebugMessage = easyPostDebugMessage(error),
            expectedHttpStatus = expectedHttpStatus,
        ) {
            handle(failureResponse(status = 422, error = error))
        }
        assertUnstructuredWarnings(errorMessage = error.message!!)
        assertNoStructuredEasyPostWarnings()
    }

    private fun assertEasyPostException(
        expectedType: Type,
        expectedDebugMessage: String?,
        expectedHttpStatus: HttpStatus.Code,
        action: () -> Unit,
    ) {
        assertThatThrownBy(action)
            .isInstanceOf<EasyPostShipmentServiceException>()
            .satisfies { throwable ->
                val exception = throwable as EasyPostShipmentServiceException
                with(exception) {
                    assertThat(type).isEqualTo(expectedType)
                    assertThat(debugMessage).isEqualTo(expectedDebugMessage)
                    assertThat(httpStatus).isEqualTo(expectedHttpStatus)
                }
            }
    }

    private fun assertUnstructuredWarnings(errorMessage: String) {
        assertThat(TestWarningAppender.removeLastMessageContaining("EasyPost error message: $errorMessage")).isNotNull()
        assertThat(TestWarningAppender.removeLastMessageContaining("EasyPost error errors:")).isNotNull()
    }

    private fun assertStructuredWarning(
        message: String,
        expectedErrorCode: String,
        expectedErrorMessage: String,
        expectedHttpStatus: HttpStatus.Code,
    ) {
        val entry = TestWarningAppender.takeLastEntryContaining { it.message == message }
        assertThat(entry).isNotNull()
        with(entry?.metadata.orEmpty()) {
            assertThat(this).containsEntry("easyPostErrorCode", expectedErrorCode)
            assertThat(this).containsEntry("easyPostErrorMessage", expectedErrorMessage)
            assertThat(this).containsEntry("httpStatus", expectedHttpStatus.code)
            assertThat(this).containsEntry("errors", rawErrors)
        }
    }

    private fun assertNoStructuredEasyPostWarnings() {
        assertThat(
            TestWarningAppender.takeLastEntryContaining {
                it.message == "mapped EasyPost error" || it.message == "unmapped EasyPost error"
            },
        ).isNull()
    }

    private fun assertNoEasyPostWarnings() {
        assertThat(TestWarningAppender.takeEntries()).noneMatch { it.message.contains("EasyPost error") }
    }

    private fun easyPostDebugMessage(error: EasyPostError.Error): String {
        return easyPostDebugMessage(error.code, error.message, error.errors)
    }

    private fun easyPostDebugMessage(
        code: String?,
        message: String?,
        errors: List<EasyPostError.Error.FieldError>,
    ): String {
        val baseMessage = "easyPostCode=$code; easyPostMessage=$message"
        if (errors.isEmpty()) {
            return baseMessage
        }
        return "$baseMessage; ${gson.toJson(object { val errors = errors })}"
    }

    private fun easyPostError(
        code: String = UNMAPPED_ERROR_CODE,
        message: String = UNMAPPED_ERROR_MESSAGE,
        errors: List<EasyPostError.Error.FieldError> = rawErrors,
    ): EasyPostError.Error {
        return EasyPostError.Error(
            code = code,
            message = message,
            errors = errors,
        )
    }

    private fun <T> failureResponse(
        status: Int,
        error: EasyPostError.Error,
    ): RetrofitResult<T, String> {
        val body = gson.toJson(EasyPostError(error = error))
        return failureResponse(status = status, rawFailure = body)
    }

    private fun <T> failureResponse(
        status: Int,
        rawFailure: String,
    ): RetrofitResult<T, String> {
        return RetrofitResult(
            response = Response.error(status, rawFailure.toResponseBody(JSON_MEDIA_TYPE)),
            failure = rawFailure,
        )
    }

    private fun successOrderResponse(order: EasyPostOrder): RetrofitResult<EasyPostOrder, String> {
        return RetrofitResult(
            response = Response.success(order),
            success = order,
        )
    }

    private fun <T> handle(response: RetrofitResult<T, String>): T {
        return processor.handleEasyPostResponse(
            response = response,
            apiSource = ShipmentMetrics.CarrierMessageApiSource.CREATE_ORDER,
        )
    }
}
