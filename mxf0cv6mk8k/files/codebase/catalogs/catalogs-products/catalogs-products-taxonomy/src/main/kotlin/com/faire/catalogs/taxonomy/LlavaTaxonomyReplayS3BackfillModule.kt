package com.faire.catalogs.taxonomy

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.catalogs.taxonomy.backfill.LlavaTaxonomyReplayS3Backfill
import com.faire.core.misk.inject.KAbstractModule

internal object LlavaTaxonomyReplayS3BackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<LlavaTaxonomyReplayS3Backfill>())
    }
}
