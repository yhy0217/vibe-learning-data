package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.retailers.RetailerBrandInsightEvent
import com.faire.yawn.YawnEntity
import com.squareup.wire.get
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

private const val CONTENT_LENGTH = 1024

@YawnEntity
@Entity
@Table(name = "retailer_brand_insights")
internal class DbRetailerBrandInsight internal constructor() :
    DbExposedEntity<RETAILER_BRAND_INSIGHT>,
    DbReplicatedEntity<RetailerBrandInsightEvent> {

    @Transient
    override val id: Id<DbRetailerBrandInsight> = Id.of(0)

    @Column(updatable = false, nullable = false)
    lateinit var sourceCreatedAt: DateTime
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var sourceUpdatedAt: DateTime
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_BRAND_INSIGHT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: InsightType
        protected set

    @Column(nullable = false)
    @Version
    override var sourceVersion: Long = 0

    @Column(length = CONTENT_LENGTH)
    var content: String? = null

    @Column(name = "retailer_token")
    var retailerToken: Token<RETAILER>? = null

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>

    @Column(nullable = false)
    lateinit var availableAt: DateTime

    @Column(nullable = false)
    lateinit var expiresAt: DateTime

    @Column(nullable = false)
    var deleted: Boolean = false

    override fun initialize(session: WriteSession, event: RetailerBrandInsightEvent) {
        token = event.token
    }

    override fun sync(event: RetailerBrandInsightEvent) {
        retailerToken = event.retailerToken
        brandToken = event.brandToken
        type = event.type
        content = event.content
        sourceCreatedAt = event.createdAt
        sourceUpdatedAt = event.updatedAt
        availableAt = event.availableAt
        expiresAt = event.expiresAt
        sourceVersion = event.version
        deleted = event.deleted ?: false
    }
}
