package com.faire.shipments.modules

import com.faire.common.DateTimes
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.jobs.ups.UpsUploadLeadTrackingNumSftpCsvTask
import com.faire.tasks.TaskConfiguration

object ShippingUpsSftpTasksModule : KAbstractModule() {
    override fun configure() {
        install(
            TaskConfiguration
                .builder<UpsUploadLeadTrackingNumSftpCsvTask>()
                // once an hour at the 45th minute
                .withCronSchedule("45 * * * *", DateTimes.PACIFIC_TIMEZONE)
                .buildModule(),
        )
    }
}
