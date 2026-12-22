package com.faire.vendor.fedex.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.fedex.FedExGetTokenResponse
import retrofit2.Call
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST

/**
 * Endpoint for FedEx OAuth authentication.
 */
@TagProductArea(ProductArea.SHIPPING)
interface FedExOAuthTokenApi {
    @POST("oauth/token")
    @FormUrlEncoded
    fun getToken(
        @Field("grant_type") grantType: String = "client_credentials",
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
    ): Call<FedExGetTokenResponse>
}
