package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PAYMENT
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Payment
import org.joda.time.DateTime

internal object PaymentQueries : EntityWithTokenQueries<DbPayment, PAYMENT>(DbPayment::class.java) {
    fun retailerHasCompletedPaymentForBrandOrderInPeriod(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        startDate: DateTime,
    ): Boolean {
        return session.createYawnCriteria(DbPaymentTable) { payment ->
            addEq(payment.retailerToken, retailerToken)
            addEq(payment.state, Payment.State.COMPLETE)
            addGe(payment.completedAt, startDate)
            addIsNotNull(payment.brandOrderToken)
        }.exists()
    }
}
