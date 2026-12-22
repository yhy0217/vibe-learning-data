package com.faire.shipping.dtf_invoices.jobs

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.dtf_invoices.DtfInvoiceFeedIngestionJobHandler

object ShippingDtfInvoicesJobsModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig.builder<DtfInvoiceFeedIngestionJob>()
                .queueName("dtf-carrier-invoice-feed-ingestions")
                .jobPriority(JobPriority.CRITICAL)
                .handlerClass<DtfInvoiceFeedIngestionJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )
    }
}
