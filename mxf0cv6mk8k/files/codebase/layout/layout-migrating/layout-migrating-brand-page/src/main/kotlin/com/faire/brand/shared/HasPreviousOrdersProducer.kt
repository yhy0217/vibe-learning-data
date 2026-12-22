package com.faire.brand.shared

import com.faire.brand.seams.BrandPagePreviousOrdersChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class HasPreviousOrdersProducer @Inject internal constructor(
    private val previousOrdersChecker: BrandPagePreviousOrdersChecker,
) : Producer {
    @Produces
    fun produce(sessionData: SessionData, brandToken: Token<BRAND>): Boolean {
        return sessionData.retailerToken?.let { previousOrdersChecker.hasPreviousOrders(it, brandToken) } ?: false
    }
}
