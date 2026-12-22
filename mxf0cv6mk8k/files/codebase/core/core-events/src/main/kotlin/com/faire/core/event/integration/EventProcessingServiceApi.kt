package com.faire.core.event.integration

import com.faire.core.event.PostEventsRequest
import com.faire.core.event.PostEventsResponse
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.POST

internal interface EventProcessingServiceApi {
    @POST("/internal/replication/post-events")
    fun postEvents(
        @Body request: PostEventsRequest,
    ): Call<PostEventsResponse>
}
