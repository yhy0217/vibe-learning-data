package com.faire.vendor.ups.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.ups.UpsGetTokenResponse
import retrofit2.Call
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST

/**
 * Endpoint for UPS OAuth authentication.
 */
@TagProductArea(ProductArea.SHIPPING)
interface UpsOAuthTokenApi {

    @POST("security/v1/oauth/token")
    @FormUrlEncoded
    fun getToken(
        @Field("grant_type") grantType: String = "client_credentials",
    ): Call<UpsGetTokenResponse>
}
