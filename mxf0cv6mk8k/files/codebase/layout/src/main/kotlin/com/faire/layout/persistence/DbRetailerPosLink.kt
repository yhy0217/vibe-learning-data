package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.FAIRESYNC
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.shop_integration.RetailerPosLinkEvent
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_pos_links")
@TagProductArea(FAIRESYNC)
class DbRetailerPosLink : DbTimestampedEntity(), DbReplicatedEntity<RetailerPosLinkEvent> {
    @Transient
    override lateinit var id: Id<DbRetailerPosLink>

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var retailerLinkToken: Token<RETAILER_POS_RETAILER_LINK>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "retailer_token", nullable = false, updatable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "retailer_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var retailer: DbRetailer? = null

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var posType: RetailerPosType

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var status: RetailerPosLinkEvent.Status

    @Column(nullable = false)
    var relinkRequired: Boolean = false

    override fun sync(event: RetailerPosLinkEvent) {
        retailerToken = event.retailerToken
        posType = event.posType
        status = event.status
        relinkRequired = event.relinkRequired
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerPosLinkEvent) {
        retailerLinkToken = event.token
    }

    override fun parentEntities(): List<DbEntity> {
        return listOfNotNull(retailer)
    }

    override fun getParentEntities(session: ReadSession): List<DbEntity> {
        if (retailer != null) return listOf(retailer!!)
        val resolved = RetailerQueries.singleOrNullByTokenForUpdate(session, retailerToken)
            ?: throw IllegalStateException("Parent DbRetailer $retailerToken not found for DbRetailerPosLink $retailerLinkToken")
        return listOf(resolved)
    }
}
