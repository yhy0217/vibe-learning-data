package com.faire.catalogs.product_change_history

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggingFilter
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.product_change_history.backfill.WipeProductChangeHistoryEntriesForFieldTypesBackfill
import com.faire.catalogs.product_change_history.endpoint.GetProductChangeHistorySummaryAction
import com.faire.catalogs.product_change_history.endpoint.GetProductChangeHistoryVersionAction
import com.faire.catalogs.product_change_history.jobs.RecordProductChangeHistoryLogJob
import com.faire.catalogs.product_change_history.jobs.RecordProductChangeHistoryLogJobHandler
import com.faire.catalogs.product_change_history.jobs.RecordProductChangeHistoryLogJobPreprocessor
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.catalogs.product_change_history.service.ActionScopedProductChangeSourceContext
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryChangeSourceRecorder
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryLogHibernateListener
import com.faire.catalogs.product_change_history.service.ProductCreationSourceHolder
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldValueParserModule
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryRecordingModule
import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.AfterSaveEntityListener
import com.faire.persistence.HibernateModule
import com.faire.persistence.UpdateEntityListener
import misk.scope.ActionScopedProviderModule
import misk.web.WebActionModule
import org.hibernate.event.spi.EventType
import java.util.Optional

object ProductChangeHistoryModule : KAbstractModule() {
    override fun configure() {
        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindProvider(typeLiteral<Optional<ProductCreationSourceHolder>>()) {
                    Optional.of(ProductCreationSourceHolder())
                }
            }
        })

        bind<ProductChangeSourceContext>().to<ActionScopedProductChangeSourceContext>()
        bindSet<ProductChangeHistoryLoggingFilter>()
        bindSet<UpdateEntityListener> {
            to<ProductChangeHistoryChangeSourceRecorder>()
        }
        bindSet<AfterSaveEntityListener> {
            to<ProductChangeHistoryChangeSourceRecorder>()
        }

        install(ProductChangeHistoryPersistenceModule)
        install(ProductChangeHistoryRecordingModule)
        install(FieldValueParserModule())

        install(WebActionModule.create<GetProductChangeHistorySummaryAction>())
        install(WebActionModule.create<GetProductChangeHistoryVersionAction>())

        install(BackfillModule.create<WipeProductChangeHistoryEntriesForFieldTypesBackfill>())

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<ProductChangeHistoryLogHibernateListener>(EventType.POST_INSERT, EventType.POST_UPDATE)
            }
        })

        install(
            AmazonSqsQueueConfig
                .builder<RecordProductChangeHistoryLogJob>()
                .queueName("record-product-change-history-log-job")
                .handlerClass<RecordProductChangeHistoryLogJobHandler>()
                .defaultConsumerCount(32)
                .maxAttempts(5)
                .jobPriority(JobPriority.LOW)
                .jobsPendingPublishPreprocessor<RecordProductChangeHistoryLogJobPreprocessor>()
                .buildModule(),
        )
    }
}
