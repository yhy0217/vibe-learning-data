package com.faire.catalogs.persistence.replicated.entities

import com.faire.api.common.isTokenOf
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.EventSubscriptionType
import com.faire.retailers.EventSubscriptionEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "event_subscriptions")
@Table(name = "event_subscriptions")
@TagProductArea(ProductArea.EVENTS)
class DbCatalogEventSubscription : DbTimestampedEntity(), DbReplicatedEntity<EventSubscriptionEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogEventSubscription>
        protected set

    // this could be a product or option token
    @Column(name = "watched_token")
    protected lateinit var watchedToken: Token<*>

    val productToken: Token<PRODUCT>?
        get() {
            return if (watchedToken.type() == TokenType.PRODUCT) watchedToken.id.toToken<PRODUCT>() else null
        }

    val productOptionToken: Token<PRODUCT_OPTION>?
        get() {
            return if (watchedToken.type() == TokenType.PRODUCT_OPTION) {
                watchedToken.id.toToken<PRODUCT_OPTION>()
            } else {
                null
            }
        }

    @Column(name = "recipient_identifier")
    protected lateinit var recipientIdentifier: Token<*>

    val retailerToken: Token<RETAILER>?
        get() {
            return if (recipientIdentifier.type() == TokenType.RETAILER) {
                recipientIdentifier.id.toToken<RETAILER>()
            } else {
                null
            }
        }

    val userToken: Token<USER>?
        get() {
            return if (recipientIdentifier.type() == TokenType.USER) recipientIdentifier.id.toToken<USER>() else null
        }

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var eventType: EventSubscriptionType
        protected set

    @Column
    var deletedByRecipient: Boolean = false
        protected set

    @Column
    var completedAt: DateTime? = null
        protected set

    override fun sync(event: EventSubscriptionEvent) {
        val eventIdentifierToken: Token<*> = when {
            event.eventIdentifier.isTokenOf(TokenType.PRODUCT) -> event.eventIdentifier.toToken<PRODUCT>()
            event.eventIdentifier.isTokenOf(TokenType.PRODUCT_OPTION) -> event.eventIdentifier.toToken<PRODUCT_OPTION>()
            else -> throw IllegalArgumentException("Unknown token type: ${event.eventIdentifier}")
        }
        watchedToken = eventIdentifierToken
        recipientIdentifier = event.recipientIdentifier.toToken<USER>()
        sourceVersion = event.version
        eventType = event.eventType
        deletedByRecipient = event.deletedByRecipient
        completedAt = event.completedAt
    }

    override fun initialize(session: WriteSession, event: EventSubscriptionEvent) {
        id = Id.generate()
    }
}
