package com.faire.catalogs.inventory

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.inventory.backfill.CatalogEventSubscriptionsMetricsBackfill
import com.faire.catalogs.replication.events.CatalogBackInStockSubscriptionEventConsumer
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

object PurchasabilityEventSubscriptionsListenerModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<CatalogEventSubscriptionsListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
            }
        })
        install(
            AmazonSqsQueueConfig
                .builder<CalculateBackInStockCatalogEventSubscriptionsJob>()
                .queueName("calculate-back-in-stock-event-subscriptions")
                .maxAttempts(5)
                .jobsPendingPublishPreprocessor<
                    DeduperJobPreprocessor<CalculateBackInStockCatalogEventSubscriptionsJob>,
                    >()
                .handlerClass<CalculateBackInStockCatalogEventSubscriptionsJobHandler>()
                .buildModule(),
        )

        install(BatchEventConsumerModule.create<CatalogBackInStockSubscriptionEventConsumer>())
        install(BackfillModule.create<CatalogEventSubscriptionsMetricsBackfill>())
    }
}
