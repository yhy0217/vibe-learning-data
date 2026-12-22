package com.faire.shipments

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.joda.time.DateTime

object ShipmentTrackerAssociationQueries {
    fun findByMasterTrackingCodeAndCarrier(
        session: ReadSession,
        masterTrackingCode: String,
        carrier: String,
        cutoffDateTime: DateTime?,
    ): List<DbShipmentTrackerAssociation> {
        return session.createYawnCriteria(DbShipmentTrackerAssociationTable) { associationEntity ->
            addEq(associationEntity.masterTrackingCode, masterTrackingCode)
            addEq(associationEntity.carrier, carrier)
            if (cutoffDateTime != null) addGt(associationEntity.createdAt, cutoffDateTime)
        }.list()
    }

    fun findMasterByChildAndCarrier(
        session: ReadSession,
        associatedCode: String,
        carrier: String,
        cutoffDateTime: DateTime?,
    ): DbShipmentTrackerAssociation? {
        return session.createYawnCriteria(DbShipmentTrackerAssociationTable) { associationEntity ->
            addEq(associationEntity.childTrackingCode, associatedCode)
            addEq(associationEntity.carrier, carrier)
            if (cutoffDateTime != null) addGt(associationEntity.createdAt, cutoffDateTime)
            orderDesc(associationEntity.createdAt)
        }.first()
    }
}
