package com.faire.catalogs.persistence.entities

import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Persisted inventory insight signals for a product option (computed elsewhere).
 *
 * [inventoryStatus] and [isSellingFast] are written by the signal computation service.
 */
@YawnEntity
@Entity
@Table(name = "product_option_inventory_signals")
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@LoggedEntity
class DbCatalogProductOptionInventorySignals internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_OPTION> {

    @Transient
    override var id: Id<DbCatalogProductOptionInventorySignals> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @javax.persistence.Id
    @Column(name = "product_option_token", updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Column(name = "inventory_status", nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var inventoryStatus: ProductOptionInventoryStatus
        internal set

    @Column(name = "is_selling_fast", nullable = false)
    var isSellingFast: Boolean = false
        internal set

    constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryStatus: ProductOptionInventoryStatus,
        isSellingFast: Boolean,
    ) : this() {
        this.token = productOptionToken
        this.inventoryStatus = inventoryStatus
        this.isSellingFast = isSellingFast
    }
}
