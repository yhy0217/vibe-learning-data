package com.faire.shipments

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ThirdPartyBillingAccountNumberQueries {
    fun findAvailableAccountNumberByCarrier(
        session: ReadSession,
        shipmentCarrier: ShipmentCarrier,
    ): DbThirdPartyBillingAccountNumber? {
        return session.createYawnCriteria(DbThirdPartyBillingAccountNumberTable) { accountNumberRecord ->
            addEq(accountNumberRecord.accountNumberState, DbThirdPartyBillingAccountNumber.AccountNumberState.AVAILABLE)
            addEq(accountNumberRecord.shipmentCarrier, shipmentCarrier)
        }.first()
    }

    fun findByCarrierAndAccountNumber(
        session: ReadSession,
        shipmentCarrier: ShipmentCarrier,
        accountNumber: String,
    ): DbThirdPartyBillingAccountNumber? {
        return session.createYawnCriteria(DbThirdPartyBillingAccountNumberTable) { accountNumberRecord ->
            addEq(accountNumberRecord.accountNumber, accountNumber)
            addEq(accountNumberRecord.shipmentCarrier, shipmentCarrier)
        }.first()
    }
}
