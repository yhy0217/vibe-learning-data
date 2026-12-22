package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone.NO_RETAILER_MILESTONE
import com.faire.users.UserMilestoneEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.Table

@Embeddable
internal data class UserMilestoneId(
    @Column(name = "user_token", updatable = false, nullable = false)
    var userToken: Token<USER>,

    @Column(nullable = false)
    @Enumerated(STRING)
    var retailerMilestone: RetailerMilestone = NO_RETAILER_MILESTONE,
) : CompositeId<DbUserMilestone> {
    override val id: Id<DbUserMilestone>
        get() = Id.of(0)
}

@YawnEntity
@Entity
@Table(name = "user_milestones")
internal class DbUserMilestone :
    DbTimestampedEntity(),
    DbReplicatedEntity<UserMilestoneEvent>,
    DbCompositeKeyEntity<UserMilestoneId, DbUserMilestone>,
    Wireable<UserMilestone> {

    @EmbeddedId
    override lateinit var cid: UserMilestoneId
        protected set

    @Column(nullable = false)
    var count: Long = 1L
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: UserMilestoneEvent) {
        createdAt = event.createdAt
        count = event.count
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: UserMilestoneEvent) {
        cid = UserMilestoneId(
            userToken = event.userToken,
            retailerMilestone = event.retailerMilestone ?: NO_RETAILER_MILESTONE,
        )
    }

    override fun toWire(wireAdapter: WireAdapter): UserMilestone {
        return UserMilestone(
            count = count,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            retailerMilestone = if (cid.retailerMilestone == NO_RETAILER_MILESTONE) null else cid.retailerMilestone,
        )
    }
}
