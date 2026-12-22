package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerInsightViewEvent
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
@Table(name = "retailer_insight_views")
internal class DbRetailerInsightView :
    DbEntity,
    DbReplicatedEntity<RetailerInsightViewEvent>,
    DbCompositeKeyEntity<DbRetailerInsightView.RetailerInsightViewId, DbRetailerInsightView> {

    @Embeddable
    internal data class RetailerInsightViewId(
        @Column(name = "retailer_token", nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "insight_token", nullable = false)
        var insightToken: Token<RETAILER_BRAND_INSIGHT>,
    ) : CompositeId<DbRetailerInsightView> {
        override val id: Id<DbRetailerInsightView>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerInsightViewId
        protected set

    val retailerToken: Token<RETAILER>
        get() = cid.retailerToken

    val insightToken: Token<RETAILER_BRAND_INSIGHT>
        get() = cid.insightToken

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var createdAt: DateTime
        protected set

    override fun sync(event: RetailerInsightViewEvent) {
        createdAt = event.createdAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerInsightViewEvent) {
        cid = RetailerInsightViewId(event.retailerToken, event.insightToken)
    }
}
