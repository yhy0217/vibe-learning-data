package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.ProductOptionCreationSourceEvent
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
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
@Table(name = "product_option_creation_sources")
@Immutable
class DbCatalogProductOptionCreationSource :
    DbTimestampedEntity,
    PublishableEntity<ProductOptionCreationSourceEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductOptionCreationSource>

    @get:Transient
    override val version: Long
        get() = 0L

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productOptionToken", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var productOption: DbCatalogProductOption? = null

    val brandToken: Token<BRAND>
        get() = this.productOption.accessReplicatedAsNotNull().brandToken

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
        productOptionToken: Token<PRODUCT_OPTION>,
        createdAt: DateTime,
        source: ProductCreationSource,
        productOption: DbCatalogProductOption?,
    ) : super() {
        id = Id.generate()
        this.productOptionToken = productOptionToken
        this.createdAt = createdAt
        createdBy = source.createdBy
        createdByUserToken = source.createdByUserToken
        createdWith = source.createdWith
        createdWithApiPartnerToken = source.createdWithApiPartnerToken
        this.productOption = productOption
    }

    fun toProto(): ProductCreationSource {
        return ProductCreationSource(
            createdBy = createdBy,
            createdByUserToken = createdByUserToken,
            createdWith = createdWith,
            createdWithApiPartnerToken = createdWithApiPartnerToken,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            createdAt: DateTime,
            source: ProductCreationSource,
        ): DbCatalogProductOptionCreationSource {
            val dbProductOption = ProductOptionQueries.findByTokenOrNull(session, productOptionToken)
            return session.save(
                DbCatalogProductOptionCreationSource(
                    productOptionToken = productOptionToken,
                    createdAt = createdAt,
                    source = source,
                    productOption = dbProductOption,
                ),
            )
        }
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductOptionCreationSourceEvent {
        return ProductOptionCreationSourceEvent(
            productOptionToken = productOptionToken,
            createdBy = createdBy,
            createdByUserToken = createdByUserToken,
            createdWith = createdWith,
            createdWithApiPartnerToken = createdWithApiPartnerToken,
            brandToken = productOption!!.brandToken,
        )
    }
}
