package com.faire.prepack

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.TokenType.PREPACK
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.misk.inject.KAbstractModule

object ProductCollectionModule : KAbstractModule() {
    override fun configure() {
        bind<PrePackQuantitiesFetcher.DataLoader>().to<BackendPrePackQuantitiesFetcherDataLoader>()
        install(PrePackUtilsDataLoaderModule)

        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbBackendProductCollection,
                    ProductCollectionEvent,
                    PREPACK,
                    >,
                >(),
        )
        install(BatchEventConsumerModule.create<BatchProductCollectionLocalizedDataEventConsumer>())
    }
}
