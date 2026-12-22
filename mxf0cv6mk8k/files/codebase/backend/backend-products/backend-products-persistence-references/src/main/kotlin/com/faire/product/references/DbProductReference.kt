// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.references

import com.faire.brand.DbBrandReference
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
    lateinit var brand: DbBrandReference
        protected set

    @Column(name = "brand_token", insertable = false, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "name")
    lateinit var untranslatedName: String
        protected set

    @Embedded
    var states: DbBackendProductStatesData = DbBackendProductStatesData()
        protected set

    internal constructor(
        id: Id<DbProductReference>,
        token: Token<PRODUCT>,
        brand: DbBrandReference,
        brandToken: Token<BRAND>,
        untranslatedName: String,
        states: DbBackendProductStatesData,
    ) : this() {
        this.id = id
        this.token = token
        this.brand = brand
        this.brandToken = brandToken
        this.untranslatedName = untranslatedName
        this.states = states
    }

    companion object {
        fun create(
            id: Id<DbProductReference>,
            token: Token<PRODUCT>,
            brand: DbBrandReference,
            brandToken: Token<BRAND>,
            untranslatedName: String,
            states: DbBackendProductStatesData,
        ): DbProductReference {
            return DbProductReference(
                id = id,
                token = token,
                brand = brand,
                brandToken = brandToken,
                untranslatedName = untranslatedName,
                states = states,
            )
        }
    }
}
