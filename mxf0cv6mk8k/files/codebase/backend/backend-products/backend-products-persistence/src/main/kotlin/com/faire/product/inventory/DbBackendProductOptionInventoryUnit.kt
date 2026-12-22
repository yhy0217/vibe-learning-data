// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product.inventory

import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.DbProductOptionInventoryAvailableUnit
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

/**
 * Represents inventory counts used to calculate the number of units of a product option that are available to purchase.
 * Where [availableUnits] = [replicatedOnHandUnits] - [replicatedCommittedUnits], each rolled up from the
 * product option's [DbBackendProductOptionLocationAvailableInventoryUnit]s.
 */
@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "product_option_inventory_units")
@LoggedEntity
class DbBackendProductOptionInventoryUnit protected constructor() :
    DbTimestampedEntity(),
    SerializableForHibernateBugHHH7668,
    DbExposedEntity<PRODUCT_OPTION>,
    DbProductOptionInventoryAvailableUnit {
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbBackendProductOptionInventoryUnit>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    // We have the more appropriately named `productOptionToken` but this enables session entity caches.
    @javax.persistence.Id
    @Column(name = "product_option_token", updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    /** Brand token denormalized for events */
    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    val productOptionToken: Token<PRODUCT_OPTION>
        get() = token

    override val inventoryKey: OptionInventoryKey
        get() = OptionInventoryKey(productToken, productOptionToken)

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "product_option_token",
        insertable = false,
        updatable = false,
        nullable = true,
    )
    private var _locationInventory: MutableList<DbBackendProductOptionLocationAvailableInventoryUnit> = mutableListOf()

    internal fun attachLocationInventory(locationInventory: DbBackendProductOptionLocationAvailableInventoryUnit) {
        if (_locationInventory.none { it === locationInventory }) {
            _locationInventory.add(locationInventory)
        }
    }

    @Column(name = "replicated_in_stock_units")
    private var _replicatedOnHandUnits: InventoryQuantity = InventoryQuantity.Untracked

    /**
     * The in-stock quantity for the product option, rolled up from its location replicas.
     *
     * This may be negative if the item is oversold, or null/Untracked.
     */
    val replicatedOnHandUnits: InventoryQuantity
        get() = _replicatedOnHandUnits

    @Column(name = "reserved_units")
    private var _replicatedCommittedUnits: InventoryQuantity.Quantity = Quantity.Zero
        set(value) {
            require(value.quantity >= 0) { "replicatedCommittedUnits cannot be negative on $productOptionToken" }
            field = value
        }

    /**
     * The committed quantity for the product option, rolled up from its location replicas.
     */
    val replicatedCommittedUnits: InventoryQuantity.Quantity
        get() = _replicatedCommittedUnits

    /**
     * The quantity of the product option that is available for purchase.  This is exposed via
     * [ProductOptionAvailableInventoryFetcher] and/or published using [AvailableInventoryChangeEvent] for other services.
     *
     * Calculated by the database to be [replicatedOnHandUnits] - [replicatedCommittedUnits]. We choose to reimplement
     * this here as otherwise, we require calling `session.flush()` on any writes to cause Hibernate to recompute
     * this property.
     */
    val availableUnits: InventoryQuantity
        get() = when (val onHandUnits = replicatedOnHandUnits) {
            is InventoryQuantity.Untracked -> InventoryQuantity.Untracked
            is InventoryQuantity.Quantity -> onHandUnits - replicatedCommittedUnits
        }

    /**
     * References the stored generated column for [availableUnits] so that we can use it in Hibernate queries.
     */
    @Column(
        name = "available_units",
        insertable = false,
        updatable = false,
        nullable = true,
    )
    @Suppress("UnusedPrivateProperty") // Used for Hibernate queries
    private var _availableUnits: InventoryQuantity = InventoryQuantity.Untracked

    override fun replicateInventoryComponents() {
        this._replicatedOnHandUnits = sumLocationOnHandUnits()
        this._replicatedCommittedUnits =
            Quantity.get(_locationInventory.sumOf { it.replicatedCommittedUnits.quantity })
    }

    /**
     * Applies one location's on-hand change without loading the other locations, except when that location goes from
     * untracked to tracked: only a scan can tell whether another location is still untracked.
     */
    fun applyLocationOnHandChange(previous: InventoryQuantity, current: InventoryQuantity) {
        val total = _replicatedOnHandUnits
        this._replicatedOnHandUnits = when {
            // if any location is untracked, the rollup is untracked so no need to check further
            current is InventoryQuantity.Untracked -> InventoryQuantity.Untracked
            // if this location is moving from untracked to tracked, we need the full context in case the final result
            // now need to be tracked
            previous is InventoryQuantity.Untracked -> sumLocationOnHandUnits()
            // we know both old and new are Quantities.
            total is Quantity -> total + (current as Quantity) - (previous as Quantity)
            // if some other location is untracked, then we just keep untracked.
            else -> InventoryQuantity.Untracked
        }
    }

    fun applyLocationCommittedChange(previous: Quantity, current: Quantity) {
        this._replicatedCommittedUnits = _replicatedCommittedUnits + current - previous
    }

    private fun sumLocationOnHandUnits(): InventoryQuantity {
        val onHandUnits = _locationInventory.map { it.replicatedOnHandUnits }
        return if (onHandUnits.isEmpty() || onHandUnits.any { it is InventoryQuantity.Untracked }) {
            InventoryQuantity.Untracked
        } else {
            Quantity.get(onHandUnits.sumOf { it.getQuantityOrNull() ?: 0L })
        }
    }

    private constructor(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ) : this() {
        this.id = Id.generate()
        this.brandToken = brandToken
        this.productToken = productToken
        this.token = productOptionToken
    }

    companion object {
        fun findOrCreateForSynchronization(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
        ): DbBackendProductOptionInventoryUnit {
            val existing = ProductOptionInventoryUnitQueries.findByTokenOrNull(session, productOptionToken)
            if (existing != null) {
                return existing
            }

            // Read before saving: a pending insert of the new row's location collection would make this query
            // auto-flush the whole session, inserting entities that are still mid-sync.
            val locationInventory = ProductOptionLocationAvailableInventoryUnitQueries
                .listByProductOptionToken(session, productOptionToken)

            val combinedInventory = DbBackendProductOptionInventoryUnit(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
            session.save(combinedInventory)

            for (location in locationInventory) {
                combinedInventory.attachLocationInventory(location)
            }
            combinedInventory.replicateInventoryComponents()

            return combinedInventory
        }
    }
}
