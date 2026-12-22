package com.faire.core.event

import com.faire.core.event.integration.EventProcessingServiceApi
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retrofit.FakeCall
import jakarta.inject.Inject
import jakarta.inject.Singleton
import retrofit2.Call
import retrofit2.http.Body

@Singleton
@TagProductArea(ProductArea.EVENTS)
class FakeEventProcessingServiceApi @Inject constructor() : EventProcessingServiceApi {
    val requests = mutableListOf<EventBackfillRequest>()

    val events: Map<String, List<String>>
        get() {
            return requests
                .groupBy(keySelector = { it.eventStreamName }, valueTransform = { it.events })
                .mapValues { it.value.flatten() }
        }

    override fun postEvents(@Body request: PostEventsRequest): Call<PostEventsResponse> {
        requests.add(EventBackfillRequest(request.eventStreamName!!, request.events))
        return FakeCall(response = PostEventsResponse())
    }

    data class EventBackfillRequest(
        val eventStreamName: String,
        val events: List<String>,
    )
}
