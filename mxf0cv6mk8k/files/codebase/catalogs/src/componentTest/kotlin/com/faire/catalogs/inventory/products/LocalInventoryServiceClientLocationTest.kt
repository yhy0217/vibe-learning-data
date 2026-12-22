package com.faire.catalogs.inventory.products

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isIllegalArgumentException
import com.faire.api.isNotFound
import com.faire.api.isPreconditionFailed
import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.endpoint.InventoryLocationRequestValidator
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class LocalInventoryServiceClientLocationTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    @Inject
    private lateinit var inventoryLocationRequestValidator: InventoryLocationRequestValidator

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var brandLocationToken: Token<INVENTORY_LOCATION>
    private lateinit var faireLocationToken: Token<INVENTORY_LOCATION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().setName("Tea Drops").build()
        brandToken = brand.token
        val (createdProductToken, createdOptionToken) = createProduct()
        productToken = createdProductToken
        productOptionToken = createdOptionToken

        brandLocationToken = createLocation(brandToken, InventoryLocationManagedBy.BRAND)
        faireLocationToken = createLocation(brandToken, InventoryLocationManagedBy.FAIRE)

        resetAt("i_seed_brand", brandLocationToken, onHand = 10, committed = 1)
        resetAtFaireLocation("i_seed_faire", onHand = 20, committed = 2)
    }

    @Test
    fun `adjustInventoryUnits writes only to the requested location`() {
        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_adjust_faire",
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = Adjustment(-3),
                    committedAdjustment = Adjustment(+4),
                ),
            ),
            changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            inventoryLocationToken = faireLocationToken,
        )

        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 1)
        assertQuantitiesAt(faireLocationToken, onHand = 17, committed = 6)
    }

    @Test
    fun `adjustInventoryUnits without a location writes to the brand-managed location`() {
        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_adjust_default",
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = null,
                    committedAdjustment = Adjustment(+4),
                ),
            ),
        )

        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 5)
        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 2)
    }

    @Test
    fun `resetInventoryUnits writes only to the requested location`() {
        resetAtFaireLocation("i_reset_faire", onHand = 8, committed = 3)

        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 1)
        assertQuantitiesAt(faireLocationToken, onHand = 8, committed = 3)
    }

    @Test
    fun `resetInventoryUnits without a location writes to the brand-managed location`() {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_reset_default",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(4),
                    committedQuantity = null,
                ),
            ),
        )

        assertQuantitiesAt(brandLocationToken, onHand = 4, committed = 1)
        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 2)
    }

    @Test
    fun `a rejected FAIRE location write leaves every location unchanged`() {
        resetAt("i_seed_dual_write", brandLocationToken, onHand = 10, committed = 1)

        assertThatThrownBy {
            resetAt(
                idempotenceToken = "i_reset_blocked",
                inventoryLocationToken = faireLocationToken,
                onHand = 99,
                committed = 9,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
        }.isForbidden()

        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 1)
        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 2)
    }

    @Test
    fun `getLocationCommittedUnits returns the committed units at every location of each option`() {
        assertThat(localInventoryServiceClient.getLocationCommittedUnits(setOf(productOptionToken)))
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    brandLocationToken to mapOf(productOptionToken to InventoryQuantity.Quantity(1)),
                    faireLocationToken to mapOf(productOptionToken to InventoryQuantity.Quantity(2)),
                ),
            )
    }

    @Test
    fun `getLocationCommittedUnits omits options with no location committed row`() {
        val optionTokenWithoutRows = Token.generate<PRODUCT_OPTION>()

        assertThat(localInventoryServiceClient.getLocationCommittedUnits(setOf(optionTokenWithoutRows))).isEmpty()
    }

    @Test
    fun `getBrandLocationTokens returns only the BRAND-managed location of each option's brand`() {
        assertThat(localInventoryServiceClient.getBrandLocationTokens(setOf(productOptionToken)))
            .containsExactly(brandLocationToken)
    }

    @Test
    fun `getBrandLocationTokens throws for a product option that does not exist`() {
        assertThatThrownBy {
            localInventoryServiceClient.getBrandLocationTokens(setOf(productOptionToken, Token.generate()))
        }.isNotFound()
    }

    @Test
    fun `validator accepts a location that belongs to the product's brand`() {
        assertThatCode {
            inventoryLocationRequestValidator.requireLocationBelongsToProductBrand(productToken, faireLocationToken)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `validator reports a location that belongs to another brand as not found`() {
        val otherBrand = brandBuilderProvider.get().setName("Not Tea Drops").build()
        val otherBrandLocationToken = createLocation(otherBrand.token, InventoryLocationManagedBy.FAIRE)

        assertThatThrownBy {
            inventoryLocationRequestValidator.requireLocationBelongsToProductBrand(
                productToken,
                otherBrandLocationToken,
            )
        }.isNotFound()
    }

    @Test
    fun `validator reports a location that does not exist as not found`() {
        assertThatThrownBy {
            inventoryLocationRequestValidator.requireLocationBelongsToProductBrand(productToken, Token.generate())
        }.isNotFound()
    }

    @Test
    fun `adjustInventoryUnits moves committed units between locations in one call`() {
        moveCommittedFromFaireToBrand("i_move", quantity = 2)

        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 0)
        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 3)
    }

    @Test
    fun `a repeated idempotence token moves committed units once`() {
        moveCommittedFromFaireToBrand("i_move_twice", quantity = 1)

        moveCommittedFromFaireToBrand("i_move_twice", quantity = 1)

        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 1)
        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 2)
    }

    @Test
    fun `nothing moves when the second location written would go below zero committed`() {
        val locationTokensInWriteOrder = listOf(brandLocationToken, faireLocationToken).sortedBy { it.id }
        val firstWrittenLocationToken = locationTokensInWriteOrder.first()
        val secondWrittenLocationToken = locationTokensInWriteOrder.last()

        assertThatThrownBy {
            localInventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = "i_move_too_much",
                productToken = productToken,
                adjustments = listOf(
                    OptionAdjustment(
                        productOptionToken = productOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(+1),
                        inventoryLocationToken = firstWrittenLocationToken,
                    ),
                    OptionAdjustment(
                        productOptionToken = productOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(-3),
                        inventoryLocationToken = secondWrittenLocationToken,
                    ),
                ),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
            )
        }.isIllegalArgumentException()

        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 2)
        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 1)

        moveCommittedFromFaireToBrand("i_move_too_much", quantity = 2)
        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 0)
    }

    @Test
    fun `nothing moves when a FAIRE leg targets an option with no FAIRE row`() {
        val (otherProductToken, otherOptionToken) = createProduct()
        resetAt(
            idempotenceToken = "i_seed_other_product",
            inventoryLocationToken = brandLocationToken,
            onHand = 4,
            committed = 2,
            optionToken = otherOptionToken,
            productTokenOverride = otherProductToken,
        )

        assertThatThrownBy {
            localInventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = "i_move_missing_faire_row",
                productToken = otherProductToken,
                adjustments = listOf(
                    OptionAdjustment(
                        productOptionToken = otherOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(-1),
                        inventoryLocationToken = brandLocationToken,
                    ),
                    OptionAdjustment(
                        productOptionToken = otherOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(+1),
                        inventoryLocationToken = faireLocationToken,
                    ),
                ),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
            )
        }.isPreconditionFailed()
            .hasMessage(
                "Inventory location ${faireLocationToken.id} is managed by Faire and has no inventory for " +
                    "options [${otherOptionToken.id}]. Only an on-hand reset to a quantity can add them.",
            )

        assertQuantitiesAt(brandLocationToken, onHand = 4, committed = 2, optionToken = otherOptionToken)
    }

    @Test
    fun `a move with a change source the FAIRE guard does not allow is rejected`() {
        assertThatThrownBy {
            localInventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = "i_move_brand_source",
                productToken = productToken,
                adjustments = faireToBrandAdjustments(quantity = 2),
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
        }.isForbidden()

        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 2)
        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 1)
    }

    @Test
    fun `the same option and location may appear only once`() {
        assertThatThrownBy {
            localInventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = "i_move_duplicate",
                productToken = productToken,
                adjustments = listOf(
                    OptionAdjustment(
                        productOptionToken = productOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(-1),
                        inventoryLocationToken = faireLocationToken,
                    ),
                    OptionAdjustment(
                        productOptionToken = productOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(-1),
                        inventoryLocationToken = faireLocationToken,
                    ),
                ),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
            )
        }.isBadRequest(
            "Each product option and location pair may appear once, duplicated: " +
                "${productOptionToken.id}@${faireLocationToken.id}",
        )
    }

    @Test
    fun `a per-adjustment FAIRE location writes only the FAIRE row`() {
        resetAt("i_seed_faire_dual_write", brandLocationToken, onHand = 10, committed = 1)

        adjustCommittedAt("i_commit_faire_dual_write", faireLocationToken, quantity = 2)

        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 1)
        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 4)
    }

    @Test
    fun `a per-adjustment BRAND location writes only the BRAND row`() {
        resetAt("i_seed_brand_dual_write", brandLocationToken, onHand = 10, committed = 1)

        adjustCommittedAt("i_commit_brand_dual_write", brandLocationToken, quantity = 2)

        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 3)
        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 2)
    }

    @Test
    fun `a request-level location cannot be combined with per-adjustment locations`() {
        assertThatThrownBy {
            localInventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = "i_move_both_locations",
                productToken = productToken,
                adjustments = faireToBrandAdjustments(quantity = 2),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
                inventoryLocationToken = brandLocationToken,
            )
        }.isBadRequest("Set inventoryLocationToken on the request or on each adjustment, not both")
    }

    @Test
    fun `every adjustment must set a location once one does`() {
        assertThatThrownBy {
            localInventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = "i_move_mixed_locations",
                productToken = productToken,
                adjustments = listOf(
                    OptionAdjustment(
                        productOptionToken = productOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(-1),
                        inventoryLocationToken = faireLocationToken,
                    ),
                    OptionAdjustment(
                        productOptionToken = productOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(1),
                    ),
                ),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
            )
        }.isBadRequest("Every adjustment must set inventoryLocationToken when any adjustment sets one")
    }

    private fun moveCommittedFromFaireToBrand(idempotenceToken: String, quantity: Long) {
        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            adjustments = faireToBrandAdjustments(quantity),
            changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
        )
    }

    private fun adjustCommittedAt(
        idempotenceToken: String,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        quantity: Long,
    ) {
        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = null,
                    committedAdjustment = Adjustment(quantity),
                    inventoryLocationToken = inventoryLocationToken,
                ),
            ),
            changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
        )
    }

    private fun faireToBrandAdjustments(quantity: Long): List<OptionAdjustment> = listOf(
        OptionAdjustment(
            productOptionToken = productOptionToken,
            onHandAdjustment = null,
            committedAdjustment = Adjustment(-quantity),
            inventoryLocationToken = faireLocationToken,
        ),
        OptionAdjustment(
            productOptionToken = productOptionToken,
            onHandAdjustment = null,
            committedAdjustment = Adjustment(quantity),
            inventoryLocationToken = brandLocationToken,
        ),
    )

    private fun createProduct(): Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>> {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        return product.token!!.toToken<PRODUCT>() to product.options.first().token!!.toToken()
    }

    private fun createLocation(
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy,
    ): Token<INVENTORY_LOCATION> = transactor.callPrimary { session ->
        val existing = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(session, brandToken, managedBy)
        existing?.token ?: inventoryLocationFactory.create(
            session = session,
            brandToken = brandToken,
            brandShippingOriginToken = Token.generate(),
            displayName = managedBy.name,
            managedBy = managedBy,
        ).token
    }

    private fun resetAtFaireLocation(idempotenceToken: String, onHand: Long, committed: Long) {
        resetAt(
            idempotenceToken = idempotenceToken,
            inventoryLocationToken = faireLocationToken,
            onHand = onHand,
            committed = committed,
            changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
        )
    }

    private fun resetAt(
        idempotenceToken: String,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: Long,
        committed: Long,
        changeSource: ProductCreationSource? = null,
        optionToken: Token<PRODUCT_OPTION> = productOptionToken,
        productTokenOverride: Token<PRODUCT> = productToken,
    ) {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productTokenOverride,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = optionToken,
                    onHandQuantity = InventoryQuantity.Quantity(onHand),
                    committedQuantity = InventoryQuantity.Quantity(committed),
                ),
            ),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun assertQuantitiesAt(
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: Long,
        committed: Long,
        optionToken: Token<PRODUCT_OPTION> = productOptionToken,
    ) {
        val (onHandUnits, committedUnits) = transactor.callPrimaryReadOnly { session ->
            ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokensAndInventoryLocationToken(
                session = session,
                productOptionTokens = listOf(optionToken),
                inventoryLocationToken = inventoryLocationToken,
            ).single().let { it.replicatedOnHandUnits to it.replicatedCommittedUnits }
        }
        assertThat(onHandUnits).isQuantity(onHand)
        assertThat(committedUnits).isQuantity(committed)
    }
}
