package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.task.AmtccClassificationUploadTask
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.TaskConfiguration

/**
 * Cron schedule for [AmtccClassificationUploadTask]. Installed from the catalogs service
 * [com.faire.catalogs.CatalogsModule] for real deployments (including staging and production).
 * Not installed for local/tests, which use a different app module graph.
 */
object AmtccClassificationUploadCronModule : KAbstractModule() {
    override fun configure() {
        install(
            TaskConfiguration.builder<AmtccClassificationUploadTask>()
                .withCronSchedule("0 2 1,15 * *")
                .buildModule(),
        )
    }
}
