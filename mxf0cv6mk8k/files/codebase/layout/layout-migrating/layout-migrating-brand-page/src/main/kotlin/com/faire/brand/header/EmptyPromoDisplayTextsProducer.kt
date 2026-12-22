package com.faire.brand.header

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.PromoDisplayText
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class EmptyPromoDisplayTextsProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(): List<PromoDisplayText> = listOf()
}
