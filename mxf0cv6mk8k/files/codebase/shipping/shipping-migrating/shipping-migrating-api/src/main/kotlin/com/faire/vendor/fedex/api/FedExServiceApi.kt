package com.faire.vendor.fedex.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.interceptors.LogOutboundApiCall
import com.faire.interceptors.NoMethodLevelOutboundApiLogRedaction
import com.faire.proto.fedex.FedExAssociatedShipmentsRequest
import com.faire.proto.fedex.FedExAssociatedShipmentsResponse
import com.faire.proto.fedex.FedExCancelPickupRequest
import com.faire.proto.fedex.FedExCancelPickupResponse
import com.faire.proto.fedex.FedExCreatePickupRequest
import com.faire.proto.fedex.FedExCreatePickupResponse
import com.faire.proto.fedex.FedExPickupAvailabilityRequest
import com.faire.proto.fedex.FedExPickupAvailabilityResponse
import com.faire.proto.fedex.FedExTrackByTrackingNumberRequest
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.PUT

/**
 * FedEx API endpoints
 * [Pickups](https://developer.fedex.com/api/en-us/catalog/pickup/v1/docs.html)
 * [Track](https://developer.fedex.com/api/en-us/catalog/track/v1/docs.html)
 */
@TagProductArea(ProductArea.SHIPPING)
interface FedExServiceApi {
    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("pickup/v1/pickups")
    fun createPickup(
        @Body request: FedExCreatePickupRequest,
    ): Call<FedExCreatePickupResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("pickup/v1/pickups/availabilities")
    fun checkPickupAvailability(
        @Body request: FedExPickupAvailabilityRequest,
    ): Call<FedExPickupAvailabilityResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @PUT("pickup/v1/pickups/cancel")
    fun cancelPickup(
        @Body request: FedExCancelPickupRequest,
    ): Call<FedExCancelPickupResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("/track/v1/trackingnumbers")
    fun trackByTrackingNumber(
        @Body request: FedExTrackByTrackingNumberRequest,
    ): Call<FedExTrackByTrackingNumberResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("/track/v1/associatedshipments")
    fun getAssociatedShipments(
        @Body request: FedExAssociatedShipmentsRequest,
    ): Call<FedExAssociatedShipmentsResponse>
}
