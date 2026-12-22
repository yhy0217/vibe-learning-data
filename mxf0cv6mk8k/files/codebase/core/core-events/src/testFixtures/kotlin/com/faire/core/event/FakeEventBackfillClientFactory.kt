package com.faire.core.event

import com.faire.common.grpc.TestGrpcCall
import com.faire.common.test.ResettableFake
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeEventBackfillClient @Inject constructor() : EventBackfillClient, ResettableFake {
    val requests = mutableListOf<EventBackfillRequest>()

    /** Responds like a receiver running code that predates [PostEventsRequest.excludedConsumerNames]. */
    var ignoresExcludedConsumerNames = false

    /** Optional override to simulate receiver-side handling or rejection of [PostEventsRequest]. */
    var postEventsHandler: ((PostEventsRequest) -> PostEventsResponse)? = null

    val events: Map<String, List<String>>
        get() {
            return requests
                .groupBy(keySelector = { it.eventStreamName }, valueTransform = { it.events })
                .mapValues { it.value.flatten() }
        }

    override fun PostEvents(): GrpcCall<PostEventsRequest, PostEventsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            requests.add(
                EventBackfillRequest(
                    eventStreamName = request.eventStreamName!!,
                    events = request.events,
                    excludedConsumerNames = request.excludedConsumerNames,
                ),
            )
            postEventsHandler?.let { return@makeGrpcCall it(request) }
            val excludedApplied = request.excludedConsumerNames.isNotEmpty() && !ignoresExcludedConsumerNames
            PostEventsResponse(
                excludedConsumerNamesApplied = if (excludedApplied) true else null,
            )
        }
    }

    override fun reset() {
        requests.clear()
        ignoresExcludedConsumerNames = false
        postEventsHandler = null
    }

    data class EventBackfillRequest(
        val eventStreamName: String,
        val events: List<String>,
        val excludedConsumerNames: List<String> = listOf(),
    )
}

@Singleton
class FakeEventBackfillClientFactory @Inject internal constructor(
    private val fakeEventBackfillClient: FakeEventBackfillClient,
) : EventBackfillClientFactory {
    override fun createByName(serviceName: String): EventBackfillClient {
        return fakeEventBackfillClient
    }

    override fun createByUrl(serviceUrl: String): EventBackfillClient {
        return fakeEventBackfillClient
    }
}
