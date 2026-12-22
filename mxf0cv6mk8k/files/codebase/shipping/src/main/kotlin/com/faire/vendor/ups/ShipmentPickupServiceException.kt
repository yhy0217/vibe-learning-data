package com.faire.vendor.ups

import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.jetbrains.annotations.PropertyKey

internal class ShipmentPickupServiceException(
    override val type: ErrorType,
    override val localizedMessage: LocalizedMessage? = type.localizedMessageWithFormatArgs(),
    override val debugMessage: String? = null,
) : ServiceException(), TypedServiceException<ShipmentPickupServiceException.ErrorType> {

    enum class ErrorType(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        UNKNOWN_PICKUP_REQUEST_ERROR,
        PICKUP_NON_SERVICEABLE_AREA("shipment_pickups.error.non_serviceable_area"),
        LATEST_PICKUP_TIME_TOO_EARLY("shipment_pickups.error.select_later_pickup_window"),
        PICKUP_TIME_NOT_IN_WINDOW("shipment_pickups.error.pickup_time_in_window"),
        ;
        companion object {
            fun fromErrorCode(errorCode: String?): ShipmentPickupServiceException {
                val errorType = when (errorCode) {
                    "5005" -> PICKUP_TIME_NOT_IN_WINDOW
                    "9510114" -> LATEST_PICKUP_TIME_TOO_EARLY
                    "9510116" -> PICKUP_NON_SERVICEABLE_AREA
                    else -> UNKNOWN_PICKUP_REQUEST_ERROR
                }
                return ShipmentPickupServiceException(errorType)
            }
        }
    }
}
