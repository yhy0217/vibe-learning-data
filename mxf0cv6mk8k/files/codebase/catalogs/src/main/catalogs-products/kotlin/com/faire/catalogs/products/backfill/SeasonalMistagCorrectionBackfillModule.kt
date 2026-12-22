package com.faire.catalogs.products.backfill

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.core.misk.inject.KAbstractModule

internal object SeasonalMistagCorrectionBackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<SeasonalMistagCorrectionS3Backfill>())
    }
}
