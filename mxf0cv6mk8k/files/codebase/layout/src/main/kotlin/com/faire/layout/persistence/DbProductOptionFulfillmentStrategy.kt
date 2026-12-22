package com.faire.layout.persistence

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentStrategyEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_option_fulfillment_strategy")
internal class DbProductOptionFulfillmentStrategy : DbReplicatedEntity<ProductOptionFulfillmentStrategyEvent> {
    @Transient
    override val id: Id<DbProductOptionFulfillmentStrategy> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "fulfillment_strategy", nullable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var fulfillmentStrategy: ProductOptionFulfillmentStrategy
        protected set

    override fun sync(event: ProductOptionFulfillmentStrategyEvent) {
        fulfillmentStrategy = event.fulfillmentStrategy
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductOptionFulfillmentStrategyEvent) {
        productOptionToken = event.productOptionToken
    }
}
