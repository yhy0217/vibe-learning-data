package com.faire.shipments.service

import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.eclipse.jetty.http.HttpStatus
import org.jetbrains.annotations.PropertyKey

class ShippingServiceException(
    override val type: Type,
    override val cause: Throwable? = null,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val debugMessage: String? = null,
    val backwardsCompatibilityMessage: String? = null,
    override val httpStatus: HttpStatus.Code = HttpStatus.Code.BAD_REQUEST,
) : ServiceException(), TypedServiceException<ShippingServiceException.Type> {
    override val message: String?
        get() = backwardsCompatibilityMessage

    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        // The specified external order ID is not found through shipping vendor API
        ORDER_ID_NOT_FOUND,
        INCORRECT_API_VENDOR,
        MISSING_API_VENDOR_ORDER_ID,
        SERVICE_NOT_AVAILABLE,
        VENDOR_API_ERROR,
        SOYO_COST_TOO_HIGH("ShippingServiceException.SOYO_COST_TOO_HIGH_WITH_CAP_PERCENTAGE_NO_SWF"),
        SOYO_COST_TOO_HIGH_SWF_AVAILABLE("ShippingServiceException.SOYO_COST_TOO_HIGH_WITH_CAP_PERCENTAGE"),
        SOYO_LABEL_COST_EXCEEDS_MAX("ShippingServiceException.SOYO_LABEL_COST_EXCEEDS_MAX"),
        BUY_LABEL_TIMEOUT("ShippingServiceException.BUY_LABEL_TIMEOUT"),
        VENDOR_ERROR_REFETCH_RATES("ShippingServiceException.VENDOR_ERROR_REFETCH_RATES"),
        VENDOR_ERROR_DISPLAY_MESSAGE("ShippingServiceException.VENDOR_ERROR_DISPLAY_MESSAGE"),
    }
}
