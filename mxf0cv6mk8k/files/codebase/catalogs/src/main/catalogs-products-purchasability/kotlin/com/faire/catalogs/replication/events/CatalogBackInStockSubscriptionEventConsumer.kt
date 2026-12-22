package com.faire.catalogs.replication.events

import com.faire.api.common.isTokenOf
import com.faire.catalogs.persistence.queries.EventSubscriptionQueries
import com.faire.catalogs.persistence.queries.EventSubscriptionRecipient
import com.faire.catalogs.persistence.queries.EventSubscriptionToken
import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscription
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.EventSubscriptionType
import com.faire.retailers.EventSubscriptionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class CatalogBackInStockSubscriptionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogEventSubscription,
        EventSubscriptionEvent,
        CatalogBackInStockSubscriptionEventConsumer.EntityKey,
        >() {

    override fun shouldConsume(event: EventSubscriptionEvent): Boolean {
        if (event.eventType != EventSubscriptionType.BACK_IN_STOCK) return false
        return super.shouldConsume(event)
    }

    override fun groupBatches(events: Map<EntityKey, EventSubscriptionEvent>):
        Iterable<Map<EntityKey, EventSubscriptionEvent>> {
        // group on the watched token, so we can update all subscriptions for a given token in one txn
        // we still want to keep the original entity key since the recipient token is necessary to uniquely identify
        // the subscription
        return events.entries.groupBy { it.key.watchedToken }.values.map { keyEventPairs ->
            keyEventPairs.associateBy({ it.key }, { it.value })
        }
    }

    override fun toEntityKey(event: EventSubscriptionEvent): EntityKey {
        return EntityKey(
            watchedToken = event.eventIdentifier.toEventSubscriptionToken(),
            recipientToken = event.recipientIdentifier.toEventSubscriptionRecipient(),
        )
    }

    override fun getEntities(session: ReadSession, entityKeys: Collection<EntityKey>):
        Map<EntityKey, DbCatalogEventSubscription> {
        val subscriptions = EventSubscriptionQueries.getByWatchedTokenAndRecipients(
            session = session,
            eventType = EventSubscriptionType.BACK_IN_STOCK,
            watchedToken = entityKeys.first().watchedToken,
            recipientTokens = entityKeys.mapToSet { it.recipientToken },
        )

        return subscriptions.associateBy { subscription ->
            EntityKey(
                watchedToken = EventSubscriptionToken(subscription.productToken, subscription.productOptionToken),
                recipientToken = EventSubscriptionRecipient(subscription.userToken, subscription.retailerToken),
            )
        }
    }

    // this wrapper is only intended to provide extra context for which token is used
    internal data class EntityKey(
        val watchedToken: EventSubscriptionToken,
        val recipientToken: EventSubscriptionRecipient,
    )

    private fun String.toEventSubscriptionToken(): EventSubscriptionToken {
        return when {
            this.isTokenOf(TokenType.PRODUCT) ->
                EventSubscriptionToken(productToken = this.toToken<PRODUCT>())
            this.isTokenOf(TokenType.PRODUCT_OPTION) ->
                EventSubscriptionToken(productOptionToken = this.toToken<PRODUCT_OPTION>())
            else -> throw IllegalArgumentException("Unsupported token type: $this")
        }
    }

    private fun String.toEventSubscriptionRecipient(): EventSubscriptionRecipient {
        return when {
            this.isTokenOf(TokenType.USER) -> EventSubscriptionRecipient(userToken = this.toToken<USER>())
            this.isTokenOf(TokenType.RETAILER) -> EventSubscriptionRecipient(retailerToken = this.toToken<RETAILER>())
            else -> throw IllegalArgumentException("Unsupported token type: $this")
        }
    }
}
