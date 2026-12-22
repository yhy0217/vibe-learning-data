package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.settings.FakeSettings
import com.faire.settings.FulfilledByFaireSetting
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentInventorySyncApplierTest {
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val inventoryServiceClient = mockk<InventoryServiceClient>()
    private val inventorySyncPauseStore = mockk<FulfillmentInventorySyncPauseStore> {
        every { isPaused(any()) } returns false
    }
    private val transactor = mockk<Transactor>(relaxed = true)
    private val inventoryIdempotenceTokenComputer = mockk<InventoryIdempotenceTokenComputer>()
    private val settings = FakeSettings.create(
        definitions = setOf(FulfilledByFaireSetting, CatalogsInventorySetting),
    )

    private lateinit var applier: FulfillmentInventorySyncApplier

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val recordedQuantities = mutableListOf<List<InventoryServiceClient.OptionQuantity>>()
    private val recordedOperations = mutableListOf<String>()

    @BeforeEach
    fun setup() {
        recordedQuantities.clear()
        recordedOperations.clear()

        every {
            inventoryIdempotenceTokenComputer.computeIdempotenceToken(any(), any(), any(), any())
        } answers {
            val operation = firstArg<String>()
            recordedOperations.add(operation)
            operation
        }
        every {
            inventoryServiceClient.resetInventoryUnits(any(), any(), any(), any(), any())
        } answers {
            recordedQuantities.add(thirdArg())
        }
        every {
            catalogsServiceClient.updateProductOptionFulfillmentStrategies(any<UpdateProductOptionFulfillmentStrategiesRequest>())
        } returns Unit
        every { catalogsServiceClient.getProductOptionFulfillmentStrategies(any()) } returns
            GetProductOptionFulfillmentStrategiesResponse(
                fulfillmentStrategies = listOf(
                    ProductOptionFulfillmentStrategyEntry(
                        productOptionToken = optionToken.id,
                        fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                    ),
                ),
            )

        applier = FulfillmentInventorySyncApplier(
            optionStateFetcher = FulfillmentSyncOptionStateFetcher(catalogsServiceClient),
            decisionWriter = FulfillmentSyncDecisionWriter(catalogsServiceClient, inventoryServiceClient),
            multiLocationContextResolver = FulfillmentMultiLocationContextResolver(transactor),
            inFlightQuantityReader = mockk(relaxed = true),
            inventorySyncPauseStore = inventorySyncPauseStore,
            settings = settings,
        )
    }

    @Test
    fun `apply uses product unitMultiplier when unitMultiplierOverride is null`() {
        applyAndAssert(
            operation = FulfillmentInventorySyncOperation.INVENTORY_SYNC,
            vendorOnHandQuantity = 5L,
            unitMultiplierOverride = null,
            expectedOnHand = 30L,
        )
    }

    @Test
    fun `apply uses unitMultiplierOverride instead of product unitMultiplier when provided`() {
        applyAndAssert(
            operation = FulfillmentInventorySyncOperation.PREPACK_INVENTORY_SYNC,
            vendorOnHandQuantity = 12L,
            unitMultiplierOverride = 1L,
            expectedOnHand = 12L,
        )
    }

    @Test
    fun `apply writes nothing while the brand's inventory sync is paused`() {
        every { inventorySyncPauseStore.isPaused(brandToken) } returns true

        val writtenDecisions = applier.apply(
            brandToken = brandToken,
            inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
            operation = FulfillmentInventorySyncOperation.INVENTORY_SYNC,
            products = listOf(
                Product(
                    token = productToken.id,
                    brandToken = brandToken.id,
                    options = listOf(ProductOption(token = optionToken.id)),
                ),
            ),
            vendorQuantityByProduct = mapOf(
                productToken to listOf(
                    FulfillmentSyncVendorQuantity(optionToken = optionToken, vendorOnHandQuantity = 5L),
                ),
            ),
        )

        assertThat(writtenDecisions).isEmpty()
        assertThat(recordedQuantities).isEmpty()
        verify(exactly = 0) { catalogsServiceClient.getProductOptionFulfillmentStrategies(any()) }
        verify(exactly = 0) {
            catalogsServiceClient.updateProductOptionFulfillmentStrategies(any<UpdateProductOptionFulfillmentStrategiesRequest>())
        }
    }

    private fun applyAndAssert(
        operation: FulfillmentInventorySyncOperation,
        vendorOnHandQuantity: Long,
        unitMultiplierOverride: Long?,
        expectedOnHand: Long,
    ) {
        applier.apply(
            brandToken = brandToken,
            inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
            operation = operation,
            products = listOf(
                Product(
                    token = productToken.id,
                    brandToken = brandToken.id,
                    unitMultiplier = 6L,
                    options = listOf(ProductOption(token = optionToken.id)),
                ),
            ),
            vendorQuantityByProduct = mapOf(
                productToken to listOf(
                    FulfillmentSyncVendorQuantity(
                        optionToken = optionToken,
                        vendorOnHandQuantity = vendorOnHandQuantity,
                    ),
                ),
            ),
            unitMultiplierOverride = unitMultiplierOverride,
        )

        with(recordedQuantities.single().single()) {
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(expectedOnHand))
        }
        assertThat(recordedOperations).containsExactly(operation.id)
    }
}
