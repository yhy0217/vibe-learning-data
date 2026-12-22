package com.faire.catalogs.inventory.persistence.entities

import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationCommittedInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.catalogs.products.inventory.LocationAvailableInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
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
import jakarta.inject.Inject
import jakarta.inject.Singleton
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

@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "product_option_location_available_inventory_units")
@LoggedEntity
class DbCatalogsProductOptionLocationAvailableInventoryUnit :
    DbTimestampedEntity,
    SerializableForHibernateBugHHH7668,
    PublishableEntity<LocationAvailableInventoryChangeEvent> {

    internal constructor(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ) : super() {
        id = Id.generate()
        this.brandToken = brandToken
        this.productToken = productToken
        this.productOptionToken = productOptionToken
        this.inventoryLocationToken = inventoryLocationToken
    }

    @javax.persistence.Id
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogsProductOptionLocationAvailableInventoryUnit>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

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
    private var _onHandInventory: MutableList<DbCatalogsProductOptionLocationOnHandInventoryUnit> = mutableListOf()

    internal var onHandInventory: DbCatalogsProductOptionLocationOnHandInventoryUnit
        get() = _onHandInventory.single()
        set(value) {
            _onHandInventory.clear()
            _onHandInventory.add(value)
        }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", insertable = false, updatable = false)
    internal var combinedInventory: DbCatalogsProductOptionAvailableInventoryUnit? = null

    @Column(name = "replicated_on_hand_units")
    private var _replicatedOnHandUnits: InventoryQuantity = InventoryQuantity.Untracked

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
    private var _committedInventory: MutableList<DbCatalogsProductOptionLocationCommittedInventoryUnit> = mutableListOf()

    internal var committedInventory: DbCatalogsProductOptionLocationCommittedInventoryUnit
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

    var replicatedCommittedUnits: InventoryQuantity.Quantity
        get() = _replicatedCommittedUnits
        set(value) {
            val previous = _replicatedCommittedUnits
            _replicatedCommittedUnits = value
            combinedInventory?.applyLocationCommittedChange(previous = previous, current = value)
        }

    /**
     * @note We choose to reimplement this here as otherwise, we require calling `session.flush()` on any
     * writes to cause Hibernate to re-read this property.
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

    fun replicateInventoryComponents() {
        replicatedOnHandUnits = onHandInventory.onHandUnits
        replicatedCommittedUnits = committedInventory.committedUnits
    }

    override fun getEvent(wireAdapter: WireAdapter): LocationAvailableInventoryChangeEvent {
        return LocationAvailableInventoryChangeEvent(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            inventoryLocationToken = inventoryLocationToken,
            version = version,
            availableQuantity = availableUnits,
            updatedAt = updatedAt,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            inventoryLocationToken: Token<INVENTORY_LOCATION>,
            onHandUnits: InventoryQuantity = InventoryQuantity.Untracked,
            committedUnits: Quantity = Quantity.Zero,
        ): DbCatalogsProductOptionLocationAvailableInventoryUnit {
            val combinedInventory = findOrCreateCombinedInventory(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
            val availableInventory = DbCatalogsProductOptionLocationAvailableInventoryUnit(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
            attachRequiredComponents(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                availableInventory = availableInventory,
                onHandUnits = onHandUnits,
                committedUnits = committedUnits,
            )
            session.save(availableInventory)
            availableInventory.replicateInventoryComponents()
            attachCombinedInventory(availableInventory, combinedInventory)
            combinedInventory.replicateInventoryComponents()

            session.flush()
            session.lockForUpdate(availableInventory)

            return availableInventory
        }

        internal fun attachMissingRows(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            inventoryLocationToken: Token<INVENTORY_LOCATION>,
            availableInventory: DbCatalogsProductOptionLocationAvailableInventoryUnit,
        ) {
            attachRequiredComponents(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                availableInventory = availableInventory,
            )
            findOrCreateCombinedInventory(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
        }

        private fun findOrCreateCombinedInventory(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
        ): DbCatalogsProductOptionAvailableInventoryUnit {
            return DbCatalogsProductOptionAvailableInventoryUnit.findOrCreateForUpdate(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
        }

        private fun attachCombinedInventory(
            availableInventory: DbCatalogsProductOptionLocationAvailableInventoryUnit,
            combinedInventory: DbCatalogsProductOptionAvailableInventoryUnit,
        ) {
            availableInventory.combinedInventory = combinedInventory
            combinedInventory.attachLocationInventory(availableInventory)
        }

        private fun attachRequiredComponents(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            inventoryLocationToken: Token<INVENTORY_LOCATION>,
            availableInventory: DbCatalogsProductOptionLocationAvailableInventoryUnit,
            onHandUnits: InventoryQuantity = InventoryQuantity.Untracked,
            committedUnits: Quantity = Quantity.Zero,
        ) {
            val onHandInventory = findOrCreateOnHandComponent(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                onHandUnits = onHandUnits,
            )
            val committedInventory = findOrCreateCommittedComponent(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                committedUnits = committedUnits,
            )
            if (availableInventory._onHandInventory.singleOrNull() !== onHandInventory) {
                availableInventory.onHandInventory = onHandInventory
            }
            if (availableInventory._committedInventory.singleOrNull() !== committedInventory) {
                availableInventory.committedInventory = committedInventory
            }
            if (onHandInventory.availableInventory !== availableInventory) {
                onHandInventory.availableInventory = availableInventory
            }
            if (committedInventory.availableInventory !== availableInventory) {
                committedInventory.availableInventory = availableInventory
            }
        }

        private fun findOrCreateOnHandComponent(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            inventoryLocationToken: Token<INVENTORY_LOCATION>,
            onHandUnits: InventoryQuantity,
        ): DbCatalogsProductOptionLocationOnHandInventoryUnit {
            return ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )
                ?: DbCatalogsProductOptionLocationOnHandInventoryUnit.createAsChild(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                    onHandUnits = onHandUnits,
                )
        }

        private fun findOrCreateCommittedComponent(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            inventoryLocationToken: Token<INVENTORY_LOCATION>,
            committedUnits: Quantity,
        ): DbCatalogsProductOptionLocationCommittedInventoryUnit {
            return ProductOptionLocationCommittedInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )
                ?: DbCatalogsProductOptionLocationCommittedInventoryUnit.createAsChild(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                    committedUnits = committedUnits,
                )
        }
    }
}
