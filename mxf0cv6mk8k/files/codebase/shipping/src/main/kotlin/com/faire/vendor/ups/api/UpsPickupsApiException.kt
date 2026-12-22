package com.faire.vendor.ups.api

internal class UpsPickupsApiException(
    val errorType: ErrorType,
    val errorCode: String?,
    override val message: String?,
) : RuntimeException(message) {

    enum class ErrorType {
        INVALID_PICKUP_ADDRESS,
        INVALID_PICKUP_ADDRESS_ADDRESS_LINE,
        INVALID_PICKUP_ADDRESS_CITY,
        INVALID_PICKUP_ADDRESS_STATE_OR_PROVINCE,
        INVALID_PICKUP_ADDRESS_POSTAL_CODE,
        INVALID_PICKUP_ADDRESS_COUNTRY_CODE,
        INVALID_PICKUP_REQUEST_ALTERNATE_ADDRESS_INDICATOR,
        INVALID_PICKUP_ADDRESS_RESIDENTIAL_INDICATOR,
        INVALID_PICKUP_REQUEST_SERVICE_DATE_OPTION_02,
        INVALID_PICKUP_REQUEST_SERVICE_DATE_OPTION_03,
        INVALID_PICKUP_REFERENCE_NUMBER_02,
        INVALID_PICKUP_PHONE_NUMBER,
        INVALID_PICKUP_NONSERVICEABLE_AREA,
        UNKNOWN_PICKUP_REQUEST_ERROR,
        ;

        companion object {
            fun fromErrorCode(errorCode: String?): ErrorType {
                val errorType = when (errorCode) {
                    "9500503" -> INVALID_PICKUP_ADDRESS
                    "9500504" -> INVALID_PICKUP_ADDRESS_CITY
                    "9500505" -> INVALID_PICKUP_ADDRESS_STATE_OR_PROVINCE
                    "9500506" -> INVALID_PICKUP_ADDRESS_POSTAL_CODE
                    "9500507" -> INVALID_PICKUP_ADDRESS_COUNTRY_CODE
                    "9500531" -> INVALID_PICKUP_ADDRESS_ADDRESS_LINE
                    "9500537" -> INVALID_PICKUP_PHONE_NUMBER
                    "9500548" -> INVALID_PICKUP_REQUEST_ALTERNATE_ADDRESS_INDICATOR
                    "9500561" -> INVALID_PICKUP_ADDRESS_RESIDENTIAL_INDICATOR
                    "9500590" -> INVALID_PICKUP_REQUEST_SERVICE_DATE_OPTION_02
                    "9500603" -> INVALID_PICKUP_REQUEST_SERVICE_DATE_OPTION_03
                    "9500654" -> INVALID_PICKUP_REFERENCE_NUMBER_02
                    "9510116" -> INVALID_PICKUP_NONSERVICEABLE_AREA
                    else -> UNKNOWN_PICKUP_REQUEST_ERROR
                }
                return errorType
            }
        }
    }
}
