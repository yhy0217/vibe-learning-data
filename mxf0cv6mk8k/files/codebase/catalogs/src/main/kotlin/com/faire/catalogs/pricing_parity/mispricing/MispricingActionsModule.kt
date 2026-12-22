package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.pricing_parity.mispricing.endpoint.AppealAllMispricingIssuesAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.GetMispricingIssuesStatsAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.GetMispricingIssuesStatsWebAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.ListMispricingIssuesAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.RejectMispricingIssueAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.SeedMispricingDataAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.SeedMsrpViolationsAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.SubmitMispricingFeedbackAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object MispricingActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ListMispricingIssuesAction>())
        install(WebActionModule.create<RejectMispricingIssueAction>())
        install(WebActionModule.create<AppealAllMispricingIssuesAction>())
        install(WebActionModule.create<SubmitMispricingFeedbackAction>())
        install(WebActionModule.create<GetMispricingIssuesStatsAction>())
        install(WebActionModule.create<GetMispricingIssuesStatsWebAction>())
        install(WebActionModule.create<SeedMispricingDataAction>())
        install(WebActionModule.create<SeedMsrpViolationsAction>())
    }
}
