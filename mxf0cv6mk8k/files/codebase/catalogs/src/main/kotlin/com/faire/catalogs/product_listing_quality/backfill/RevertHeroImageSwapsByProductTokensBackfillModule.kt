package com.faire.catalogs.product_listing_quality.backfill

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.core.misk.inject.KAbstractModule

internal class RevertHeroImageSwapsByProductTokensBackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<RevertHeroImageSwapsByProductTokensBackfill>())
    }
}
