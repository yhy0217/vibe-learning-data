package com.faire.carts.persistence

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

internal object BackInStockNotificationQueries {
    fun getBackInStockNotificationForUserAndEventIdentifier(
        session: ReadSession,
        recipientIdentifier: String,
        eventIdentifier: String,
    ): DbBackInStockSubscription? {
        return session.createYawnCriteria(DbBackInStockSubscriptionTable) { backInStockSubscriptions ->
            addEq(backInStockSubscriptions.cid.eventIdentifier, eventIdentifier)
            addEq(backInStockSubscriptions.cid.recipientIdentifier, recipientIdentifier)
        }.uniqueResult()
    }

    fun getBackInStockNotificationStatusForUserByEventIdentifier(
        session: ReadSession,
        recipientIdentifier: String,
        eventIdentifiers: List<String>,
    ): Map<String, Boolean> {
        return session.createYawnProjectedCriteria(DbBackInStockSubscriptionTable) { backInStockSubscriptions ->
            addIn(backInStockSubscriptions.cid.eventIdentifier, eventIdentifiers)
            addEq(backInStockSubscriptions.cid.recipientIdentifier, recipientIdentifier)

            project(YawnProjections.pair(backInStockSubscriptions.cid.eventIdentifier, backInStockSubscriptions.active))
        }.list().toMap()
    }

    @YawnProjection
    data class NotificationStatus(
        val eventIdentifier: String,
        val active: Boolean,
    )
}
