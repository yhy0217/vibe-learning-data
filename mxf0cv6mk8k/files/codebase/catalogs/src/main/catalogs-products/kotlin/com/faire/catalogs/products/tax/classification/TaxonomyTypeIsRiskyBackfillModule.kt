package com.faire.catalogs.products.tax.classification

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.catalogs.products.tax.classification.backfill.TaxonomyTypeIsRiskyS3Backfill
import com.faire.core.misk.inject.KAbstractModule

internal object TaxonomyTypeIsRiskyBackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<TaxonomyTypeIsRiskyS3Backfill>())
    }
}
