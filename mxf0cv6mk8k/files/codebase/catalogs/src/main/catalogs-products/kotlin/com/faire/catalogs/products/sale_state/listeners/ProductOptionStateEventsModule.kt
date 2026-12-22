package com.faire.catalogs.products.sale_state.listeners

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.catalogs.products.sale_state.backfill.CatalogProductOptionPurchasabilityTrackingS3Backfill
import com.faire.catalogs.products.sale_state.listeners.jobs.ProductOptionPurchasabilityTrackingJob
import com.faire.catalogs.products.sale_state.listeners.service.ProductOptionStateChangeHibernateEventListener
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

internal object ProductOptionStateEventsModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<ProductOptionStateChangeHibernateEventListener>(
                    EventType.POST_UPDATE,
                )
            }
        })

        install(
            AmazonSqsQueueConfig
                .builder<ProductOptionPurchasabilityTrackingJob>()
                .queueName("product-option-purchasability-tracking")
                .handlerClass<ProductOptionPurchasabilityTrackingJobHandler>()
                .buildModule(),
        )

        install(S3DatasourceBackfillModule.create<CatalogProductOptionPurchasabilityTrackingS3Backfill>())
    }
}
