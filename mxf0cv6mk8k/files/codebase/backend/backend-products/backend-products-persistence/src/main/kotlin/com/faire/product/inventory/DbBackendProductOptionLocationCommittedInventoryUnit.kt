package com.faire.product.inventory

import com.faire.catalogs.products.inventory.LocationCommittedInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "product_option_location_committed_inventory_units")
@LoggedEntity
class DbBackendProductOptionLocationCommittedInventoryUnit protected constructor() :
    DbTimestampedEntity(),
    SerializableForHibernateBugHHH7668,
    DbReplicatedEntity<LocationCommittedInventoryChangeEvent> {

    @javax.persistence.Id
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbBackendProductOptionLocationCommittedInventoryUnit>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0L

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

    @Column(nullable = false)
    var committedUnits: InventoryQuantity.Quantity = InventoryQuantity.Quantity.Zero
        set(value) {
            require(value.quantity >= 0) {
                "committedUnits cannot be negative on $productOptionToken at $inventoryLocationToken"
            }
            field = value
            availableInventory?.replicatedCommittedUnits = value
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
    private val _availableInventory: MutableList<DbBackendProductOptionLocationAvailableInventoryUnit> = mutableListOf()

    internal var availableInventory: DbBackendProductOptionLocationAvailableInventoryUnit?
        get() = _availableInventory.singleOrNull()
        set(value) {
            _availableInventory.clear()
            if (value != null) {
                _availableInventory.add(value)
            }
        }

    override fun sync(event: LocationCommittedInventoryChangeEvent) {
        this.brandToken = event.brandToken
        this.productToken = event.productToken
        this.productOptionToken = event.productOptionToken
        this.inventoryLocationToken = event.inventoryLocationToken
        this.committedUnits = event.committedQuantity
    }

    override fun syncChildEntities(session: WriteSession, event: LocationCommittedInventoryChangeEvent) {
        if (availableInventory == null) {
            val available = DbBackendProductOptionLocationAvailableInventoryUnit.findOrCreateForSynchronization(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                knownOnHandInventory = null,
                knownCommittedInventory = this,
            )
            availableInventory = available
            available.replicateInventoryComponents()
        }
    }

    override fun initialize(session: WriteSession, event: LocationCommittedInventoryChangeEvent) {
        this.id = Id.generate()
    }

    companion object {
        internal fun createAsChild(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            inventoryLocationToken: Token<INVENTORY_LOCATION>,
        ): DbBackendProductOptionLocationCommittedInventoryUnit {
            val entity = DbBackendProductOptionLocationCommittedInventoryUnit().apply {
                this.id = Id.generate()
                this.brandToken = brandToken
                this.productToken = productToken
                this.productOptionToken = productOptionToken
                this.inventoryLocationToken = inventoryLocationToken
                this.committedUnits = InventoryQuantity.Quantity.Zero
            }
            return session.save(entity)
        }
    }
}
