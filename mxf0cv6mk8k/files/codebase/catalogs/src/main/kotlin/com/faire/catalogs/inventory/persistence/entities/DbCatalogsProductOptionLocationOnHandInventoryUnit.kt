package com.faire.catalogs.inventory.persistence.entities

import com.faire.catalogs.inventory.api.DbEntityWithInventoryLocationToken
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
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
import com.faire.product.DbEntityWithProductOptionToken
import com.faire.product.DbEntityWithProductToken
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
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
@Table(name = "product_option_location_on_hand_inventory_units")
@LoggedEntity
@ProductChangeHistoryLoggedEntity
class DbCatalogsProductOptionLocationOnHandInventoryUnit internal constructor() :
    DbTimestampedEntity(),
    DbEntityWithProductToken,
    DbEntityWithProductOptionToken,
    DbEntityWithInventoryLocationToken,
    SerializableForHibernateBugHHH7668,
    PublishableEntity<LocationOnHandInventoryChangeEvent> {

    @javax.persistence.Id
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogsProductOptionLocationOnHandInventoryUnit>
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

    override val associatedProductToken: Token<PRODUCT>
        get() = productToken

    override val associatedProductOptionToken: Token<PRODUCT_OPTION>
        get() = productOptionToken

    override val associatedInventoryLocationToken: Token<INVENTORY_LOCATION>
        get() = inventoryLocationToken

    @Column(
        insertable = true,
        updatable = true,
        nullable = true,
    )
    @ProductChangeHistoryLoggedEntity.Field(ON_HAND_INVENTORY)
    var onHandUnits: InventoryQuantity = InventoryQuantity.Untracked
        set(value) {
            field = value
            availableInventory?.replicatedOnHandUnits = value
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
    private val _availableInventory: MutableList<DbCatalogsProductOptionLocationAvailableInventoryUnit> = mutableListOf()

    internal var availableInventory: DbCatalogsProductOptionLocationAvailableInventoryUnit?
        get() = _availableInventory.singleOrNull()
        set(value) {
            _availableInventory.clear()
            if (value != null) {
                _availableInventory.add(value)
            }
        }

    override fun getEvent(wireAdapter: WireAdapter): LocationOnHandInventoryChangeEvent {
        return LocationOnHandInventoryChangeEvent(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            inventoryLocationToken = inventoryLocationToken,
            version = version,
            onHandQuantity = onHandUnits,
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
        ): DbCatalogsProductOptionLocationOnHandInventoryUnit {
            return createAsChild(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                onHandUnits = onHandUnits,
            )
        }
    }

    companion object {
        internal fun createAsChild(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            inventoryLocationToken: Token<INVENTORY_LOCATION>,
            onHandUnits: InventoryQuantity = InventoryQuantity.Untracked,
        ): DbCatalogsProductOptionLocationOnHandInventoryUnit {
            val entity = DbCatalogsProductOptionLocationOnHandInventoryUnit().apply {
                this.id = Id.generate()
                this.brandToken = brandToken
                this.productToken = productToken
                this.productOptionToken = productOptionToken
                this.inventoryLocationToken = inventoryLocationToken
                this.onHandUnits = onHandUnits
            }
            session.save(entity)
            return entity
        }
    }
}
