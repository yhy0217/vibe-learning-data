// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductCreationSourceEvent
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.references.DbProductReference
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table

@YawnEntity
@Entity(name = "product_creation_sources")
@Table(name = "product_creation_sources")
@Immutable
@TagProductArea(ProductArea.PRODUCTS)
class DbProductCreationSource protected constructor() :
    DbTimestampedEntity(),
    DbEntity,
    DbReplicatedEntity<ProductCreationSourceEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbProductCreationSource>
        protected set

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    var product: DbProductReference? = null
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(updatable = false)
    @Enumerated(value = EnumType.STRING)
    var createdBy: Product.CreatedBy? = null
        protected set

    @Column(name = "created_by_user_token", updatable = false)
    var createdByUserToken: Token<USER>? = null

    @Column(updatable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var createdWith: Product.CreatedWith
        protected set

    @Column(updatable = false)
    var createdWithApiPartnerToken: Token<API_PARTNER>? = null

    override fun sync(event: ProductCreationSourceEvent) {
        productToken = event.productToken
        brandToken = event.brandToken
        sourceVersion = event.version
        createdBy = event.createdBy
        createdByUserToken = event.createdByUserToken
        createdWith = event.createdWith
        createdWithApiPartnerToken = event.createdWithApiPartnerToken
    }

    override fun initialize(session: WriteSession, event: ProductCreationSourceEvent) = Unit

    fun toProto(): ProductCreationSource {
        return ProductCreationSource(
            createdBy = createdBy,
            createdByUserToken = createdByUserToken,
            createdWith = createdWith,
            createdWithApiPartnerToken = createdWithApiPartnerToken,
        )
    }

    private constructor(
        product: DbProductReference,
        createdAt: DateTime,
        createdBy: Product.CreatedBy?,
        createdByUserToken: Token<USER>?,
        createdWith: Product.CreatedWith,
        createdWithApiPartnerToken: Token<API_PARTNER>?,
    ) : this() {
        this.product = product
        this.productToken = product.token
        this.brandToken = product.brandToken
        this.createdAt = createdAt
        this.createdBy = createdBy
        this.createdByUserToken = createdByUserToken
        this.createdWith = createdWith
        this.createdWithApiPartnerToken = createdWithApiPartnerToken
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            product: DbBackendProduct,
            createdAt: DateTime,
            source: ProductCreationSource,
        ): DbProductCreationSource {
            val dbProductCreationSource = DbProductCreationSource(
                product = product.toProductReference(),
                createdAt = createdAt,
                createdBy = source.createdBy,
                createdByUserToken = source.createdByUserToken,
                createdWith = source.createdWith,
                createdWithApiPartnerToken = source.createdWithApiPartnerToken,
            )
            session.save(dbProductCreationSource)
            return dbProductCreationSource
        }
    }
}
