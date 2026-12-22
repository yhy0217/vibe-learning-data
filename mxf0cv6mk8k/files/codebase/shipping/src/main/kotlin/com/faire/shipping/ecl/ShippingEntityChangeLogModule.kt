package com.faire.shipping.ecl

import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.ecl.EntityChangeLogKinesisRecorder
import com.faire.ecl.EntityChangeLogModule

internal object ShippingEntityChangeLogModule : KAbstractModule() {
    override fun configure() {
        install(InitializingServiceModule<ShippingEntityChangeLogKinesisRecorder>())

        install(object : KAbstractModule() {
            override fun configure() {
                bind<EntityChangeLogKinesisRecorder>().to<ShippingEntityChangeLogKinesisRecorder>()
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
