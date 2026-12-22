package com.faire.catalogs.pricing_parity.backfill
import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.backfila.client.BackfillModule
import com.faire.core.misk.inject.KAbstractModule

internal object ProductUniverseProductOptionPricesBackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<MsrpViolationBackfill>())
        install(S3DatasourceBackfillModule.create<ReviewedPricingIssuesBackfill>())
        install(S3DatasourceBackfillModule.create<NonEgregiousAmazonReviewRemovalBackfill>())
        install(S3DatasourceBackfillModule.create<BrandPricingIssueCycleCsvBackfill>())
        install(BackfillModule.create<BrandPricingIssueCycleActionDeadlineBackfill>())
        install(BackfillModule.create<BrandPricingIssueCooldownFromCyclesBackfill>())
        install(BackfillModule.create<InvalidateProductUniverseProductOptionPricesBackfill>())
        install(BackfillModule.create<ReopenWspGateInvalidatedPricesBackfill>())
    }
}
