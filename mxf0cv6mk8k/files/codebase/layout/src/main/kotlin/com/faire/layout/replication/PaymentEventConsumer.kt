package com.faire.layout.replication

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PAYMENT
import com.faire.common.isValidTokenOf
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbPayment
import com.faire.payments.PaymentEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class PaymentEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbPayment, PaymentEvent, PAYMENT>() {
    override fun shouldConsume(event: PaymentEvent): Boolean {
        return event.entityToken.isValidTokenOf(BRAND_ORDER)
    }
}
