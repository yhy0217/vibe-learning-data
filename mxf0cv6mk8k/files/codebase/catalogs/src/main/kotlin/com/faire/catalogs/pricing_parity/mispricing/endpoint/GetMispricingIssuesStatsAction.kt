package com.faire.catalogs.pricing_parity.mispricing.endpoint
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssuesStatsService
import com.faire.catalogs.proto.CatalogsRPCServiceGetMispricingIssuesStatsBlockingServer
import com.faire.catalogs.proto.GetMispricingIssuesStatsRequest
import com.faire.catalogs.proto.GetMispricingIssuesStatsResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class GetMispricingIssuesStatsAction @Inject constructor(
    private val mispricingIssuesStatsService: MispricingIssuesStatsService,
) : WebAction, CatalogsRPCServiceGetMispricingIssuesStatsBlockingServer {

    @BackendAccess
    @LogRequest
    override fun GetMispricingIssuesStats(
        request: GetMispricingIssuesStatsRequest,
    ): GetMispricingIssuesStatsResponse {
        return mispricingIssuesStatsService.getMispricingIssuesStats(request)
    }
}
