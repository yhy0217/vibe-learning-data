package com.faire.vendor.fedex

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.BadRequestException
import com.faire.common.fromJsonSafe
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.fedex.FedExAssociatedShipmentsRequest
import com.faire.proto.fedex.FedExAssociatedShipmentsResponse
import com.faire.proto.fedex.FedExErrorResponse
import com.faire.proto.fedex.FedExTrackByTrackingNumberRequest
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse
import com.faire.proto.fedex.TrackingNumberInfo
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_FEDEX_TRACK_API_2
import com.faire.vendor.fedex.api.FedExServiceAccount
import com.faire.vendor.fedex.api.FedExServiceApi
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import retrofit2.Response
import kotlin.random.Random

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Client for FedEx Track API
 */
@Singleton
class FedExTrackApiClient @Inject internal constructor(
    private val serviceApis: Map<FedExServiceAccount, @JvmSuppressWildcards FedExServiceApi>,
    private val gson: Gson,
    private val settings: Settings,
) {
    fun track(
        trackingNumbers: List<String>,
    ): FedExTrackByTrackingNumberResponse {
        val fedExServiceApi = getFedexServiceApi()

        val request = FedExTrackByTrackingNumberRequest(
            includeDetailedScans = true,
            trackingInfo = trackingNumbers.map { trackingNumber ->
                FedExTrackByTrackingNumberRequest.TrackingInfo(
                    trackingNumberInfo = TrackingNumberInfo(
                        trackingNumber = trackingNumber,
                    ),
                )
            },
        )
        val response = fedExServiceApi
            .trackByTrackingNumber(request)
            .execute()

        return response.body() ?: throw createException(response)
    }

    fun getAssociatedShipments(
        masterTrackingNumber: String,
        associatedType: String = "STANDARD_MPS",
    ): FedExAssociatedShipmentsResponse {
        val fedExServiceApi = getFedexServiceApi()

        val request = FedExAssociatedShipmentsRequest(
            associatedType = associatedType,
            masterTrackingNumberInfo = FedExAssociatedShipmentsRequest.MasterTrackingNumberInfo(
                trackingNumberInfo = TrackingNumberInfo(
                    trackingNumber = masterTrackingNumber,
                ),
            ),
        )

        val response = fedExServiceApi
            .getAssociatedShipments(request)
            .execute()

        return response.body() ?: throw createException(response)
    }

    private fun <T> createException(response: Response<T>): BadRequestException {
        val errorMessage = response.errorBody()?.string()
            ?.let { gson.fromJsonSafe<FedExErrorResponse>(it) }
            ?.errors?.firstOrNull()
            ?.message ?: "An exception occurred"
        logger.warn("Error occurred on FedEx Track API: $errorMessage")
        return badRequest(errorMessage)
    }

    private fun getFedexServiceApi(): FedExServiceApi {
        val alternateTrackApi = if (settings.get(ENABLE_FEDEX_TRACK_API_2) && Random.nextBoolean()) {
            serviceApis[FedExServiceAccount.FEDEX_GLOBAL_TRACK_2]
        } else {
            null
        }

        return alternateTrackApi
            ?: serviceApis[FedExServiceAccount.FEDEX_GLOBAL_TRACK]
            ?: throw IllegalStateException("Missing ServiceAPI for FedEx Track")
    }
}
