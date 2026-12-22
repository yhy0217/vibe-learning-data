package com.faire.shipping.dtf_invoices.task

import com.faire.common.DateTimes
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy

object ShippingDtfInvoicesTasksModule : KAbstractModule() {
    override fun configure() {
        install(
            TaskConfiguration
                .builder<DtfInvoiceIngestionTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 * * * *", DateTimes.PACIFIC_TIMEZONE)
                .buildModule(),
        )
    }
}
