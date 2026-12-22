package com.faire.fulfillment.staging_simulation

import com.faire.api.isBadRequest
import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch
import com.faire.shipping.fulfillment.service.FulfillmentInFlightCases
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncApplier
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SimulateFulfillmentInventorySyncServiceTest {
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val matchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
    private val session = mockk<ReadSession>()
    private val transactor = mockk<Transactor>()
    private val catalogProductsFetcher = mockk<FulfillmentSyncCatalogProductsFetcher>()
    private val inventorySyncApplier = mockk<FulfillmentInventorySyncApplier>()
    private val env = mockk<Env>()
    private val service = SimulateFulfillmentInventorySyncService(
        transactor = transactor,
        catalogProductsFetcher = catalogProductsFetcher,
        inventorySyncApplier = inventorySyncApplier,
        dbFulfillmentProductVendorMatchesFactory = mockk(),
        clock = TestClock(),
        env = env,
        matchGuard = mockk(),
        inventoryIdempotenceTokenComputerFactory = mockk<InventoryIdempotenceTokenComputer.Factory> {
            every { create(SimulateFulfillmentInventorySyncService::class) } returns mockk()
        },
    )

    @BeforeEach
    fun setup() {
        mockkObject(FulfillmentProductVendorMatchesQueries)
        every { env.isProduction } returns false
        every {
            transactor.callReplicaReadOnly<Any>(any())
        } answers { firstArg<(ReadSession) -> Any>().invoke(session) }
        every {
            inventorySyncApplier.readInFlightCases(brandToken, any())
        } returns null
        every {
            inventorySyncApplier.syncInventoryItems(any(), any(), any(), any(), any(), any())
        } returns mapOf()
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentProductVendorMatchesQueries)
    }

    @Test
    fun `simulate ignores overflowing raw on hand when formula uses fulfillable quantity`() {
        stubCatalogProduct(unitMultiplier = Long.MAX_VALUE)
        stubInFlightCases(normalCases = 1L)

        val result = simulate(onHand = 2L, fulfillable = 1L, exception = 1L)

        assertThat(result.inFlightFormulaApplied).isTrue()
    }

    @Test
    fun `simulate reports formula not applied when in flight cases are unavailable`() {
        stubCatalogProduct(unitMultiplier = 6L)

        val result = simulate(onHand = 50L, fulfillable = 10L, exception = 4L)

        assertThat(result.inFlightFormulaApplied).isFalse()
    }

    @Test
    fun `simulate reports formula not applied when all items omit fulfillableQuantity`() {
        stubCatalogProduct(unitMultiplier = 6L)
        stubInFlightCases(normalCases = 3L)

        val result = simulate(onHand = 50L)

        assertThat(result.inFlightFormulaApplied).isFalse()
    }

    @Test
    fun `simulate rejects overflowing formula quantity including in flight cases`() {
        stubCatalogProduct(unitMultiplier = Long.MAX_VALUE)
        stubInFlightCases(normalCases = 1L)

        assertThatThrownBy {
            simulate(onHand = 1L, fulfillable = 1L, exception = 0L)
        }.isBadRequest("quantity overflows when multiplied by unit multiplier: ${optionToken.id}")
    }

    @Test
    fun `simulate rejects overflowing raw on hand for unmapped options`() {
        stubCatalogProduct(unitMultiplier = Long.MAX_VALUE, hasVendorMatch = false)

        assertThatThrownBy {
            simulate(onHand = 2L)
        }.isBadRequest("quantity overflows when multiplied by unit multiplier: ${optionToken.id}")
    }

    @Test
    fun `simulate rejects creating vendor matches in production`() {
        every { env.isProduction } returns true
        stubCatalogProduct(unitMultiplier = 1L, hasVendorMatch = false)

        assertThatThrownBy {
            simulate(onHand = 5L)
        }.isIllegalStateException()
            .hasMessage("Simulated vendor matches cannot be created in production")
    }

    private fun stubCatalogProduct(unitMultiplier: Long, hasVendorMatch: Boolean = true) {
        every { catalogProductsFetcher.fetchNonDeletedForBrand(brandToken.id) } returns listOf(
            Product(
                token = productToken.id,
                unitMultiplier = unitMultiplier,
                options = listOf(ProductOption(token = optionToken.id)),
            ),
        )
        val match = ProductVendorMatch(
            vendorInventoryId = VENDOR_INVENTORY_ID,
            productToken = productToken,
            productOptionToken = optionToken,
            token = matchToken,
        )
        every {
            FulfillmentProductVendorMatchesQueries.findByProductOptionTokens(
                session = session,
                productOptionTokens = setOf(optionToken),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        } returns if (hasVendorMatch) listOf(match) else listOf()
    }

    private fun stubInFlightCases(normalCases: Long) {
        every {
            inventorySyncApplier.readInFlightCases(brandToken, listOf(matchToken))
        } returns mapOf(matchToken to FulfillmentInFlightCases(normalCases = normalCases))
    }

    private fun simulate(
        onHand: Long,
        fulfillable: Long? = null,
        exception: Long? = null,
    ): SimulateFulfillmentInventorySyncResult {
        return service.simulate(
            brandToken = brandToken,
            inventoryItemByOptionToken = mapOf(
                optionToken to InventoryItem(
                    vendorInventoryId = "",
                    sku = null,
                    onHandQuantity = onHand,
                    committedQuantity = 0L,
                    fulfillableQuantity = fulfillable,
                    exceptionQuantity = exception,
                ),
            ),
        )
    }
}

private const val VENDOR_INVENTORY_ID = "inv-1"
