package com.faire.catalogs.inventory.actions

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.endpoint.AdjustInventoryUnitsAction
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventories
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.proto.data.InventoryAdjustment
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class AdjustInventoryUnitsActionTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var adjustInventoryUnitsAction: AdjustInventoryUnitsAction

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    private lateinit var brandUser: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var product: Product
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var productOption: ProductOption

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        product = testScenario.product
        productOption = product.options.first()

        brandToken = testScenario.brand.token
        productToken = product.token!!.toToken()
        productOptionToken = productOption.token!!.toToken()

        brandUser.updateOnHandInventories(mapOf(productOptionToken.id to 10L))

        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(0L)
            assertThat(quantities.onHand).isQuantity(+10)
        }
    }

    @Test
    fun `verify input verification for RPC call`() {
        val completeRequest = AdjustInventoryUnitsRequest(
            idempotenceToken = "i_000",
            productToken = productToken.id,
            adjustments = mapOf(
                productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                    committed = InventoryAdjustment.Adjustment(+10),
                    onHand = InventoryAdjustment.Adjustment(+10),
                ),
            ),
        )

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(idempotenceToken = null),
            )
        }.isBadRequest("idempotenceToken")

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(idempotenceToken = ""),
            )
        }.isBadRequest("idempotenceToken")

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(productToken = null),
            )
        }.isBadRequest("productToken")

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(productToken = ""),
            )
        }.isBadRequest("productToken")

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(productToken = "po_nope"),
            )
        }.isBadRequest("po_nope is not a valid PRODUCT token")

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(adjustments = completeRequest.adjustments.mapKeys { "" }),
            )
        }.isBadRequest("productOption")
        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(adjustments = completeRequest.adjustments.mapKeys { "p_invalid" }),
            )
        }.isBadRequest("p_invalid is not a valid PRODUCT_OPTION token")

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(
                    adjustments = completeRequest.adjustments.mapValues {
                        AdjustInventoryUnitsRequest.Adjustment(committed = null, onHand = null)
                    },
                ),
            )
        }.isBadRequest("Must specify at least onHand or committed for $productOptionToken")

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(
                    adjustments = mapOf(
                        productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                            committed = InventoryAdjustment.Adjustment(+1),
                            locationAdjustments = listOf(
                                AdjustInventoryUnitsRequest.LocationAdjustment(
                                    inventoryLocationToken = Token.generate<INVENTORY_LOCATION>().id,
                                    committed = InventoryAdjustment.Adjustment(+1),
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest("Set onHand and committed, or locationAdjustments, not both for ${productOptionToken.id}")

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(adjustments = locatedAdjustment(inventoryLocationToken = null)),
            )
        }.isBadRequest("inventoryLocationToken")

        val unknownLocationToken = Token.generate<INVENTORY_LOCATION>()
        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = completeRequest.copy(adjustments = locatedAdjustment(unknownLocationToken.id)),
            )
        }.isNotFound("Inventory location ${unknownLocationToken.id} not found for brand ${brandToken.id}")
    }

    @Test
    fun `RPC can adjust inventory for a product`() {
        // verify initial state
        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(0L)
            assertThat(quantities.onHand).isQuantity(+10)
        }

        adjustInventoryUnitsAction.AdjustInventoryUnits(
            request = AdjustInventoryUnitsRequest(
                idempotenceToken = "i_000",
                productToken = productToken.id,
                adjustments = mapOf(
                    productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                        committed = InventoryAdjustment.Adjustment(+10),
                        onHand = InventoryAdjustment.Adjustment(+10),
                    ),
                ),
            ),
        )

        // verify adjustments
        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(+10)
            assertThat(quantities.onHand).isQuantity(+20)
        }
    }

    @Test
    fun `RPC moves committed units between two locations in one entry`() {
        val brandLocationToken = createLocation(brandToken, InventoryLocationManagedBy.BRAND)
        val faireLocationToken = createLocation(brandToken, InventoryLocationManagedBy.FAIRE)
        resetAt(brandLocationToken, onHand = 10, committed = 1)
        resetAt(faireLocationToken, onHand = 20, committed = 5)

        adjustInventoryUnitsAction.AdjustInventoryUnits(
            request = AdjustInventoryUnitsRequest(
                idempotenceToken = "i_move",
                productToken = productToken.id,
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE.toProto(),
                adjustments = mapOf(
                    productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                        locationAdjustments = listOf(
                            AdjustInventoryUnitsRequest.LocationAdjustment(
                                inventoryLocationToken = faireLocationToken.id,
                                committed = InventoryAdjustment.Adjustment(-2),
                            ),
                            AdjustInventoryUnitsRequest.LocationAdjustment(
                                inventoryLocationToken = brandLocationToken.id,
                                committed = InventoryAdjustment.Adjustment(+2),
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertQuantitiesAt(faireLocationToken, onHand = 20, committed = 3)
        assertQuantitiesAt(brandLocationToken, onHand = 10, committed = 3)
    }

    @Test
    fun `RPC rejects a location that belongs to another brand`() {
        val otherBrandLocationToken = createLocation(Token.generate(), InventoryLocationManagedBy.FAIRE)

        assertThatThrownBy {
            adjustInventoryUnitsAction.AdjustInventoryUnits(
                request = AdjustInventoryUnitsRequest(
                    idempotenceToken = "i_other_brand",
                    productToken = productToken.id,
                    adjustments = locatedAdjustment(otherBrandLocationToken.id),
                ),
            )
        }.isNotFound("Inventory location ${otherBrandLocationToken.id} not found for brand ${brandToken.id}")
    }

    private fun createLocation(
        locationBrandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy,
    ): Token<INVENTORY_LOCATION> = transactor.callPrimary { session ->
        InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(session, locationBrandToken, managedBy)?.token
            ?: inventoryLocationFactory.create(
                session = session,
                brandToken = locationBrandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = managedBy.name,
                managedBy = managedBy,
            ).token
    }

    private fun resetAt(inventoryLocationToken: Token<INVENTORY_LOCATION>, onHand: Long, committed: Long) {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_seed_${inventoryLocationToken.id}",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(onHand),
                    committedQuantity = InventoryQuantity.Quantity(committed),
                ),
            ),
            changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun assertQuantitiesAt(inventoryLocationToken: Token<INVENTORY_LOCATION>, onHand: Long, committed: Long) {
        val (onHandUnits, committedUnits) = transactor.callPrimaryReadOnly { session ->
            ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokensAndInventoryLocationToken(
                session = session,
                productOptionTokens = listOf(productOptionToken),
                inventoryLocationToken = inventoryLocationToken,
            ).single().let { it.replicatedOnHandUnits to it.replicatedCommittedUnits }
        }
        assertThat(onHandUnits).isQuantity(onHand)
        assertThat(committedUnits).isQuantity(committed)
    }

    private fun locatedAdjustment(inventoryLocationToken: String?): Map<String, AdjustInventoryUnitsRequest.Adjustment> =
        mapOf(
            productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                locationAdjustments = listOf(
                    AdjustInventoryUnitsRequest.LocationAdjustment(
                        inventoryLocationToken = inventoryLocationToken,
                        committed = InventoryAdjustment.Adjustment(+1),
                    ),
                ),
            ),
        )

    private fun withInventory(block: (quantities: OptionInventoryQuantities) -> Unit) {
        val quantities = transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, setOf(productOptionToken))
                .getValue(productOptionToken)
        }
        block(quantities)
    }
}
