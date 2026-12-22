package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient

@LoggedEntity
@YawnEntity
@Entity
@Immutable
@Table(name = "brand_entity_resolution_requests")
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class DbBrandEntityResolutionRequest : DbExposedEntity<BRAND_ENTITY_RESOLUTION_REQUEST>, DbTimestampedEntity() {
    @Transient
    override val id: Id<DbBrandEntityResolutionRequest> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<BRAND_ENTITY_RESOLUTION_REQUEST>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var brandLink: DbBrandLink
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var runId: String
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var scheduledAt: DateTime
        protected set

    @Column(nullable = false, updatable = false)
    var shopifyOptionCount: Int = 0
        protected set

    @Column(nullable = false, updatable = false)
    var faireOptionCount: Int = 0
        protected set

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbBrandLink: DbBrandLink,
            scheduledAt: DateTime,
            shopifyOptionCount: Int,
            faireOptionCount: Int,
            token: Token<BRAND_ENTITY_RESOLUTION_REQUEST> = Token.generate(),
        ): DbBrandEntityResolutionRequest {
            return session.save(
                DbBrandEntityResolutionRequest().apply {
                    this.token = token
                    this.brandLink = dbBrandLink
                    this.runId = TokenCharGenerators.SECURE.generate()
                    this.scheduledAt = scheduledAt
                    this.shopifyOptionCount = shopifyOptionCount
                    this.faireOptionCount = faireOptionCount
                },
            )
        }
    }
}
