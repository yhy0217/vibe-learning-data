package com.faire.core.jobqueue.amazonsqs

import com.faire.common.grpc.TestGrpcCall
import com.faire.common.test.ResettableFake
import com.faire.delayer.DelayerClient
import com.faire.delayer.ScheduleJobsRequest
import com.faire.delayer.ScheduleJobsResponse
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeDelayerClient @Inject constructor() : DelayerClient, ResettableFake {
    var publishedJobs: MutableList<ScheduleJobsRequest.DelayedJob> = mutableListOf()

    override fun ScheduleJobs(): GrpcCall<ScheduleJobsRequest, ScheduleJobsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            publishedJobs.addAll(request.jobs)
            ScheduleJobsResponse()
        }
    }

    override fun reset() {
        publishedJobs = mutableListOf()
    }
}
