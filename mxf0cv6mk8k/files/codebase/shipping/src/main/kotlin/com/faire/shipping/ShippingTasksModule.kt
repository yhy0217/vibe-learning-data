package com.faire.shipping

import com.faire.common.DateTimes
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.jobs.ups.UpsFetchLeadTrackingNumSftpCsvTask
import com.faire.shipments.modules.ShippingUpsSftpTasksModule
import com.faire.shipping.documents.DeleteOldShipmentDocumentsTask
import com.faire.shipping.dtf_invoices.task.ShippingDtfInvoicesTasksModule
import com.faire.shipping.guaranteed_dtf.task.GuaranteedDtfBrandEligibilityTask
import com.faire.shipping.pallet_shipping.task.PalletShippingBrandEligibilityTask
import com.faire.shipping.shipment_refund.ShipmentRefundStatusTask
import com.faire.shipping.shipment_refund.ShipmentRefundTask
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import java.time.Duration

object ShippingTasksModule : KAbstractModule() {
    override fun configure() {
        install(ShippingUpsSftpTasksModule)

        install(
            TaskConfiguration
                .builder<UpsFetchLeadTrackingNumSftpCsvTask>()
                .withCronSchedule("15 * * * *", DateTimes.PACIFIC_TIMEZONE)
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<DeleteOldShipmentDocumentsTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withFixedRate(Duration.ofDays(1))
                .buildModule(),
        )

        // Run weekly on Sundays at midnight PST
        install(
            TaskConfiguration
                .builder<GuaranteedDtfBrandEligibilityTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 0 * * 0", DateTimes.PACIFIC_TIMEZONE)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(21))
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<PalletShippingBrandEligibilityTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 12 * * 0", DateTimes.PACIFIC_TIMEZONE)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(14))
                .buildModule(),
        )

        install(ShippingDtfInvoicesTasksModule)

        install(
            TaskConfiguration
                .builder<ShipmentRefundTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 21 * * *", DateTimes.PACIFIC_TIMEZONE)
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<ShipmentRefundStatusTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 22 * * *", DateTimes.PACIFIC_TIMEZONE)
                .buildModule(),
        )
    }
}
