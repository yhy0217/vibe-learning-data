package com.faire.catalogs.inventory.persistence.entities

import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.DbProductOptionInventoryAvailableUnit
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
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
import org.hibernate.annotations.BatchSize
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Represents inventory counts used to calculate the number of units of a product option that are available to purchase.
 * Where [availableUnits] = [replicatedOnHandUnits] - [replicatedCommittedUnits].
 */
@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "product_option_available_inventory_units")
@LoggedEntity
class DbCatalogsProductOptionAvailableInventoryUnit :
    DbTimestampedEntity(),
    DbProductOptionInventoryAvailableUnit,
    SerializableForHibernateBugHHH7668,
    PublishableEntity<AvailableInventoryChangeEvent>,
    DbExposedEntity<PRODUCT_OPTION> {
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogsProductOptionAvailableInventoryUnit>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    // We have the more appropriately named `productOptionToken` but this enables session entity caches.
    @javax.persistence.Id
    @Column(name = "product_option_token", updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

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
    @BatchSize(size = 100)
    private var _locationInventory: MutableList<DbCatalogsProductOptionLocationAvailableInventoryUnit> =
        mutableListOf()

    internal fun attachLocationInventory(locationInventory: DbCatalogsProductOptionLocationAvailableInventoryUnit) {
        if (_locationInventory.none { it === locationInventory }) {
            _locationInventory.add(locationInventory)
        }
    }

    @Column(name = "replicated_on_hand_units")
    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.INVENTORY_UNITS)
    private var _replicatedOnHandUnits: InventoryQuantity = InventoryQuantity.Untracked

    /**
     * The on-hand quantity for the product option, rolled up from its location rows. [InventoryQuantity.Untracked]
     * if any location is untracked or there are no locations.
     *
     * @note This should not be negative, but may be negative if the item is oversold.
     */
    val replicatedOnHandUnits: InventoryQuantity
        get() = _replicatedOnHandUnits

    @Column(name = "replicated_committed_units")
    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.INVENTORY_UNITS)
    private var _replicatedCommittedUnits: InventoryQuantity.Quantity = Quantity.Zero
        set(value) {
            require(value.quantity >= 0) { "replicatedCommittedUnits cannot be negative on $productOptionToken" }
            field = value
        }

    /**
     * The committed quantity for the product option. That is any inventory allocated to a brand order that is not yet
     * fulfilled. This is rolled up from its location rows.
     */
    val replicatedCommittedUnits: InventoryQuantity.Quantity
        get() = _replicatedCommittedUnits

    /**
     * The quantity of the product option that is available for purchase.  This is exposed via
     * [ProductOptionAvailableInventoryFetcher] and/or published using [AvailableInventoryChangeEvent] for
     * other services.
     *
     * Calculated by the database to be [replicatedOnHandUnits] - [replicatedCommittedUnits].
     *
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
    @Suppress("UnusedPrivateProperty") // Used for Hibernate queries
    private var _availableUnits: InventoryQuantity = InventoryQuantity.Untracked

    override fun replicateInventoryComponents() {
        this._replicatedOnHandUnits = sumLocationOnHandUnits()
        this._replicatedCommittedUnits =
            _locationInventory.fold(Quantity.Zero) { total, units -> total + units.replicatedCommittedUnits }
    }

    /**
     * Applies one location's on-hand change without loading the other locations, except when that location goes from
     * untracked to tracked: only a scan can tell whether another location is still untracked.
     */
    internal fun applyLocationOnHandChange(previous: InventoryQuantity, current: InventoryQuantity) {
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

    internal fun applyLocationCommittedChange(previous: Quantity, current: Quantity) {
        this._replicatedCommittedUnits = _replicatedCommittedUnits + current - previous
    }

    private fun sumLocationOnHandUnits(): InventoryQuantity {
        val locationOnHandUnits = _locationInventory.map { it.replicatedOnHandUnits }
        return if (locationOnHandUnits.isEmpty() || locationOnHandUnits.any { it is InventoryQuantity.Untracked }) {
            InventoryQuantity.Untracked
        } else {
            locationOnHandUnits.filterIsInstance<Quantity>().fold(Quantity.Zero, Quantity::plus)
        }
    }

    override fun getEvent(wireAdapter: WireAdapter): AvailableInventoryChangeEvent {
        // The magic number that is the maximum version of all the rows in the monolith table at the time of
        // the data migration in April 2025.
        //
        // The query we ran to find this was:
        //   SELECT * FROM ANALYTICS.PRODUCTION.product_option_inventory_units ORDER BY version DESC limit 10;
        //
        // The result was 1319777 so we add some buffer to reduce the risk of monolith overshooting during the deploy.
        // This ensures that events are emitted with monotonically increasing so that downstream services
        // consume correctly.
        val versionToPublish = maxOf(version, 1500000)
        return AvailableInventoryChangeEvent(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            version = versionToPublish,
            availableQuantity = availableUnits,
            updatedAt = updatedAt,
        )
    }

    companion object {
        fun lockAllForUpdate(
            session: WriteSession,
            productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        ): List<DbCatalogsProductOptionAvailableInventoryUnit> {
            return ProductOptionAvailableInventoryUnitQueries.findByTokensForUpdate(
                session = session,
                tokens = productOptionTokens.sortedBy { it.id },
            )
        }

        fun findOrCreateForUpdate(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
        ): DbCatalogsProductOptionAvailableInventoryUnit {
            val existing =
                ProductOptionAvailableInventoryUnitQueries.findByTokenOrNullForUpdate(session, productOptionToken)
            if (existing != null) {
                return existing
            }

            return create(session, brandToken, productToken, productOptionToken)
        }

        private fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
        ): DbCatalogsProductOptionAvailableInventoryUnit {
            val availableInventory = DbCatalogsProductOptionAvailableInventoryUnit().apply {
                this.id = Id.generate()
                this.brandToken = brandToken
                this.productToken = productToken
                this.token = productOptionToken
                ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokens(
                    session = session,
                    productOptionTokens = listOf(productOptionToken),
                ).forEach { attachLocationInventory(it) }

                replicateInventoryComponents()
            }
            session.save(availableInventory)

            // We need to flush to avoid optimistic lock/stale object exceptions when locking the created/updated rows.
            session.flush()

            session.lockForUpdate(availableInventory)

            return availableInventory
        }
    }
}
