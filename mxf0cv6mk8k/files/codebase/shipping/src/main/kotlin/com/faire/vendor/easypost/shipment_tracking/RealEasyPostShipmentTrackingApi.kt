package com.faire.vendor.easypost.shipment_tracking

import com.faire.FaireEntity
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecute
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTracker
import com.faire.shipments.toShipmentTrackingCarrier
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShipmentTrackingApi
import com.faire.vendor.easypost.api.TrackerCreationResult
import com.faire.vendor.easypost.service.EasyPostServiceApiSelector
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class RealEasyPostShipmentTrackingApi @Inject constructor(
    private val easyPostServiceApiSelector: EasyPostServiceApiSelector,
    @FaireEntity private val easyPostServiceApi: EasyPostServiceApi,
    private val gson: Gson,
) : EasyPostShipmentTrackingApi {
    override fun getTracker(trackingCode: String): ShipmentTracker? {
        val getTrackersResponse = easyPostServiceApi
            .getTrackers(trackingCode)
            .safeExecute(logErrors = true)

        val easyPostTrackers = getTrackersResponse.success ?: listOf()
        return easyPostTrackers
            .firstOrNull { it.tracking_code == trackingCode }
            ?.toShipmentTracker()
    }

    override fun getTrackerById(carrier: ShipmentTrackingCarrier?, vendorTrackerId: String): ShipmentTracker? {
        val userType = if (carrier == ShipmentTrackingCarrier.UPS_DAP) {
            EasyPostUserType.CHILD_USER
        } else {
            EasyPostUserType.PARENT_USER
        }

        val getTrackerResponse = easyPostServiceApiSelector
            .getForUserType(userType)
            .getTracker(vendorTrackerId)
            .safeExecute(logErrors = true)
        return getTrackerResponse.success?.toShipmentTracker()
    }

    override fun createTracker(
        trackingCode: String,
        carrier: ShipmentCarrier?,
    ): ShipmentTracker? {
        logger.info("EasyPost createTracker request: trackingCode: $trackingCode; carrier: ${carrier?.displayName}")
        val userType = if (carrier == ShipmentCarrier.UPS_DAP) {
            EasyPostUserType.CHILD_USER
        } else {
            EasyPostUserType.PARENT_USER
        }
        val createTrackerResponse = easyPostServiceApiSelector
            .getForUserType(userType)
            .createTracker(trackingCode, carrierForTracking(trackingCode, carrier)?.easyPostName)
            .safeExecute(logErrors = false)
        logger.info("EasyPost createTracker response: ${gson.toJson(createTrackerResponse.response?.body())}")
        return createTrackerResponse.success?.toShipmentTracker()
    }

    override fun createTrackerForValidation(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        brandProvidedCarrier: String?,
    ): TrackerCreationResult {
        val trackingCarrier = carrierForTracking(trackingCode, carrier)
        val carrierString = trackingCarrier?.easyPostName ?: brandProvidedCarrier
        logger.info("EasyPost createTrackerForValidation: trackingCode=$trackingCode; carrier=$carrierString")
        val userType = if (carrier == ShipmentCarrier.UPS_DAP) {
            EasyPostUserType.CHILD_USER
        } else {
            EasyPostUserType.PARENT_USER
        }
        val result = easyPostServiceApiSelector
            .getForUserType(userType)
            .createTracker(trackingCode, carrierString)
            .safeExecute(logErrors = false)

        val tracker = result.success?.toShipmentTracker()
        if (tracker != null) {
            val validationTracker = if (trackingCarrier != carrier) {
                tracker.copy(carrier = carrier?.toShipmentTrackingCarrier())
            } else {
                tracker
            }
            return TrackerCreationResult.Success(tracker = validationTracker)
        }

        val parsedError = parseError(result.failure)
        val errorCode = parsedError?.code?.let { massageErrorCode(it, parsedError.message) }
        return TrackerCreationResult.Failure(
            errorCode = errorCode ?: UNKNOWN_ERROR_CODE,
        )
    }

    private fun carrierForTracking(trackingCode: String, carrier: ShipmentCarrier?): ShipmentCarrier? {
        return if (DhlEcommerceUspsRouting.usesUsps(carrier, trackingCode)) {
            ShipmentCarrier.USPS
        } else {
            carrier
        }
    }

    private fun parseError(errorBody: String?): EasyPostError? {
        errorBody ?: return null
        return try {
            gson.fromJson(errorBody, EasyPostErrorResponse::class.java)?.error
        } catch (_: JsonSyntaxException) {
            null
        }
    }

    companion object {
        private const val UNSUPPORTED_CARRIER_MESSAGE = "carrier you have provided is not supported"
        const val UNKNOWN_ERROR_CODE = "UNKNOWN_ERROR"
        const val UNSUPPORTED_CARRIER_CODE = "TRACKER.UNSUPPORTED_CARRIER"

        /**
         * Rewrites certain error codes to more specific variants that EasyPost should return
         * but doesn't. Specifically, EasyPost has a "TRACKER.UNSUPPORTED_CARRIER" error variant
         * but doesn't actually return it. Instead, they return "TRACKER.INVALID_PARAMS" with
         * a message indicating the carrier is unsupported. Since "TRACKER.INVALID_PARAMS"
         * otherwise indicates a separate issue with the tracking info (e.g., invalid tracking
         * code format), we use the message content to differentiate and return the more
         * specific error code.
         */
        @VisibleForTesting
        internal fun massageErrorCode(code: String, message: String?): String {
            if (code == "TRACKER.INVALID_PARAMS" &&
                message?.contains(UNSUPPORTED_CARRIER_MESSAGE) == true
            ) {
                return UNSUPPORTED_CARRIER_CODE
            }
            return code
        }
    }
}

private data class EasyPostErrorResponse(
    val error: EasyPostError?,
)

private data class EasyPostError(
    val code: String?,
    val message: String?,
)
