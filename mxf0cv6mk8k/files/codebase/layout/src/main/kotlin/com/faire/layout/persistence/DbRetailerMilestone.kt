package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.UserMilestone
import com.faire.users.UserMilestoneEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@Embeddable
internal data class RetailerMilestoneId(
    @Column(name = "retailer_token", updatable = false, nullable = false)
    var retailerToken: Token<RETAILER>,

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var retailerMilestone: UserMilestone.RetailerMilestone = UserMilestone.RetailerMilestone.NO_RETAILER_MILESTONE,
) : CompositeId<DbRetailerMilestone> {
    override val id: Id<DbRetailerMilestone>
        get() = Id.of(0)
}

@YawnEntity
@Entity
@Table(name = "retailer_milestones")
internal class DbRetailerMilestone :
    DbEntity,
    DbReplicatedEntity<UserMilestoneEvent>,
    DbCompositeKeyEntity<RetailerMilestoneId, DbRetailerMilestone> {
    @EmbeddedId
    override lateinit var cid: RetailerMilestoneId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    lateinit var createdAt: DateTime
        protected set

    @Column
    var countUpdatedAt: DateTime? = null
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var count: Long = 1L
        protected set

    override fun sync(event: UserMilestoneEvent) {
        sourceVersion = event.version
        count = event.count
        createdAt = event.createdAt
        countUpdatedAt = event.countUpdatedAt
    }

    override fun initialize(session: WriteSession, event: UserMilestoneEvent) {
        cid = RetailerMilestoneId(
            retailerToken = event.retailerToken!!,
            retailerMilestone = event.retailerMilestone!!,
        )
    }
}
