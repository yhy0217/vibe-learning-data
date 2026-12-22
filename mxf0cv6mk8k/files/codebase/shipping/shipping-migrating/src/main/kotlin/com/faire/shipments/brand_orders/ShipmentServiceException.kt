package com.faire.shipments.brand_orders

import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.jetbrains.annotations.PropertyKey

/**
 * Exceptions related to Shipping Service
 */
class ShipmentServiceException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val fieldName: String? = null,
    override val debugMessage: String? = null,
) : ServiceException(), TypedServiceException<ShipmentServiceException.Type> {

    /**
     * Exception Types for [ShipmentServiceException]
     */
    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        ORIGIN_STATE_POSTAL_CODE_MISMATCH(
            localizationKey = "ShipmentServiceException.ORIGIN_STATE_POSTAL_CODE_MISMATCH",
        ),
        DESTINATION_STATE_POSTAL_CODE_MISMATCH(
            localizationKey = "ShipmentServiceException.DESTINATION_STATE_POSTAL_CODE_MISMATCH",
        ),
        SHIPMENTS_ALREADY_CREATED(
            localizationKey = "ShipmentServiceException.SHIPMENTS_ALREADY_CREATED",
        ),
        GENERAL_STATE_POSTAL_CODE_MISMATCH(
            localizationKey = "ShipmentServiceException.GENERAL_STATE_POSTAL_CODE_MISMATCH",
        ),
        MIXED_FULFILLMENT_METHODS(
            localizationKey = "ShipmentServiceException.MIXED_FULFILLMENT_METHODS",
        ),
        NON_UNIQUE_VENDOR_REFERENCE,
    }
}
