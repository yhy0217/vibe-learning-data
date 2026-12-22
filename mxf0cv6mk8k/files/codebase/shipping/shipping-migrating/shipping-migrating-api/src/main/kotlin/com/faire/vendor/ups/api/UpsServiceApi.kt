package com.faire.vendor.ups.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.interceptors.LogOutboundApiCall
import com.faire.interceptors.NoMethodLevelOutboundApiLogRedaction
import com.faire.proto.ups.UpsCancelPickupResponse
import com.faire.proto.ups.UpsCreatePickupRequest
import com.faire.proto.ups.UpsCreatePickupResponse
import com.faire.proto.ups.UpsGetPickupRateRequest
import com.faire.proto.ups.UpsGetPickupRateResponse
import com.faire.proto.ups.UpsPushDocumentsRequest
import com.faire.proto.ups.UpsPushDocumentsResponse
import com.faire.proto.ups.UpsTrackResponse
import com.faire.proto.ups.UpsUploadDocumentRequest
import com.faire.proto.ups.UpsUploadDocumentResponse
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Endpoints for UPS API services that requires OAuth authentication.
 */
@TagProductArea(ProductArea.SHIPPING)
interface UpsServiceApi {

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("api/paperlessdocuments/v1/image")
    fun pushDocuments(
        @Body request: UpsPushDocumentsRequest,
    ): Call<UpsPushDocumentsResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("api/paperlessdocuments/v1/upload")
    fun uploadDocument(
        @Body request: UpsUploadDocumentRequest,
    ): Call<UpsUploadDocumentResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("api/shipments/v1/pickup/{pickupType}")
    fun getPickupRate(
        @Body request: UpsGetPickupRateRequest,
        @Path("pickupType") pickupType: String = PICKUP_TYPE_ON_CALL,
    ): Call<UpsGetPickupRateResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @POST("api/pickupcreation/v1/pickup")
    fun createPickup(
        @Body request: UpsCreatePickupRequest,
    ): Call<UpsCreatePickupResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @DELETE("api/shipments/v1/pickup/{cancelBy}")
    fun cancelPickup(
        @Path("cancelBy") cancelBy: String = PICKUP_CANCEL_BY_PRN,
        @Header("Prn") pickupReferenceNumber: String,
    ): Call<UpsCancelPickupResponse>

    @LogOutboundApiCall(redaction = NoMethodLevelOutboundApiLogRedaction::class)
    @GET("/api/track/v1/details/{inquiryNumber}")
    fun track(
        // Tracking code
        @Path("inquiryNumber") inquiryNumber: String,
        // An identifier unique to the request.
        @Header("transId") transId: String,
        // Identifies the client/source application that is calling
        @Header("transactionSrc") transactionSrc: String = FAIRE,
        // Language and country code of the user, separated by an underscore. Default value is 'en_US'
        @Query("locale") locale: String? = null,
        // Indicator requesting that the delivery signature image be included as part of the response
        // (by default the image will not be returned). Returns image bytecodes of the signature.
        // Default: "false"
        @Query("returnSignature") returnSignature: String? = null,
        // Default: "false"
        @Query("returnMilestones") returnMilestones: String? = null,
        // Return Proof of Delivery
        // Default: "false"
        @Query("returnPOD") returnPOD: String? = null,
    ): Call<UpsTrackResponse>

    companion object {
        const val PICKUP_TYPE_ON_CALL = "oncall"
        const val PICKUP_CANCEL_BY_PRN = "02"
        const val FAIRE = "faire"
    }
}
