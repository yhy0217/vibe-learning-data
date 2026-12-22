package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.dataimport.DbImportedEntity
import com.faire.core.dataimport.DbImportedEntityBase
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import javax.persistence.Id as JpaId

/**
 * Precomputed dormancy eligibility for a product, imported from Snowflake.
 *
 * `computed_at` is what the warehouse publishes as the run's computation time, which is why
 * [DbImportedEntity.importedAsOf] is mapped onto it rather than onto a column of the framework's
 * own.
 */
@YawnEntity
@Entity
@Table(name = "product_dormant_statuses")
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@LoggedEntity
class DbCatalogProductDormantStatus internal constructor() : DbImportedEntityBase<PRODUCT>() {

    @Transient
    override var id: Id<DbCatalogProductDormantStatus> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @JpaId
    @Column(name = "product_token", updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    @Column(name = "is_dormant_eligible", nullable = false)
    @RecomputeBrandProductSearchIndexOnUpdate(IndexUpdateRequest.UpdateScope.DORMANT_STATUS)
    var isDormantEligible: Boolean = false

    /**
     * Deliberately not annotated with [RecomputeBrandProductSearchIndexOnUpdate]: the sync rewrites this on every
     * synced row on every run, so annotating it would reindex essentially the whole catalog daily. Only a change to
     * [isDormantEligible] affects the search index.
     */
    @Column(name = "computed_at", nullable = false)
    lateinit var computedAt: DateTime

    override var importedAsOf: DateTime?
        get() = if (::computedAt.isInitialized) computedAt else null
        set(value) {
            computedAt = checkNotNull(value) { "an imported product_dormant_statuses row always carries computed_at" }
        }

    constructor(
        productToken: Token<PRODUCT>,
        isDormantEligible: Boolean,
        computedAt: DateTime,
    ) : this() {
        this.token = productToken
        this.isDormantEligible = isDormantEligible
        this.computedAt = computedAt
    }
}
