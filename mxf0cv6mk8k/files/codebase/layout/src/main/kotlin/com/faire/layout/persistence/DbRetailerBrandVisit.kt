package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbRetailerBrandVisit.DbRetailerBrandVisitId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.retailers.RetailerBrandVisitEvent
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
@Table(name = "retailer_brand_visits")
internal class DbRetailerBrandVisit() : DbCompositeKeyEntity<DbRetailerBrandVisitId, DbRetailerBrandVisit> {
    @Embeddable
    data class DbRetailerBrandVisitId(
        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<BRAND>,
    ) : CompositeId<DbRetailerBrandVisit> {
        override val id: Id<DbRetailerBrandVisit>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: DbRetailerBrandVisitId
        protected set

    @Version
    @Column
    var version: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var lastVisitedAt: DateTime
        protected set

    /**
     * Field unique to Layout service version of DbRetailerBrandVisit.
     * Indicates the time when the retailer dismissed the brand from recently viewed brands.
     */
    @Column
    var lastDismissedAt: DateTime? = null

    constructor(event: RetailerBrandVisitEvent) : this() {
        cid = DbRetailerBrandVisitId(event.retailerToken, event.brandToken)
        sync(event)
    }

    fun sync(event: RetailerBrandVisitEvent) {
        this.lastVisitedAt = event.visitedAt
    }
}
