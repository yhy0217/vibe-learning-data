// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductOptionCreationSourceEvent
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Transient

/**
 * An Entity class to capture ProductOption creation source information
 */
@YawnEntity
@Entity(name = "product_option_creation_sources")
@Table(name = "product_option_creation_sources")
@Immutable
@TagProductArea(ProductArea.PRODUCTS)
class DbProductOptionCreationSource protected constructor() :
    DbTimestampedEntity(),
    DbEntity,
    DbReplicatedEntity<ProductOptionCreationSourceEvent> {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbProductOptionCreationSource>
        protected set

    // Required to implement PublishableEntity
    @Transient
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0L

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @Column(updatable = false)
    @Enumerated(value = EnumType.STRING)
    var createdBy: Product.CreatedBy? = null

    @Column(name = "created_by_user_token", updatable = false)
    var createdByUserToken: Token<USER>? = null

    @Column(updatable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var createdWith: Product.CreatedWith

    @Column(updatable = false)
    var createdWithApiPartnerToken: Token<API_PARTNER>? = null

    fun toProto(): ProductCreationSource {
        return ProductCreationSource(
            createdBy = createdBy,
            createdByUserToken = createdByUserToken,
            createdWith = createdWith,
            createdWithApiPartnerToken = createdWithApiPartnerToken,
        )
    }

    override fun sync(event: ProductOptionCreationSourceEvent) {
        productOptionToken = event.productOptionToken
        sourceVersion = event.version
        createdBy = event.createdBy
        createdByUserToken = event.createdByUserToken
        createdWith = event.createdWith
        createdWithApiPartnerToken = event.createdWithApiPartnerToken
    }

    override fun initialize(session: WriteSession, event: ProductOptionCreationSourceEvent) = Unit
}
