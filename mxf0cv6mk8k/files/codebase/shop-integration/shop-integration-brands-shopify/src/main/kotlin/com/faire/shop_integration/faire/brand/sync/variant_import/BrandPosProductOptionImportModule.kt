package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackGenerator
import com.google.inject.Provides
import jakarta.inject.Named
import org.hibernate.event.spi.EventType

internal object BrandPosProductOptionImportModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<TriggerBrandPosProductOptionImportJob>()
                .queueName("trigger-brand-pos-product-option-import")
                .handlerClass<TriggerBrandPosProductOptionImportJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<TriggerBrandPosProductOptionImportJob>>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<BrandPosProductOptionImportJob>()
                .queueName("brand-pos-product-option-import")
                .handlerClass<BrandPosProductOptionImportJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<BrandPosProductOptionImportJob>>()
                .defaultConsumerCount(20)
                .buildModule(),
        )

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<BrandPosProductOptionImportMetadataListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
                bindListener<BrandPosProductOptionImportMatchListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
                bindListener<BrandPosProductOptionImportHibernateListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                    EventType.POST_DELETE,
                )
            }
        })

        bindSet<ShopifyProductResourceFeedbackGenerator> {
            to<BrandPosProductOptionImportProductResourceFeedbackGenerator>()
        }
    }

    @Provides
    @Named("brandPosProductOptionImportEnableListeners")
    internal fun provideEnableListeners(): Boolean {
        return true // This must not be false outside of tests
    }
}
