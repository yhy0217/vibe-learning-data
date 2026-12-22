package com.faire.pos

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.common.toDateTime
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.pos.DbPosLinkInventorySyncStatus.PosLinkInventorySyncStatusId
import com.faire.shop_integration.PosLinkInventorySyncEvent
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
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

@Entity
@YawnEntity
@Table(name = "pos_link_inventory_sync_status")
internal class DbPosLinkInventorySyncStatus :
    DbReplicatedEntity<PosLinkInventorySyncEvent>,
    DbTimestampedEntity(),
    DbCompositeKeyEntity<PosLinkInventorySyncStatusId, DbPosLinkInventorySyncStatus> {
    @Embeddable
    data class PosLinkInventorySyncStatusId(
        @Column(nullable = false, updatable = false)
        var retailerToken: Token<RETAILER>,

        @Column(nullable = false, updatable = false)
        var posLinkToken: Token<RETAILER_POS_RETAILER_LINK>,
    ) : CompositeId<DbPosLinkInventorySyncStatus> {
        override val id: Id<DbPosLinkInventorySyncStatus>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: PosLinkInventorySyncStatusId
        protected set

    @Column(nullable = false)
    @Version
    var version: Long = 0

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var posType: RetailerPosType
        protected set

    @Column(nullable = false)
    lateinit var inventorySyncCompletedAt: DateTime
        protected set

    override fun sync(event: PosLinkInventorySyncEvent) {
        posType = event.posType
        inventorySyncCompletedAt = event.inventorySyncCompletedAtMillis.toDateTime()
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: PosLinkInventorySyncEvent) {
        cid = PosLinkInventorySyncStatusId(
            retailerToken = event.retailerToken,
            posLinkToken = event.posLinkToken,
        )
        sync(event)
    }
}
