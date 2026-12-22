package com.faire.catalogs.admin_restock

import com.faire.catalogs.admin_restock.events.AdminRestockNotificationEventListener
import com.faire.catalogs.admin_restock.jobs.AdminRestockNotificationJob
import com.faire.catalogs.admin_restock.jobs.AdminRestockNotificationJobHandler
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

/**
 * Wires admin restock notifications: the listener that turns restock events into [AdminRestockNotificationJob]s and
 * the queue whose handler sends the Slack DM. Both must be installed together, since publishing the job requires its
 * queue.
 */
object AdminRestockNotificationModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<AdminRestockNotificationJob>()
                .queueName("admin-restock-notification")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(5)
                .handlerClass<AdminRestockNotificationJobHandler>()
                .buildModule(),
        )
        install(BatchEventConsumerModule.create<AdminRestockNotificationEventListener>())
    }
}
