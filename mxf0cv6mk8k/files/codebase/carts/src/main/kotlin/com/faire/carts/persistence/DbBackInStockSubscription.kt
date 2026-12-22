package com.faire.carts.persistence

import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.EventSubscriptionEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class BackInStockSubscriptionId(
    @Column(name = "event_identifier", updatable = false, nullable = false)
    var eventIdentifier: String,

    @Column(name = "recipient_identifier", updatable = false, nullable = false)
    var recipientIdentifier: String,

    @Transient
    override val id: Id<DbBackInStockSubscription> = Id.of(0),
) : CompositeId<DbBackInStockSubscription>

@YawnEntity
@Entity(name = "back_in_stock_subscriptions")
@Table(name = "back_in_stock_subscriptions")
internal class DbBackInStockSubscription :
    DbReplicatedEntity<EventSubscriptionEvent>,
    DbCompositeKeyEntity<BackInStockSubscriptionId, DbBackInStockSubscription> {
    @EmbeddedId
    override lateinit var cid: BackInStockSubscriptionId
        protected set

    @Column
    @Version
    var version: Long = 0

    // This column is required but doesn't really mean much since we only care about the most recent
    // event subscription that a retailer has
    @Column
    override var sourceVersion: Long = 0

    @Column
    var active: Boolean = true

    @Column
    lateinit var createdAt: DateTime

    override fun sync(event: EventSubscriptionEvent) {
        this.cid = BackInStockSubscriptionId(
            eventIdentifier = event.eventIdentifier,
            recipientIdentifier = event.recipientIdentifier,
        )
        this.active = !event.deletedByRecipient && event.completedAt == null
        this.createdAt = event.createdAt
    }

    override fun initialize(session: WriteSession, event: EventSubscriptionEvent) = Unit
}
