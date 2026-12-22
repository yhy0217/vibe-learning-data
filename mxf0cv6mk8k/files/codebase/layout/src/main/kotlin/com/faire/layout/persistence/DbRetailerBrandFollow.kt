package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerBrandFollowEvent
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
@Table(name = "retailer_brand_follows")
internal class DbRetailerBrandFollow :
    DbEntity,
    DbReplicatedEntity<RetailerBrandFollowEvent>,
    DbCompositeKeyEntity<DbRetailerBrandFollow.RetailerBrandFollowsId, DbRetailerBrandFollow> {
    @Embeddable
    internal data class RetailerBrandFollowsId(
        @Column(nullable = false)
        var brandToken: Token<BRAND>,

        @Column(nullable = false)
        var retailerToken: Token<RETAILER>,
    ) : CompositeId<DbRetailerBrandFollow> {
        override val id: Id<DbRetailerBrandFollow>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerBrandFollowsId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var deleted: Boolean = false

    @Column
    lateinit var sourceUpdatedAt: DateTime

    override fun sync(event: RetailerBrandFollowEvent) {
        deleted = event.deleted
        sourceUpdatedAt = event.updatedAt!!
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerBrandFollowEvent) {
        cid = RetailerBrandFollowsId(event.brandToken, event.retailerToken)
    }
}
