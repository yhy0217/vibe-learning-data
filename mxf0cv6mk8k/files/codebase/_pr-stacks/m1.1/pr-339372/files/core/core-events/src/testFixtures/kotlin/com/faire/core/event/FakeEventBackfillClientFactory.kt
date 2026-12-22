package com.faire.core.event

import com.faire.common.grpc.TestGrpcCall
import com.faire.common.test.ResettableFake
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeEventBackfillClient @Inject constructor() : EventBackfillClient, ResettableFake {
    val requests = mutableListOf<EventBackfillRequest>()
    val startNamedEntityBackfillRequests = mutableListOf<StartNamedEntityBackfillRequest>()
    var nextBackfillRunId = 1L

    /** Responds like a receiver running code that predates [PostEventsRequest.excludedConsumerNames]. */
    var ignoresExcludedConsumerNames = false

    val events: Map<String, List<String>>
        get() {
            return requests
                .groupBy(keySelector = { it.eventStreamName }, valueTransform = { it.events })
                .mapValues { it.value.flatten() }
        }

    override fun PostEvents(): GrpcCall<PostEventsRequest, PostEventsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            requests.add(EventBackfillRequest(request.eventStreamName!!, request.events, request.excludedConsumerNames))
            val applied = request.excludedConsumerNames.isNotEmpty() && !ignoresExcludedConsumerNames
            PostEventsResponse(excludedConsumerNamesApplied = if (applied) true else null)
        }
    }

    override fun StartNamedEntityBackfill(): GrpcCall<StartNamedEntityBackfillRequest, StartNamedEntityBackfillResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            startNamedEntityBackfillRequests.add(request)
            StartNamedEntityBackfillResponse(backfillRunId = nextBackfillRunId++)
        }
    }

    override fun reset() {
        requests.clear()
        startNamedEntityBackfillRequests.clear()
        nextBackfillRunId = 1L
        ignoresExcludedConsumerNames = false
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
