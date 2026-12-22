package com.faire.product_purchasability

import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

object ProductPurchasabilityModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<RecentlyOosOptionsBannerResetListener>(
                    EventType.POST_UPDATE,
                )
            }
        })
        install(
            AmazonSqsQueueConfig
                .builder<RecentlyOosOptionsBannerResetJob>()
                .queueName("reset-oos-to-preorder-banner")
                .maxAttempts(5)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<RecentlyOosOptionsBannerResetJob>>()
                .handlerClass<RecentlyOosOptionsBannerResetJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )
    }
}
