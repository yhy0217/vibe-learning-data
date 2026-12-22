package com.faire.catalogs.prepack

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.catalogs.prepack.backfill.CatalogsPublishPrepacksS3Backfill
import com.faire.core.misk.inject.KAbstractModule

internal object CatalogsPublishPrepacksS3BackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<CatalogsPublishPrepacksS3Backfill>())
    }
}
