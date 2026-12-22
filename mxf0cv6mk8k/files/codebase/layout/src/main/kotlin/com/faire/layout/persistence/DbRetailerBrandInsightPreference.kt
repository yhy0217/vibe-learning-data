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
import com.faire.retailers.RetailerBrandInsightPreferenceEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_brand_insight_preferences")
internal class DbRetailerBrandInsightPreference :
    DbEntity,
    DbReplicatedEntity<RetailerBrandInsightPreferenceEvent>,
    DbCompositeKeyEntity<
        DbRetailerBrandInsightPreference.RetailerBrandInsightPreferenceId,
        DbRetailerBrandInsightPreference,
        > {
    @Embeddable
    internal data class RetailerBrandInsightPreferenceId(
        @Column(nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(nullable = false)
        var brandToken: Token<BRAND>,
    ) : CompositeId<DbRetailerBrandInsightPreference> {
        override val id: Id<DbRetailerBrandInsightPreference>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerBrandInsightPreferenceId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var isMuted: Boolean = false

    override fun sync(event: RetailerBrandInsightPreferenceEvent) {
        isMuted = event.isMuted
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerBrandInsightPreferenceEvent) {
        cid = RetailerBrandInsightPreferenceId(event.retailerToken, event.brandToken)
    }
}
