package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductStatesData
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.castAs
import com.faire.persistence.references.DbEntityReference
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table

/**
 * Implements a read-only projection of a limited set of fields for accessing Product instances.
 *
 * This entity should be used over [DbBackendProduct] as it pulls *significantly* fewer columns than the full
 * entity.
 */
@YawnEntity
@BatchSize(size = 100)
@Entity(name = "product_view")
@Table(name = "products")
@EntityListeners(ReadOnlyEntity::class)
@TagProductArea(ProductArea.PRODUCTS)
class DbProductReference internal constructor() :
    DbEntity,
    DbEntityReference<DbProductReference>,
    DbExposedEntity<PRODUCT>,
    SerializableForHibernateBugHHH7668 {
    @Column(updatable = false, insertable = false, nullable = false)
    override lateinit var id: Id<DbProductReference>
        protected set

    @javax.persistence.Id
    override lateinit var token: Token<PRODUCT>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", insertable = false, updatable = false, nullable = false)
    lateinit var brand: DbCatalogBrand
        protected set

    @Column(name = "brand_token", insertable = false, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Embedded
    var states: DbCatalogProductStatesData = DbCatalogProductStatesData()
        protected set

    internal constructor(
        dbProduct: DbCatalogProduct,
    ) : this() {
        this.id = dbProduct.id.castAs()
        this.token = dbProduct.token
        this.brandToken = dbProduct.brandToken
        this.brand = dbProduct.brand
        this.states = dbProduct.states
    }

    companion object {
        fun DbCatalogProduct.toProductReference(): DbProductReference = DbProductReference(this)
    }
}
