package com.faire.product_detail_page.producers

import com.faire.core.executors.FaireExecutors
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.pdp.information_sections.ProductInformationSectionKinesisRecord
import com.faire.pdp.information_sections.ProductInformationSectionsKinesisRecorder
import com.faire.pricing_parity.CorePricingParityModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

internal object LayoutProductPageResponseProducerModule : KAbstractModule() {
    override fun configure() {
        bind<LayoutProductPageResponseProducerGraph>()
            .to<LayoutProductPageResponseProducerGraphImplementation>()
        bind<ProductHeaderTagBadgesProducerGraph>().to<ProductHeaderTagBadgesProducerGraphImplementation>()

        install(CorePricingParityModule)
        install(
            FirehoseRecorderModule<ProductInformationSectionKinesisRecord, ProductInformationSectionsKinesisRecorder>(),
        )
    }

    @Provides
    @LayoutProductPageResponseExecutor
    @Singleton
    fun provideLayoutProductPageResponseExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("layout-product-detail-page-producer")
    }

    @Provides
    @ProductHeaderTagBadgesExecutor
    @Singleton
    fun provideProductHeaderTagBadgesExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("layout-product-header-tag-badges-producer")
    }
}
