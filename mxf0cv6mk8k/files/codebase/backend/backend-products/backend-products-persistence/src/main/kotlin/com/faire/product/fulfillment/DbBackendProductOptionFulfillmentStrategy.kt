// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product.fulfillment

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentStrategyEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * This table captures the fulfillment strategy for a given product option.
 *
 * This is a replicated entity from catalogs. When inventory arrives in Faire's warehouse,
 * the setting for that option will be switched to be fulfilled by Faire.
 * Other options will be fulfilled by the brand.
 *
 * If there is no row for a given product option, we treat it as fulfilled by brand.
 */
@YawnEntity
@Entity
@Table(name = "product_option_fulfillment_strategy")
class DbBackendProductOptionFulfillmentStrategy :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductOptionFulfillmentStrategyEvent> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBackendProductOptionFulfillmentStrategy>
        protected set

    @javax.persistence.Id
    @Column(name = "product_option_token", nullable = false, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    var fulfillmentStrategy: ProductOptionFulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "source_version", nullable = false)
    override var sourceVersion: Long = 0

    override fun initialize(session: WriteSession, event: ProductOptionFulfillmentStrategyEvent) {
        this.id = Id.generate()
        this.productOptionToken = event.productOptionToken
    }

    override fun sync(event: ProductOptionFulfillmentStrategyEvent) {
        this.fulfillmentStrategy = event.fulfillmentStrategy
        this.sourceVersion = event.version
    }

    override fun parentEntities(): List<DbEntity> = listOf()
}
