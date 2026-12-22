package com.faire.core.event

import com.faire.core.env.ServiceName

interface EventBackfillClientFactory {
    fun createByName(serviceName: ServiceName): EventBackfillClient = createByName(serviceName.serviceName)

    fun createByName(serviceName: String): EventBackfillClient

    fun createByUrl(serviceUrl: String): EventBackfillClient
}
