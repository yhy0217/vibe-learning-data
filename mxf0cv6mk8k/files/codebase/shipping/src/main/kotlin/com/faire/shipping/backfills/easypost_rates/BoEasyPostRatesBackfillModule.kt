package com.faire.shipping.backfills.easypost_rates

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.core.misk.inject.KAbstractModule

internal class BoEasyPostRatesBackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<BoEasyPostRatesBackfill>())
    }
}
