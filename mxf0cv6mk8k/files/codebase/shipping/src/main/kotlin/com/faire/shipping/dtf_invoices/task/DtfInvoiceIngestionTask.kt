package com.faire.shipping.dtf_invoices.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.dtf_invoices.jobs.DtfInvoiceFeedIngestionJob
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceIngestionTask @Inject constructor(
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        jobPublisher.publishInBatch(DtfInvoiceFeed.entries.map { DtfInvoiceFeedIngestionJob(it) })
    }
}
