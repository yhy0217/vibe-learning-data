package com.faire.brand.header

import com.faire.brand.CanMessageBrandChecker
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CanMessageBrandProducer @Inject internal constructor(
    private val canMessageBrandChecker: CanMessageBrandChecker,
) : Producer {
    @Produces
    fun produce(
        sessionData: SessionData,
        brand: Brand,
    ): Boolean = canMessageBrandChecker.canMessageBrand(sessionData, brand)
}
