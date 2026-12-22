package com.faire.catalogs.persistence.taxonomy.entities

import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.catalogs.taxonomy.ProductTaxonomyTypeSourceEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductTaxonomyTypeSource.Status
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@LoggedEntity
@YawnEntity
@Entity
@Table(name = "product_taxonomy_type_sources")
class DbCatalogProductTaxonomyTypeSource protected constructor() :
    DbTimestampedEntity(),
    PublishableEntity<ProductTaxonomyTypeSourceEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductTaxonomyTypeSource>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Suppress("UnusedPrivateProperty") // Used by Hibernate for insert operations
    @Column(insertable = true, updatable = false)
    private var sourceVersion: Long = 0L

    @Column(nullable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    protected lateinit var product: DbProductReference

    val brandToken: Token<BRAND>
        get() = product.brandToken

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var status: Status

    override fun getEvent(wireAdapter: WireAdapter): ProductTaxonomyTypeSourceEvent {
        return ProductTaxonomyTypeSourceEvent(
            version = version,
            productToken = productToken,
            status = status,
            brandToken = product.brandToken,
        )
    }

    internal constructor(
        product: DbProductReference,
        status: Status,
    ) : this() {
        this.id = Id.generate()
        this.productToken = product.token
        this.product = product
        this.status = status
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            product: DbProductReference,
            status: Status,
        ): DbCatalogProductTaxonomyTypeSource {
            return session.save(DbCatalogProductTaxonomyTypeSource(product, status))
        }
    }
}
