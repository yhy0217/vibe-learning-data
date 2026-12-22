package com.faire.vendor.easypost.service

import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.eclipse.jetty.http.HttpStatus
import org.jetbrains.annotations.PropertyKey

class EasyPostShipmentServiceException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val debugMessage: String? = null,
    override val httpStatus: HttpStatus.Code = type.httpStatus,
) : ServiceException(), TypedServiceException<EasyPostShipmentServiceException.Type> {

    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
        val httpStatus: HttpStatus.Code = HttpStatus.Code.BAD_REQUEST,
    ) : TypedServiceException.Type {
        PARAMETERS_INVALID("EasyPostShipmentServiceException.PARAMETERS_INVALID"),
        ADDRESS_CHARACTER_INVALID("EasyPostShipmentServiceException.ADDRESS_CHARACTER_INVALID"),
        ORDER_ALREADY_PURCHASED("EasyPostShipmentServiceException.ORDER_ALREADY_PURCHASED"),
        SHIPMENT_POSTAGE_CORRUPT_RESPONSE("EasyPostShipmentServiceException.SHIPMENT_POSTAGE_CORRUPT_RESPONSE"),
        SHIPMENT_POSTAGE_NO_RESPONSE("EasyPostShipmentServiceException.SHIPMENT_POSTAGE_NO_RESPONSE"),
        SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A(
            localizationKey = "EasyPostShipmentServiceException.SHIPMENT_VALUE_TOO_HIGH_FOR_NOEEI_3037A",
        ),
        FEDEX_STREET_LINE_INVALID("EasyPostShipmentServiceException.FEDEX_STREET_LINE_INVALID"),
        FEDEX_SHIPPER_ZIP_PO_BOX("EasyPostShipmentServiceException.FEDEX_SHIPPER_ZIP_PO_BOX"),
        FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT(
            localizationKey = "EasyPostShipmentServiceException.FEDEX_COMMODITIES_WEIGHT_EXCEED_PACKAGE_WEIGHT",
        ),
        SHIP_TO_POSTAL_CODE_INVALID("EasyPostShipmentServiceException.SHIP_TO_POSTAL_CODE_INVALID"),
        SHIP_FROM_PHONE_NUMBER_INVALID("EasyPostShipmentServiceException.SHIP_FROM_PHONE_NUMBER_INVALID"),
        INVALID_IOSS_NUMBER("EasyPostShipmentServiceException.INVALID_IOSS_NUMBER"),
        RATE_MISMATCH("EasyPostShipmentServiceException.RATE_MISMATCH"),
        INVALID_ADDRESS_DATA("EasyPostShipmentServiceException.INVALID_ADDRESS_DATA"),
        INVALID_OR_MISSING_TAX_SHIP_FROM(
            localizationKey = "EasyPostShipmentServiceException.INVALID_OR_MISSING_TAX_SHIP_FROM",
        ),
        INVALID_OR_MISSING_TAX_SHIP_TO(
            localizationKey = "EasyPostShipmentServiceException.INVALID_OR_MISSING_TAX_SHIP_TO",
        ),
        INVALID_NUMBER_OF_PRODUCTS("EasyPostShipmentServiceException.INVALID_NUMBER_OF_PRODUCTS"),
        TIN_LENGTH_EXCEEDED(localizationKey = "EasyPostShipmentServiceException.TIN_LENGTH_EXCEEDED"),
        REFUND_UNAVAILABLE(localizationKey = "EasyPostShipmentServiceException.TIN_LENGTH_EXCEEDED"),
        SIGNATURE_SERVICE_NOT_AVAILABLE("EasyPostShipmentServiceException.SIGNATURE_SERVICE_NOT_AVAILABLE"),
        SHIPMENT_INSURANCE_ALREADY_PURCHASED("EasyPostShipmentServiceException.SHIPMENT_INSURANCE_ALREADY_PURCHASED"),
        UPS_DAP_MISSING_OR_INVALID_BILLING_ADDRESS("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
        UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
        UPS_DAP_MISSING_OR_INVALID_CONTACT_NAME("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
        UPS_DAP_INVALID_OR_AMBIGUOUS_POSTAL_CODE("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
        UPS_DAP_INVALID_ADDRESS_WITH_CANDIDATES("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
        UPS_DAP_MISSING_PHONE_NUMBER("EasyPostShipmentServiceException.UPS_DAP_INVALID_ADDRESS"),
        ADDRESS_REQUIRES_HOME_DELIVERY("EasyPostShipmentServiceException.ADDRESS_REQUIRES_HOME_DELIVERY"),
        ADDRESS_VERIFY_ADDRESS_NOT_FOUND("EasyPostShipmentServiceException.ADDRESS_VERIFY_ADDRESS_NOT_FOUND"),
        ADDRESS_VERIFY_HOUSE_NUMBER_INVALID(
            localizationKey = "EasyPostShipmentServiceException.ADDRESS_VERIFY_HOUSE_NUMBER_INVALID",
        ),
        ADDRESS_VERIFY_HOUSE_NUMBER_MISSING(
            localizationKey = "EasyPostShipmentServiceException.ADDRESS_VERIFY_HOUSE_NUMBER_MISSING",
        ),
        CARRIER_UNAVAILABLE(
            localizationKey = "EasyPostShipmentServiceException.CARRIER_UNAVAILABLE",
            httpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
        ),
        CITY_TOO_SHORT("EasyPostShipmentServiceException.CITY_TOO_SHORT"),
        FEDEX_GROUND_PARCEL_TOO_LARGE("EasyPostShipmentServiceException.FEDEX_GROUND_PARCEL_TOO_LARGE"),
        FEDEX_HOME_DELIVERY_PARCEL_TOO_LARGE(
            localizationKey = "EasyPostShipmentServiceException.FEDEX_HOME_DELIVERY_PARCEL_TOO_LARGE",
        ),
        PARCEL_TOO_HEAVY("EasyPostShipmentServiceException.PARCEL_TOO_HEAVY"),
        POSTAL_CODE_MISMATCH("EasyPostShipmentServiceException.POSTAL_CODE_MISMATCH"),
        RECIPIENT_EMAIL_INVALID("EasyPostShipmentServiceException.RECIPIENT_EMAIL_INVALID"),
        SERVICE_UNAVAILABLE_ROUTE("EasyPostShipmentServiceException.SERVICE_UNAVAILABLE_ROUTE"),
        STREET_TOO_SHORT("EasyPostShipmentServiceException.STREET_TOO_SHORT"),
        UNACTIONABLE("EasyPostShipmentServiceException.UNACTIONABLE"),
        UNKNOWN("EasyPostShipmentServiceException.UNKNOWN"),
    }
}
