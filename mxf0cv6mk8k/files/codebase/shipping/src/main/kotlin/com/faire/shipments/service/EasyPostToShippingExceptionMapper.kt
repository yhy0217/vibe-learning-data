package com.faire.shipments.service

import com.faire.shipments.service.ShippingServiceException.Type
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException

internal object EasyPostToShippingExceptionMapper {
    fun toShippingServiceException(exception: EasyPostShipmentServiceException): ShippingServiceException {
        return ShippingServiceException(
            type = exception.toShippingServiceExceptionType(),
            localizedMessage = exception.localizedMessage,
            debugMessage = exception.debugMessage,
            httpStatus = exception.httpStatus,
        )
    }

    private fun EasyPostShipmentServiceException.toShippingServiceExceptionType(): Type {
        return when (type) {
            EasyPostShipmentServiceException.Type.RATE_MISMATCH -> Type.VENDOR_ERROR_REFETCH_RATES
            else -> Type.VENDOR_ERROR_DISPLAY_MESSAGE
        }
    }
}
