package com.faire.vendor.sapient.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.sapient.SapientCreateTrackerRequestEntry
import com.faire.proto.sapient.SapientCreateTrackerResponse
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * Retrofit interface to interact with the Intersoft SAPIENT API.
 * See: https://api.intersoftsapient.net/docs/v4/api/index.html
 */
@TagProductArea(ProductArea.SAPIENT)
interface SapientServiceApi {
    @POST("v4/trackings")
    fun createTracker(
        @Body request: List<SapientCreateTrackerRequestEntry>,
    ): Call<List<SapientCreateTrackerResponse>>
}
