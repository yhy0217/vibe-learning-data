package com.faire.vendor.dhl.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.interceptors.LogOutboundApiCall
import com.faire.interceptors.NoMethodLevelOutboundApiLogRedaction
import com.faire.proto.dhl.DhlAddressValidateResponse
import com.faire.proto.dhl.DhlCreatePickupRequest
import com.faire.proto.dhl.DhlCreatePickupResponse
import com.faire.proto.dhl.DhlErrorResponse
import com.faire.proto.dhl.DhlTrackShipmentResponse
import com.faire.proto.dhl.DhlUploadImageRequest
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@TagProductArea(ProductArea.SHIPPING)
internal interface DhlServiceApi {
    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("pickups")
    fun createPickup(@Body request: DhlCreatePickupRequest): Call<DhlCreatePickupResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @DELETE("pickups/{dispatchConfirmationNumber}")
    fun cancelPickup(
        @Path("dispatchConfirmationNumber") dispatchConfirmationNumber: String,
        @Query("requestorName") requestorName: String,
        @Query("reason") reason: String,
    ): Call<DhlErrorResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @GET("address-validate")
    fun validateAddress(
        @Query("type") type: String,
        @Query("countryCode") countryCode: String,
        @Query("postalCode") postalCode: String,
    ): Call<DhlAddressValidateResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @PATCH("shipments/{shipmentTrackingNumber}/upload-image")
    fun uploadImage(
        @Path("shipmentTrackingNumber") shipmentTrackingNumber: String,
        @Body request: DhlUploadImageRequest,
    ): Call<Unit>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @GET("shipments/{shipmentTrackingNumber}/tracking")
    fun trackShipment(
        @Path("shipmentTrackingNumber") shipmentTrackingNumber: String,
        /**
         * Available values : all-checkpoints, last-checkpoint, shipment-details-only, advance-shipment, bbx-children
         * Default value : all-checkpoints
         */
        @Query("trackingView") trackingView: String? = null,
        /**
         * Available values : shipment, piece, all
         * Default value : shipment
         */
        @Query("levelOfDetail") levelOfDetail: String? = null,
    ): Call<DhlTrackShipmentResponse>
}
