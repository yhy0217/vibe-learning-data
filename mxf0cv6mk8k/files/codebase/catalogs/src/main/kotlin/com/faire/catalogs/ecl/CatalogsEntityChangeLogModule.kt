package com.faire.catalogs.ecl

import com.faire.catalogs.ecl.service.CatalogsEntityChangeLogKinesisRecorder
import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.ecl.EntityChangeLogKinesisRecorder
import com.faire.ecl.EntityChangeLogModule

object CatalogsEntityChangeLogModule : KAbstractModule() {
    override fun configure() {
        install(InitializingServiceModule<CatalogsEntityChangeLogKinesisRecorder>())

        install(object : KAbstractModule() {
            override fun configure() {
                bind<EntityChangeLogKinesisRecorder>().to<CatalogsEntityChangeLogKinesisRecorder>()
            }
        })

        install(
            EntityChangeLogModule(
                skipFieldNames = setOf(
                    "version",
                    "createdAt",
                    "updatedAt",
                ),
            ),
        )
    }
}
