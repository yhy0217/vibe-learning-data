package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerProductVisitEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_product_visits")
internal class DbRetailerProductVisit : DbEntity, DbReplicatedEntity<RetailerProductVisitEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerProductVisit>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "retailer_token", insertable = true, updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var product: DbProduct

    @Column(name = "product_token", updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>

    @Column(name = "last_performed_at")
    lateinit var lastPerformedAt: DateTime

    override fun sync(event: RetailerProductVisitEvent) {
        retailerToken = event.retailerToken
        productToken = event.productToken
        lastPerformedAt = event.lastPerformedAt
    }

    override fun initialize(session: WriteSession, event: RetailerProductVisitEvent) {
        this.id = Id.generate()
    }
}
