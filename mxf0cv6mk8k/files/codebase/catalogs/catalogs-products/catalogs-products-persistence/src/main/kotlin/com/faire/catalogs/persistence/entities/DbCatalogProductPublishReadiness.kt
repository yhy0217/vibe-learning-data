package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Whether a draft would pass publish validation if it were published now, as of [computedAt]. Stored so the brand
 * product search index can read it instead of validating every draft each time it is rebuilt.
 */
@YawnEntity
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@Entity
@Table(name = "product_publish_readiness")
class DbCatalogProductPublishReadiness :
    DbTimestampedEntity,
    DbExposedEntity<PRODUCT> {

    @get:Transient
    override val id: Id<DbCatalogProductPublishReadiness>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(name = "product_token", updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "is_ready_to_publish", nullable = false)
    @RecomputeBrandProductSearchIndexOnUpdate(IndexUpdateRequest.UpdateScope.PUBLISH_READINESS)
    var isReadyToPublish: Boolean = false
        protected set

    /** Not annotated with [RecomputeBrandProductSearchIndexOnUpdate]: it changes on every recompute. */
    @Column(name = "computed_at", nullable = false)
    lateinit var computedAt: DateTime
        protected set

    fun update(isReadyToPublish: Boolean, computedAt: DateTime) {
        this.isReadyToPublish = isReadyToPublish
        this.computedAt = computedAt
    }

    private constructor(
        productToken: Token<PRODUCT>,
        isReadyToPublish: Boolean,
        computedAt: DateTime,
    ) : super() {
        this.token = productToken
        this.isReadyToPublish = isReadyToPublish
        this.computedAt = computedAt
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            isReadyToPublish: Boolean,
            computedAt: DateTime,
        ): DbCatalogProductPublishReadiness {
            return session.save(
                DbCatalogProductPublishReadiness(
                    productToken = productToken,
                    isReadyToPublish = isReadyToPublish,
                    computedAt = computedAt,
                ),
            )
        }
    }
}
