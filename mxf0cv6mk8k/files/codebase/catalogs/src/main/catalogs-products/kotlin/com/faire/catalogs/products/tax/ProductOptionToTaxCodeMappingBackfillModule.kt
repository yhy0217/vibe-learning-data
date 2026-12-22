package com.faire.catalogs.products.tax

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.catalogs.products.tax.backfill.ProductOptionToTaxCodeMappingS3Backfill
import com.faire.core.misk.inject.KAbstractModule

internal object ProductOptionToTaxCodeMappingBackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<ProductOptionToTaxCodeMappingS3Backfill>())
    }
}
