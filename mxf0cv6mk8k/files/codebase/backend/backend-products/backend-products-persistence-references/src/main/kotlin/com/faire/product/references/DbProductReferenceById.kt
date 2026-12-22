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
import com.faire.persistence.castAs
import com.faire.persistence.references.DbEntityReference
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table

/**
 * Implements a read-only projection of a limited set of fields for accessing Product instances.
 *
 * Prefer to use [DbProductReference] which joins by [DbProductReference.token]. Products are replicated
 * from `catalogs` service, thus should prefer token `JOIN`.
 *
 * @see DbProductReference
 */
@YawnEntity
@BatchSize(size = 100)
@Entity(name = "product_view_by_id")
@Table(name = "products")
@EntityListeners(ReadOnlyEntity::class)
@TagProductArea(ProductArea.PRODUCTS)
class DbProductReferenceById internal constructor() :
    DbEntity,
    DbEntityReference<DbProductReferenceById>,
    DbExposedEntity<PRODUCT>,
    SerializableForHibernateBugHHH7668 {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbProductReferenceById>
        protected set

    @Column(insertable = false, updatable = false, nullable = false)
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

    companion object {
        fun DbProductReference.toById(): DbProductReferenceById {
            return DbProductReferenceById().apply {
                this.id = this@toById.id.castAs()
                this.token = this@toById.token
                this.brandToken = this@toById.brandToken
                this.brand = this@toById.brand
                this.untranslatedName = this@toById.untranslatedName
            }
        }
    }
}
