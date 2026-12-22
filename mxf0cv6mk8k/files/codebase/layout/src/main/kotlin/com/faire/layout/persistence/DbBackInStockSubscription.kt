package com.faire.layout.persistence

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
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "back_in_stock_subscriptions")
internal class DbBackInStockSubscription :
    DbReplicatedEntity<EventSubscriptionEvent>,
    DbCompositeKeyEntity<DbBackInStockSubscription.BackInStockSubscriptionId, DbBackInStockSubscription> {
    @Embeddable
    internal data class BackInStockSubscriptionId(
        @Column(updatable = false, nullable = false)
        var eventIdentifier: String,

        @Column(updatable = false, nullable = false)
        var recipientIdentifier: String,
    ) : CompositeId<DbBackInStockSubscription> {
        override val id: Id<DbBackInStockSubscription>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BackInStockSubscriptionId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var active: Boolean = true
        protected set

    @Column(nullable = false)
    lateinit var createdAt: DateTime
        protected set

    override fun sync(event: EventSubscriptionEvent) {
        active = !event.deletedByRecipient && event.completedAt == null
        createdAt = event.createdAt
    }

    override fun initialize(session: WriteSession, event: EventSubscriptionEvent) {
        cid = BackInStockSubscriptionId(
            eventIdentifier = event.eventIdentifier,
            recipientIdentifier = event.recipientIdentifier,
        )
    }
}
