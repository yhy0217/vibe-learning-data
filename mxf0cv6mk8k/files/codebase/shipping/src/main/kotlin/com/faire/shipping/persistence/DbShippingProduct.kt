package com.faire.shipping.persistence

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Entity(name = "shipping_products")
@Table(name = "products")
internal class DbShippingProduct internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT>,
    DbReplicatedEntity<ProductEvent> {

    @Transient
    override val id: Id<DbShippingProduct> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, unique = true, length = 32)
    override lateinit var token: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, length = 255)
    lateinit var name: String
        protected set

    @Column(nullable = true)
    var description: String? = null
        protected set

    @Column(nullable = false)
    var unitMultiplier: Long = 1
        protected set

    @Column(nullable = true, length = 4)
    @Enumerated(EnumType.STRING)
    var madeInCountry: Country? = null
        protected set

    @Column(nullable = false, length = 100)
    @Enumerated(EnumType.STRING)
    lateinit var lifecycleState: Product.LifecycleState
        protected set

    @Column(nullable = false)
    var allowSalesWhenOutOfStock: Boolean = false
        protected set

    override fun sync(event: ProductEvent) {
        token = event.token
        brandToken = event.brandToken
        name = event.name
        description = event.description
        unitMultiplier = event.unitMultiplier
        madeInCountry = event.madeInCountry
        lifecycleState = event.lifecycleState
        allowSalesWhenOutOfStock = event.allowSalesWhenOutOfStock
    }

    override fun initialize(session: WriteSession, event: ProductEvent) = Unit

    internal fun hasRelevantChanges(event: ProductEvent): Boolean {
        return name != event.name ||
            description != event.description ||
            unitMultiplier != event.unitMultiplier ||
            madeInCountry != event.madeInCountry ||
            lifecycleState != event.lifecycleState ||
            allowSalesWhenOutOfStock != event.allowSalesWhenOutOfStock
    }
}
