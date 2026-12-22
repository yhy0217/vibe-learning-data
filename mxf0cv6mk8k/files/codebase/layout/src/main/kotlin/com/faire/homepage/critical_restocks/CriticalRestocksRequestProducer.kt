package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.Clock
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.HomepageLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksRequestProducer @Inject constructor(
    private val clock: Clock,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): CriticalRestocksRequest? {
        if ((context.pageNumber ?: 1) > 1) return null

        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        return CriticalRestocksRequest(
            retailerSessionData = retailerSessionData,
            uncapped = false,
            startedAtNanos = clock.nanoTime(),
            returnRankingDebugInfo = isRankingDebugInfoRequestedByEmployee(context, retailerSessionData),
        )
    }

    private fun isRankingDebugInfoRequestedByEmployee(
        context: LayoutCompilerContext,
        sessionData: RetailerSessionData,
    ): Boolean = context.typedRequest<HomepageLayoutRequest>()?.returnRetrievalAndRankingDebugInfo == true &&
        (sessionData.isFaireWorker || sessionData.isImpersonating)
}
