package com.faire.catalogs.persistence.entities

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Aggregated per-product inventory signals (e.g. low stock, selling fast) for Inventory Insights Alerts.
 * Populated by the signal computation service.
 */
@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "product_inventory_signals")
class DbCatalogProductInventorySignals :
    DbTimestampedEntity,
    DbExposedEntity<PRODUCT> {

    @get:Transient
    override val id: Id<DbCatalogProductInventorySignals>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(name = "product_token", updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "inventory_status", nullable = false)
    @Enumerated(EnumType.STRING)
    @RecomputeBrandProductSearchIndexOnUpdate(IndexUpdateRequest.UpdateScope.INVENTORY_SIGNALS)
    var inventoryStatus: ProductInventoryStatus = ProductInventoryStatus.UNKNOWN
        internal set

    @Column(name = "is_selling_fast", nullable = false)
    @RecomputeBrandProductSearchIndexOnUpdate(IndexUpdateRequest.UpdateScope.INVENTORY_SIGNALS)
    var isSellingFast: Boolean = false
        internal set

    fun updateInventorySignals(
        inventoryStatus: ProductInventoryStatus,
        isSellingFast: Boolean,
    ) {
        this.inventoryStatus = inventoryStatus
        this.isSellingFast = isSellingFast
    }

    private constructor(
        productToken: Token<PRODUCT>,
        inventoryStatus: ProductInventoryStatus = ProductInventoryStatus.UNKNOWN,
        isSellingFast: Boolean = false,
    ) : super() {
        this.token = productToken
        this.inventoryStatus = inventoryStatus
        this.isSellingFast = isSellingFast
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            inventoryStatus: ProductInventoryStatus = ProductInventoryStatus.UNKNOWN,
            isSellingFast: Boolean = false,
        ): DbCatalogProductInventorySignals {
            return session.save(
                DbCatalogProductInventorySignals(
                    productToken = productToken,
                    inventoryStatus = inventoryStatus,
                    isSellingFast = isSellingFast,
                ),
            )
        }
    }
}
