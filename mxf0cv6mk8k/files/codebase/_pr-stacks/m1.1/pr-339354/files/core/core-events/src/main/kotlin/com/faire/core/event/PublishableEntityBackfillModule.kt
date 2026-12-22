package com.faire.core.event

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.backfila.client.BackfillModule
import com.faire.core.misk.inject.KAbstractModule

object PublishableEntityBackfillModule : KAbstractModule() {
    override fun configure() {
        install(BackfillModule.create<PublishableEntityBackfill>())
        install(BackfillModule.create<ExposedPublishableEntityBackfill>())
        install(BackfillModule.create<TokenNamedPublishableEntityBackfill>())
        install(BackfillModule.create<MakeMigratingPublishableEntityVersionGtSourceVersionBackfill>())
        install(BackfillModule.create<MakeMigratingTokenKeyedEntityVersionGtSourceVersionBackfill>())
        install(S3DatasourceBackfillModule.create<S3SourcedPublishableEntityBackfill>())
        install(NamedEventBackfillFilterModule)

        install(RealEventBackfillClientFactoryModule)
        install(DirectEventPublisherModule)
    }
}
