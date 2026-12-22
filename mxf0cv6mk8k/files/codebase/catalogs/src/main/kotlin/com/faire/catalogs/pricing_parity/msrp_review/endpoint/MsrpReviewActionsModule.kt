package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

/**
 * Binds every `MsrpReview*Action` into the Misk `WebAction` multibinder so that the catalogs service
 * registers the MSRP admin-queue endpoints (and the service-to-service cross-flow exclusion gRPC
 * endpoint) when it boots. Installed from the catalogs service's main module (`CatalogsCommonModule`).
 */
internal object MsrpReviewActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ClaimMsrpItemsForInitialReviewAction>())
        install(WebActionModule.create<SubmitMsrpInitialReviewOfItemsAction>())
        install(WebActionModule.create<ClaimMsrpItemsForQaReviewAction>())
        install(WebActionModule.create<SubmitMsrpQaReviewOfItemsAction>())
        install(WebActionModule.create<ListMsrpReviewAuditsAction>())
        install(WebActionModule.create<SubmitMsrpEscalatedReviewAction>())
        install(WebActionModule.create<UpdateMsrpReviewAuditPauseStateAction>())
        install(WebActionModule.create<FindBrandsWithActiveAuditAction>())
        install(WebActionModule.create<FindBrandsBlockedForProgramAction>())
        install(WebActionModule.create<GetMsrpReviewAuditDetailAction>())
        install(WebActionModule.create<RestartMsrpReviewsAction>())
    }
}
