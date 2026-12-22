package com.faire.vendor.sapient.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.sapient.SapientGetTokenResponse
import retrofit2.Call
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST

/**
 * Retrofit interface to generate OAuth tokens for the Intersoft SAPIENT HTTP client.
 * See: https://docs.intersoftsapient.net/docs/authentication
 */
@TagProductArea(ProductArea.SAPIENT)
interface SapientOAuthServiceApi {
    @POST("connect/token")
    @FormUrlEncoded
    fun getToken(
        @Field("grant_type") grantType: String = "client_credentials",
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
    ): Call<SapientGetTokenResponse>
}
