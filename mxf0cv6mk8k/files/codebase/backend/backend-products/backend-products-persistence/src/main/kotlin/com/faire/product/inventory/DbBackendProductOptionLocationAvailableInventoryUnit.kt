// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Represents inventory counts used to calculate the number of units of a product option that are available to purchase
 * at a specific inventory location.
 * Where [availableUnits] = [replicatedOnHandUnits] - [replicatedCommittedUnits].
 */
@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "product_option_location_available_inventory_units")
@LoggedEntity
class DbBackendProductOptionLocationAvailableInventoryUnit protected constructor() :
    DbTimestampedEntity(),
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbBackendProductOptionLocationAvailableInventoryUnit>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    /** Brand token denormalized from catalogs */
    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(name = "product_option_token", updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(name = "inventory_location_token", updatable = false, nullable = false)
    lateinit var inventoryLocationToken: Token<INVENTORY_LOCATION>
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumns(
        JoinColumn(
            name = "product_option_token",
            referencedColumnName = "product_option_token",
            insertable = false,
            updatable = false,
            nullable = true,
        ),
        JoinColumn(
            name = "inventory_location_token",
            referencedColumnName = "inventory_location_token",
            insertable = false,
            updatable = false,
            nullable = true,
        ),
    )
    // this is actually @OneToOne but this avoids an N+1 by using LAZY
    private var _onHandInventory: MutableList<DbBackendProductOptionLocationOnHandInventoryUnit> = mutableListOf()

    internal var onHandInventory: DbBackendProductOptionLocationOnHandInventoryUnit
        get() = _onHandInventory.single()
        set(value) {
            _onHandInventory.clear()
            _onHandInventory.add(value)
        }

    @Column(name = "replicated_on_hand_units")
    private var _replicatedOnHandUnits: InventoryQuantity = InventoryQuantity.Untracked

    /**
     * The in-stock quantity for the product option at this location, replicated from the inventory (catalogs) service.
     *
     * This may be negative if the item is oversold, or null/Untracked.
     */
    var replicatedOnHandUnits: InventoryQuantity
        get() = _replicatedOnHandUnits
        set(value) {
            val previous = _replicatedOnHandUnits
            _replicatedOnHandUnits = value
            combinedInventory?.applyLocationOnHandChange(previous = previous, current = value)
        }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumns(
        JoinColumn(
            name = "product_option_token",
            referencedColumnName = "product_option_token",
            insertable = false,
            updatable = false,
            nullable = true,
        ),
        JoinColumn(
            name = "inventory_location_token",
            referencedColumnName = "inventory_location_token",
            insertable = false,
            updatable = false,
            nullable = true,
        ),
    )
    // Fake OneToMany, actually @OneToOne but avoiding N+1 issue
    private var _committedInventory: MutableList<DbBackendProductOptionLocationCommittedInventoryUnit> = mutableListOf()

    internal var committedInventory: DbBackendProductOptionLocationCommittedInventoryUnit
        get() = _committedInventory.single()
        set(value) {
            _committedInventory.clear()
            _committedInventory.add(value)
        }

    @Column(name = "replicated_committed_units")
    private var _replicatedCommittedUnits: InventoryQuantity.Quantity = Quantity.Zero
        set(value) {
            require(value.quantity >= 0) {
                "replicatedCommittedUnits cannot be negative on $productOptionToken at $inventoryLocationToken"
            }
            field = value
        }

    /**
     * The committed quantity for the product option at this location. That is any inventory allocated to a brand order
     * that is not yet fulfilled. This is replicated from the inventory (catalogs) service.
     */
    var replicatedCommittedUnits: InventoryQuantity.Quantity
        get() = _replicatedCommittedUnits
        set(value) {
            val previous = _replicatedCommittedUnits
            _replicatedCommittedUnits = value
            combinedInventory?.applyLocationCommittedChange(previous = previous, current = value)
        }

    /**
     * The quantity of the product option at this location that is available for purchase.
     *
     * Calculated by the database to be [replicatedOnHandUnits] - [replicatedCommittedUnits]. We choose to reimplement
     * this here as otherwise, we require calling `session.flush()` on any writes to cause Hibernate to recompute
     * this property.
     */
    @get:Transient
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
    private var _availableUnits: InventoryQuantity = InventoryQuantity.Untracked

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", insertable = false, updatable = false)
    internal var combinedInventory: DbBackendProductOptionInventoryUnit? = null

    fun replicateInventoryComponents() {
        replicatedOnHandUnits = onHandInventory.onHandUnits
        replicatedCommittedUnits = committedInventory.committedUnits
    }

    private constructor(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHandInventory: DbBackendProductOptionLocationOnHandInventoryUnit,
        committedInventory: DbBackendProductOptionLocationCommittedInventoryUnit,
    ) : this() {
        this.id = Id.generate()
        this.brandToken = brandToken
        this.productToken = productToken
        this.productOptionToken = productOptionToken
        this.inventoryLocationToken = inventoryLocationToken
        this.onHandInventory = onHandInventory
        this.committedInventory = committedInventory
        replicateInventoryComponents()
    }

    companion object {
        fun findOrCreateForSynchronization(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            inventoryLocationToken: Token<INVENTORY_LOCATION>,
            knownOnHandInventory: DbBackendProductOptionLocationOnHandInventoryUnit?,
            knownCommittedInventory: DbBackendProductOptionLocationCommittedInventoryUnit?,
        ): DbBackendProductOptionLocationAvailableInventoryUnit {
            val existing = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )
            if (existing != null) {
                return existing
            }

            val combinedInventory = DbBackendProductOptionInventoryUnit.findOrCreateForSynchronization(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )

            // because these synchronize via separate events, we can have cases where we have created one but not both
            val onHandInventory = knownOnHandInventory
                ?: ProductOptionLocationOnHandInventoryUnitQueries
                    .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                        session = session,
                        productOptionToken = productOptionToken,
                        inventoryLocationToken = inventoryLocationToken,
                    )
                ?: DbBackendProductOptionLocationOnHandInventoryUnit.createAsChild(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )

            val committedInventory = knownCommittedInventory
                ?: ProductOptionLocationCommittedInventoryUnitQueries
                    .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                        session = session,
                        productOptionToken = productOptionToken,
                        inventoryLocationToken = inventoryLocationToken,
                    )
                ?: DbBackendProductOptionLocationCommittedInventoryUnit.createAsChild(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )

            val availableInventory = DbBackendProductOptionLocationAvailableInventoryUnit(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                onHandInventory = onHandInventory,
                committedInventory = committedInventory,
            )
            session.save(availableInventory)

            onHandInventory.availableInventory = availableInventory
            committedInventory.availableInventory = availableInventory
            availableInventory.combinedInventory = combinedInventory
            combinedInventory.attachLocationInventory(availableInventory)
            combinedInventory.replicateInventoryComponents()

            return availableInventory
        }
    }
}
