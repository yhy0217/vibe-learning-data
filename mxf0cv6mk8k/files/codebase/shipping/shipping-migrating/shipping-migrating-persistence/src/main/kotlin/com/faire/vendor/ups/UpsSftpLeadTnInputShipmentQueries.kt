package com.faire.vendor.ups

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

object UpsSftpLeadTnInputShipmentQueries {
    fun findPendingByTrackingCodes(
        session: ReadSession,
        trackingCodes: List<String>,
    ): List<DbUpsSftpLeadTnInputShipment> {
        return session.createYawnCriteria(DbUpsSftpLeadTnInputShipmentTable) { leadTnInputShipment ->
            addIn(leadTnInputShipment.trackingCode, trackingCodes)
            addEq(leadTnInputShipment.state, DbUpsSftpLeadTnInputShipment.State.PENDING)
        }.list()
    }

    fun findPending(
        session: ReadSession,
        time: DateTime,
    ): List<DbUpsSftpLeadTnInputShipment> {
        return session.createYawnCriteria(DbUpsSftpLeadTnInputShipmentTable) { leadTnInputShipment ->
            addEq(leadTnInputShipment.state, DbUpsSftpLeadTnInputShipment.State.PENDING)
            addLt(leadTnInputShipment.dueAt, time)
        }.list()
    }

    /**
     * Returns the tracking codes among [pendingTrackingCodes] that correspond to PENDING
     * retry entries (is_retry = true).
     */
    fun findPendingRetryTrackingCodes(
        session: ReadSession,
        pendingTrackingCodes: List<String>,
    ): List<String> {
        return session.createYawnProjectedCriteria(DbUpsSftpLeadTnInputShipmentTable) { entity ->
            addIn(entity.trackingCode, pendingTrackingCodes)
            addEq(entity.isRetry, true)
            addEq(entity.state, DbUpsSftpLeadTnInputShipment.State.PENDING)
            project(entity.trackingCode)
        }.list()
    }

    /**
     * Returns the subset of [trackingCodes] that have at least one non-retry entry
     * (is_retry = false) created at or after [after]. Used to identify retry codes that
     * still have a "live" original attempt within the 3-day cost-finalization window.
     */
    fun findTrackingCodesWithRecentOriginals(
        session: ReadSession,
        trackingCodes: List<String>,
        after: DateTime,
    ): Set<String> {
        return session.createYawnProjectedCriteria(DbUpsSftpLeadTnInputShipmentTable) { entity ->
            addIn(entity.trackingCode, trackingCodes)
            addEq(entity.isRetry, false)
            addGe(entity.createdAt, after)
            project(YawnProjections.groupBy(entity.trackingCode))
        }.set()
    }

    /**
     * Returns the subset of [trackingCodes] that have a PENDING retry entry (is_retry = true)
     * and no prior retry entry in SENT state with [sentAt] at or after [sentAfter].
     */
    fun findUniquePendingRetryTrackingCodes(
        session: ReadSession,
        trackingCodes: List<String>,
        sentAfter: DateTime,
    ): Set<String> {
        return session.createYawnProjectedCriteria(DbUpsSftpLeadTnInputShipmentTable) { pending ->
            addIn(pending.trackingCode, trackingCodes)
            addEq(pending.isRetry, true)
            addEq(pending.state, DbUpsSftpLeadTnInputShipment.State.PENDING)

            addNotExists(
                DbUpsSftpLeadTnInputShipmentTable.forSubQuery(),
            ) { prior ->
                addEq(prior.trackingCode, pending.trackingCode)
                addEq(prior.isRetry, true)
                addEq(prior.state, DbUpsSftpLeadTnInputShipment.State.SENT)
                addGe(prior.sentAt, sentAfter)
            }
            project(YawnProjections.groupBy(pending.trackingCode))
        }.set()
    }

    /**
     * Returns the most recently sent queue entry matching any of the given tracking codes,
     * or `null` if none were sent. The 3-day recency window matches the worst-case cost
     * finalization deadline — anything uploaded before that is no longer relevant.
     */
    fun findMostRecentSentByTrackingCodes(
        session: ReadSession,
        trackingCodes: List<String>,
        now: DateTime,
    ): DbUpsSftpLeadTnInputShipment? {
        if (trackingCodes.isEmpty()) return null
        return session.createYawnCriteria(DbUpsSftpLeadTnInputShipmentTable) { leadTnInputShipment ->
            addIn(leadTnInputShipment.trackingCode, trackingCodes)
            addEq(leadTnInputShipment.state, DbUpsSftpLeadTnInputShipment.State.SENT)
            addGe(leadTnInputShipment.sentAt, now.minusDays(3))
            orderDesc(leadTnInputShipment.sentAt)
        }
            .maxResults(1)
            .list()
            .singleOrNull()
    }
}
