package com.faire.vendor.ups

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.joda.time.DateTime

object UpsSftpInputShipmentQueries {
    fun findPendingByTrackingCodes(
        session: ReadSession,
        trackingCodes: List<String>,
    ): List<DbUpsSftpInputShipment> {
        return session.createYawnCriteria(DbUpsSftpInputShipmentTable) { upsSftpInputShipment ->
            addIn(upsSftpInputShipment.trackingCode, trackingCodes)
            addEq(upsSftpInputShipment.state, DbUpsSftpInputShipment.State.PENDING)
        }.list()
    }

    fun findPending(
        session: ReadSession,
        time: DateTime,
    ): List<DbUpsSftpInputShipment> {
        return session.createYawnCriteria(DbUpsSftpInputShipmentTable) { upsSftpInputShipment ->
            addEq(upsSftpInputShipment.state, DbUpsSftpInputShipment.State.PENDING)
            addLt(upsSftpInputShipment.dueAt, time)
        }.list()
    }
}
