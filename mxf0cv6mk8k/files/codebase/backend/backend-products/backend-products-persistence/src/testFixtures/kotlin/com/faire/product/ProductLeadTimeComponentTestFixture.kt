package com.faire.product

import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.WriteSession

object ProductLeadTimeComponentTestFixture {
    fun create(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        lowerBoundLeadTimeDays: Long?,
        upperBoundLeadTimeDays: Long?,
    ): DbBackendProductLeadTime {
        val event = ProductLeadTimeEvent(
            version = 1L,
            productToken = productToken,
            deleted = false,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        )
        val dbLeadTime = DbBackendProductLeadTime()
        dbLeadTime.initialize(session, event)
        dbLeadTime.sync(event)
        session.save(dbLeadTime)
        return dbLeadTime
    }
}
