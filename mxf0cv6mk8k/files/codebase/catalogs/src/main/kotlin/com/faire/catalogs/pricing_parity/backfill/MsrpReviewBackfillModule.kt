package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.core.misk.inject.KAbstractModule

internal object MsrpReviewBackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<MsrpReviewAssignmentBackfill>())
    }
}
