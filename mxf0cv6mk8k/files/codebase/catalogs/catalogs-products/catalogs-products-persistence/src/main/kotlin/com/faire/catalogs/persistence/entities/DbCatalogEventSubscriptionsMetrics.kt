package com.faire.catalogs.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Entity that stores metrics related to events subscriptions for catalog product options.
 *
 * This class tracks various metrics for product options, including:
 * - Number of back-in-stock retailer requests for a product option
 *
 * backInStockSubscriptionsCount: materialize subscriptions count to improve sort performance
 * on brand portal -> products -> inventory
 */
@YawnEntity
@Entity
@Table(name = "catalog_event_subscriptions_metrics")
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@LoggedEntity
class DbCatalogEventSubscriptionsMetrics internal constructor() :
    DbTimestampedEntity() {
    @Transient
    override var id: Id<DbCatalogEventSubscriptionsMetrics> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @javax.persistence.Id
    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(insertable = true, nullable = false)
    var backInStockSubscriptionsCount: Long = 0L

    constructor(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        backInStockSubscriptionsCount: Long = 0L,
    ) : this() {
        this.productOptionToken = productOptionToken
        this.brandToken = brandToken
        this.backInStockSubscriptionsCount = backInStockSubscriptionsCount
    }
}
