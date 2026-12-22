package com.faire.catalogs.products.tax

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.catalogs.products.tax.backfill.CategoryToTaxCodeMappingS3Backfill
import com.faire.core.misk.inject.KAbstractModule

internal object CategoryToTaxCodeMappingBackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<CategoryToTaxCodeMappingS3Backfill>())
    }
}
