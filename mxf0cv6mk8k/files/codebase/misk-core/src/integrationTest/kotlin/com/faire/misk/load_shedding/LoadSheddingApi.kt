@file:Suppress("PreventBannedImports")
@file:TagProductArea(ProductArea.WEBSERVER)

package com.faire.misk.load_shedding

import com.faire.api.DarkReads
import com.faire.core.logging.CriticalUserJourney
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.TestServiceGetGrpcTestBlockingServer
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.AvailableWhenDegraded
import misk.web.Get
import misk.web.actions.WebAction
import javax.inject.Inject

internal class LoadSheddingApi {
    @Singleton
    @TagProductArea(ProductArea.TEST)
    class HttpAction @Inject constructor() : WebAction {
        @Unauthenticated
        @Get(EXTRA_LOW_PATH)
        @EndpointPriority(priority = Priority.EXTRA_LOW)
        fun extraLow(): String = "Hello, world!"

        @Unauthenticated
        @Get(LOW_PATH)
        @EndpointPriority(priority = Priority.LOW)
        fun low(): String = "Hello, world!"

        @Unauthenticated
        @Get(NORMAL_PATH)
        @EndpointPriority(priority = Priority.NORMAL)
        fun normal(): String = "Hello, world!"

        @Unauthenticated
        @Get(CRITICAL_PATH)
        @EndpointPriority(priority = Priority.CRITICAL)
        fun critical(): String = "Hello, world!"

        @Unauthenticated
        @Get(CUJ_PATH)
        @TagCriticalUserJourney([CriticalUserJourney.ADD_TO_CART, CriticalUserJourney.MOBILE])
        @EndpointPriority(priority = Priority.NORMAL)
        fun onCriticalUserJourney(): String = "Hello, world!"

        @Unauthenticated
        @EndpointPriority(priority = Priority.EXTRA_LOW)
        @Get(DARK_READS_PATH)
        @DarkReads
        fun darkReadsEndpoint(): String = "Hello, world!"

        @Unauthenticated
        @Get(BASE_PATH)
        @EndpointPriority(priority = Priority.LOW)
        fun withNoExplicitPath(): String = "Hello, world!"

        @Unauthenticated
        @Get(AVAILABLE_WHEN_DEGRADED_PATH)
        @AvailableWhenDegraded
        fun withAvailableWhenDegraded(): String = "Hello, world!"
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class GrpcAction @Inject constructor() : WebAction, TestServiceGetGrpcTestBlockingServer {
        @EndpointPriority(priority = Priority.EXTRA_LOW)
        @Unauthenticated
        override fun GetGrpcTest(request: GetGrpcTestRequest): GetGrpcTestResponse =
            GetGrpcTestResponse(
                id = request.id,
                name = request.name,
                active = request.active,
            )
    }

    companion object {
        internal const val BASE_PATH = "/api/load-shedding"
        internal const val EXTRA_LOW_PATH = "$BASE_PATH/extra-low"
        internal const val LOW_PATH = "$BASE_PATH/low"
        internal const val NORMAL_PATH = "$BASE_PATH/normal"
        internal const val CRITICAL_PATH = "$BASE_PATH/critical"
        internal const val CUJ_PATH = "$BASE_PATH/cuj"
        internal const val DARK_READS_PATH = "$BASE_PATH/dark-reads"
        internal const val AVAILABLE_WHEN_DEGRADED_PATH = "$BASE_PATH/available-when-degraded"
    }
}
