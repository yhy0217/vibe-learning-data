package com.faire.core.event.e2e

import com.faire.core.event.PostEventsRequest
import com.faire.core.event.PostEventsResponse
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.POST

internal interface E2EEventsApi {
    @POST("/internal/e2e/events")
    fun postEvents(
        @Body request: PostEventsRequest,
    ): Call<PostEventsResponse>
}
