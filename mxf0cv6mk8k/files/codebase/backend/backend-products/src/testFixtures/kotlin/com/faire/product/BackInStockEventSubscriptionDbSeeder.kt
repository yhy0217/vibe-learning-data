package com.faire.product

import com.faire.events.DbEventSubscription
import com.faire.persistence.Transactor
import com.faire.proto.data.EventSubscriptionType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BackInStockEventSubscriptionDbSeeder @Inject internal constructor(
    private val transactor: Transactor,
    private val eventSubscriptionFactory: DbEventSubscription.Factory,
) {
    fun seed(eventIdentifier: String, recipientIdentifier: String) {
        transactor.callPrimary { session ->
            eventSubscriptionFactory.create(
                session = session,
                eventType = EventSubscriptionType.BACK_IN_STOCK,
                eventIdentifier = eventIdentifier,
                recipientIdentifier = recipientIdentifier,
            )
        }
    }
}
