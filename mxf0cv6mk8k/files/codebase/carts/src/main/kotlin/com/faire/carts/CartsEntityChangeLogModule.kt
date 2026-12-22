package com.faire.carts

import com.faire.carts.persistence.CartsEntityChangeLogKinesisRecorder
import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.ecl.EntityChangeLogKinesisRecorder
import com.faire.ecl.EntityChangeLogModule

object CartsEntityChangeLogModule : KAbstractModule() {
    override fun configure() {
        install(InitializingServiceModule<CartsEntityChangeLogKinesisRecorder>())

        install(object : KAbstractModule() {
            override fun configure() {
                bind<EntityChangeLogKinesisRecorder>().to<CartsEntityChangeLogKinesisRecorder>()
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
