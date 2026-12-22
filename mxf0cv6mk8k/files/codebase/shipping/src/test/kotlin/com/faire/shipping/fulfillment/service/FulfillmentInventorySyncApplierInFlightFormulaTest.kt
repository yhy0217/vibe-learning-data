package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.settings.FakeSettings
import com.faire.settings.FulfillmentSetting
import com.faire.settings.FulfillmentSetting.ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentInventorySyncApplierInFlightFormulaTest {
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val inventoryServiceClient = mockk<InventoryServiceClient>()
    private val inventorySyncPauseStore = mockk<FulfillmentInventorySyncPauseStore> {
        every { isPaused(any()) } returns false
    }
    private val multiLocationContextResolver = mockk<FulfillmentMultiLocationContextResolver>()
    private val inFlightQuantityReader = mockk<FulfillmentInFlightQuantityReader>()
    private val settings = FakeSettings.create(definitions = setOf(FulfillmentSetting))
    private val applier = FulfillmentInventorySyncApplier(
        optionStateFetcher = FulfillmentSyncOptionStateFetcher(catalogsServiceClient),
        decisionWriter = FulfillmentSyncDecisionWriter(catalogsServiceClient, inventoryServiceClient),
        multiLocationContextResolver = multiLocationContextResolver,
        inFlightQuantityReader = inFlightQuantityReader,
        inventorySyncPauseStore = inventorySyncPauseStore,
        settings = settings,
    )

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val matchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
    private val writtenQuantities = mutableListOf<InventoryQuantity>()

    @BeforeEach
    fun setup() {
        every { multiLocationContextResolver.resolve(any(), any()) } returns
            FulfillmentMultiLocationContext(brandToken = brandToken, faireInventoryLocationToken = null)
        every { inventoryServiceClient.resetInventoryUnits(any(), any(), any(), any(), any()) } answers {
            writtenQuantities.add(thirdArg<List<InventoryServiceClient.OptionQuantity>>().single().onHandQuantity!!)
        }
        every { catalogsServiceClient.updateProductOptionFulfillmentStrategies(any()) } returns mockk(relaxed = true)
        every { catalogsServiceClient.getProductOptionFulfillmentStrategies(any()) } returns
            GetProductOptionFulfillmentStrategiesResponse(
                fulfillmentStrategies = listOf(
                    ProductOptionFulfillmentStrategyEntry(
                        productOptionToken = optionToken.id,
                        fulfillmentStrategy = FULFILLED_BY_FAIRE,
                    ),
                ),
            )
        every { inFlightQuantityReader.sumUnshippedCasesByVendorMatch(any()) } returns
            mapOf(matchToken to FulfillmentInFlightCases(normalCases = 2L))
    }

    @Test
    fun `flag off writes the ShipBob on hand and never reads in flight`() {
        sync(flagOn = false, onHand = 50, fulfillable = 5)

        assertThat(writtenQuantities).containsExactly(InventoryQuantity.Quantity.get(600))
        verify(exactly = 0) { inFlightQuantityReader.sumUnshippedCasesByVendorMatch(any()) }
    }

    @Test
    fun `flag on writes the in flight formula in cases times the unit multiplier once`() {
        sync(flagOn = true, onHand = 50, fulfillable = 5, exception = 1)

        assertThat(writtenQuantities).containsExactly(InventoryQuantity.Quantity.get(72))
    }

    @Test
    fun `flag on fails the sync and writes nothing when the in flight read fails`() {
        every {
            inFlightQuantityReader.sumUnshippedCasesByVendorMatch(any())
        } throws IllegalStateException("replica down")

        assertThatThrownBy { sync(flagOn = true, onHand = 50, fulfillable = 5) }
            .isInstanceOf(IllegalStateException::class.java)

        assertThat(writtenQuantities).isEmpty()
    }

    private fun sync(flagOn: Boolean, onHand: Long, fulfillable: Long?, exception: Long? = null) {
        settings.writeSingleValue(ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117, flagOn)
        val inventoryItems = listOf(
            FulfillmentSyncInventoryItem(
                productToken = productToken,
                optionToken = optionToken,
                vendorMatchToken = matchToken,
                inventoryItem = InventoryItem(
                    vendorInventoryId = "12345",
                    sku = "sku",
                    onHandQuantity = onHand,
                    committedQuantity = 0,
                    fulfillableQuantity = fulfillable,
                    exceptionQuantity = exception,
                ),
            ),
        )
        applier.syncInventoryItems(
            brandToken = brandToken,
            inventoryIdempotenceTokenComputer = mockk(relaxed = true),
            operation = FulfillmentInventorySyncOperation.INVENTORY_SYNC,
            products = listOf(
                Product(
                    token = productToken.id,
                    unitMultiplier = 12,
                    options = listOf(ProductOption(token = optionToken.id)),
                ),
            ),
            inventoryItems = inventoryItems,
            inFlightCasesByMatchToken = applier.readInFlightCases(
                brandToken = brandToken,
                vendorMatchTokens = inventoryItems.mapNotNull { it.vendorMatchToken },
            ),
        )
    }
}
