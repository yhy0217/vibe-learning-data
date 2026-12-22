package com.faire.catalogs.persistence.entities

import com.faire.catalogs.products.ProductCreationSourceEvent
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity
@Table(name = "product_creation_sources")
@Immutable
class DbCatalogProductCreationSource :
    DbTimestampedEntity,
    PublishableEntity<ProductCreationSourceEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductCreationSource>
        protected set

    // Required to implement PublishableEntity
    @get:Transient
    override val version: Long
        get() = 0

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var product: DbCatalogProduct? = null
        protected set

    @Column(updatable = false)
    @Enumerated(value = EnumType.STRING)
    var createdBy: Product.CreatedBy? = null
        protected set

    @Column(updatable = false)
    var createdByUserToken: Token<USER>? = null
        protected set

    @Column(updatable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var createdWith: Product.CreatedWith
        protected set

    @Column(updatable = false)
    var createdWithApiPartnerToken: Token<API_PARTNER>? = null
        protected set

    private constructor(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        createdAt: DateTime,
        source: ProductCreationSource,
    ) : super() {
        id = Id.generate()
        this.productToken = productToken
        this.brandToken = brandToken
        this.createdAt = createdAt
        createdBy = source.createdBy
        createdByUserToken = source.createdByUserToken
        createdWith = source.createdWith
        createdWithApiPartnerToken = source.createdWithApiPartnerToken
    }

    fun toProto(): ProductCreationSource {
        return ProductCreationSource(
            createdBy = createdBy,
            createdByUserToken = createdByUserToken,
            createdWith = createdWith,
            createdWithApiPartnerToken = createdWithApiPartnerToken,
        )
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductCreationSourceEvent {
        return ProductCreationSourceEvent(
            productToken = productToken,
            createdBy = createdBy,
            createdByUserToken = createdByUserToken,
            createdWith = createdWith,
            createdWithApiPartnerToken = createdWithApiPartnerToken,
            brandToken = brandToken,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            brandToken: Token<BRAND>,
            createdAt: DateTime,
            source: ProductCreationSource,
        ): DbCatalogProductCreationSource {
            return session.save(
                DbCatalogProductCreationSource(
                    productToken = productToken,
                    brandToken = brandToken,
                    createdAt = createdAt,
                    source = source,
                ),
            )
        }
    }
}
