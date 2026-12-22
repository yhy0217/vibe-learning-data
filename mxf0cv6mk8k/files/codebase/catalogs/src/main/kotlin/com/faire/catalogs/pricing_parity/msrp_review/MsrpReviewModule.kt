package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.MsrpReviewActionsModule
import com.faire.core.misk.inject.KAbstractModule

/** Top-level module for the MSRP admin-queue work stream. */
object MsrpReviewModule : KAbstractModule() {
    override fun configure() {
        install(MsrpReviewActionsModule)
        install(MsrpReviewTasksModule)
    }
}
