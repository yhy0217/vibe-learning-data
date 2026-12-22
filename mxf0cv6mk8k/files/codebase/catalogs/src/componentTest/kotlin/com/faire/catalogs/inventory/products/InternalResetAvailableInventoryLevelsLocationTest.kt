package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.endpoint.LocalInternalResetAvailableInventoryActionHelper
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest.OptionInventory
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_ON_HAND = 10L
private const val BRAND_COMMITTED = 1L
private const val FAIRE_ON_HAND = 20L
private const val FAIRE_COMMITTED = 2L

/**
 * Covers the shop-integration inventory sync entry point for a brand with both a BRAND-managed and a FAIRE-managed
 * inventory location: syncs must only ever change the BRAND-managed location.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InternalResetAvailableInventoryLevelsLocationTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var resetAvailableInventoryActionHelper: LocalInternalResetAvailableInventoryActionHelper

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var brandLocationToken: Token<INVENTORY_LOCATION>
    private lateinit var faireLocationToken: Token<INVENTORY_LOCATION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        productToken = product.token!!.toToken()
        productOptionToken = product.options.first().token!!.toToken()

        brandLocationToken = createLocation(InventoryLocationManagedBy.BRAND)
        faireLocationToken = createLocation(InventoryLocationManagedBy.FAIRE)

        resetAt(
            idempotenceToken = "i_seed_brand",
            inventoryLocationToken = brandLocationToken,
            onHand = BRAND_ON_HAND,
            committed = BRAND_COMMITTED,
            changeSource = null,
        )
        resetAt(
            idempotenceToken = "i_seed_faire",
            inventoryLocationToken = faireLocationToken,
            onHand = FAIRE_ON_HAND,
            committed = FAIRE_COMMITTED,
            changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
        )
    }

    @Test
    fun `shop integration sync resets available units at the BRAND location only`() {
        syncAvailable(Quantity(7))

        assertQuantitiesAt(brandLocationToken, onHand = Quantity(7 + BRAND_COMMITTED), committed = BRAND_COMMITTED)
        assertQuantitiesAt(faireLocationToken, onHand = Quantity(FAIRE_ON_HAND), committed = FAIRE_COMMITTED)
    }

    @Test
    fun `shop integration sync of untracked inventory leaves the FAIRE location tracked`() {
        syncAvailable(InventoryQuantity.Untracked)

        assertQuantitiesAt(brandLocationToken, onHand = InventoryQuantity.Untracked, committed = BRAND_COMMITTED)
        assertQuantitiesAt(faireLocationToken, onHand = Quantity(FAIRE_ON_HAND), committed = FAIRE_COMMITTED)
    }

    @Test
    fun `shop integration sync compares against the BRAND location when skipping redundant updates`() {
        val faireLocationAvailable = FAIRE_ON_HAND - FAIRE_COMMITTED
        syncAvailable(Quantity(faireLocationAvailable))

        assertQuantitiesAt(
            inventoryLocationToken = brandLocationToken,
            onHand = Quantity(faireLocationAvailable + BRAND_COMMITTED),
            committed = BRAND_COMMITTED,
        )
        assertQuantitiesAt(faireLocationToken, onHand = Quantity(FAIRE_ON_HAND), committed = FAIRE_COMMITTED)
    }

    private fun syncAvailable(availableQuantity: InventoryQuantity) {
        resetAvailableInventoryActionHelper.resetAvailableInventoryLevels(
            InternalResetAvailableInventoryLevelsRequest(
                brandToken = brand.token.id,
                inventoryUpdates = listOf(
                    OptionInventory(
                        productOptionToken = productOptionToken.id,
                        availableQuantity = availableQuantity.toProto(),
                    ),
                ),
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE.toProto(),
            ),
        )
    }

    private fun createLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> =
        transactor.callPrimary { session ->
            val existing = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(session, brand.token, managedBy)
            existing?.token ?: inventoryLocationFactory.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate(),
                displayName = managedBy.name,
                managedBy = managedBy,
            ).token
        }

    private fun resetAt(
        idempotenceToken: String,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: Long,
        committed: Long,
        changeSource: ProductCreationSource?,
    ) {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = Quantity(onHand),
                    committedQuantity = Quantity(committed),
                ),
            ),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun assertQuantitiesAt(
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: InventoryQuantity,
        committed: Long,
    ) {
        val location = transactor.callPrimaryReadOnly { session ->
            ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokensAndInventoryLocationToken(
                session = session,
                productOptionTokens = listOf(productOptionToken),
                inventoryLocationToken = inventoryLocationToken,
            ).single()
        }
        assertThat(location.replicatedOnHandUnits).isEqualTo(onHand)
        assertThat(location.replicatedCommittedUnits).isEqualTo(Quantity(committed))
    }
}
