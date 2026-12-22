package com.faire.catalogs.persistence.fulfillment.entities

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentStrategyEvent
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

/**
 * This table captures the fulfillment strategy for a given product option.
 *
 * When inventory arrives in Faire's warehouse, the setting for that option will be switched to be fulfilled by Faire.
 * Other options will be fulfilled by the brand.
 *
 * If there is no row for a given product option, we treat it as fulfilled by brand.
 *
 * This should never be exposed to retailers, as the retailer experience is agnostic to fulfillment strategy. The retailer
 * experience hinges on whether or not the product falls under Faire Source, which is a separate calculation.
 */
@YawnEntity
@Entity
@Table(name = "product_option_fulfillment_strategy")
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbCatalogProductOptionFulfillmentStrategy :
    DbTimestampedEntity,
    PublishableEntity<ProductOptionFulfillmentStrategyEvent> {

    // Even though we use the product option token for joins, we keep an id so that the Entity Change Log (ECL) changes
    // can be tracked correctly (for historical reasons, ECL uses ids instead of tokens).
    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbCatalogProductOptionFulfillmentStrategy>
        protected set

    @javax.persistence.Id
    @Column(name = "product_option_token", nullable = false, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(name = "product_token", updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var productOption: DbCatalogProductOption? = null
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    var fulfillmentStrategy: ProductOptionFulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    fun updateFulfillmentStrategy(newStrategy: ProductOptionFulfillmentStrategy) {
        this.fulfillmentStrategy = newStrategy
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductOptionFulfillmentStrategyEvent {
        return ProductOptionFulfillmentStrategyEvent(
            productOptionToken = productOptionToken,
            version = version,
            fulfillmentStrategy = fulfillmentStrategy,
        )
    }

    private constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        fulfillmentStrategy: ProductOptionFulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
    ) : super() {
        this.id = Id.generate()
        this.productOptionToken = productOptionToken
        this.productToken = productToken
        this.fulfillmentStrategy = fulfillmentStrategy
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            productToken: Token<PRODUCT>,
            fulfillmentStrategy: ProductOptionFulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
        ): DbCatalogProductOptionFulfillmentStrategy {
            return session.save(
                DbCatalogProductOptionFulfillmentStrategy(
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    fulfillmentStrategy = fulfillmentStrategy,
                ),
            )
        }
    }
}
