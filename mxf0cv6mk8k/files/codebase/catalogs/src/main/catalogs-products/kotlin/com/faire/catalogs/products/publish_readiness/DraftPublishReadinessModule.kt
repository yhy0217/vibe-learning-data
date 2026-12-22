package com.faire.catalogs.products.publish_readiness

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.products.publish_readiness.backfill.DraftPublishReadinessBackfill
import com.faire.catalogs.products.publish_readiness.service.DraftPublishReadinessInputChangeListener
import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

/** Keeps `product_publish_readiness` up to date as drafts change. */
internal object DraftPublishReadinessModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<DraftPublishReadinessInputChangeListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                    EventType.POST_DELETE,
                )
            }
        })

        install(
            AmazonSqsQueueConfig
                .builder<RecomputeDraftPublishReadinessJob>()
                .queueName("recompute-draft-publish-readiness")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<RecomputeDraftPublishReadinessJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<RecomputeDraftPublishReadinessJob>>()
                .maxAttempts(5)
                .buildModule(),
        )

        install(BackfillModule.create<DraftPublishReadinessBackfill>())
    }
}
