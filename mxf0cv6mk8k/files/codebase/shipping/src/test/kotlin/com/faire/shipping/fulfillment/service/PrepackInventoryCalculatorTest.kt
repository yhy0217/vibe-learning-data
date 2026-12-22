package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.service.PrepackInventoryCalculator.LooseOptionMatch
import com.faire.shipping.fulfillment.service.PrepackInventoryCalculator.PrepackMatch
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val PACK_VENDOR_INVENTORY_ID = "pack-inv-1"
private const val SECOND_PACK_VENDOR_INVENTORY_ID = "pack-inv-2"
private const val THIRD_PACK_VENDOR_INVENTORY_ID = "pack-inv-3"
private const val LOOSE_VENDOR_INVENTORY_ID = "loose-inv-small"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class PrepackInventoryCalculatorTest {
    @Test
    fun `calculateVendorQuantities adds loose fallback eaches to prepack availability`() {
        val optionSmall = Token.generate<PRODUCT_OPTION>()
        val optionMedium = Token.generate<PRODUCT_OPTION>()
        val prepack = prepackMatch(PACK_VENDOR_INVENTORY_ID, mapOf(optionSmall to 2L, optionMedium to 3L))
        val looseSmallMatch = LooseOptionMatch(Token.generate(), LOOSE_VENDOR_INVENTORY_ID)

        val quantities = PrepackInventoryCalculator.calculateVendorQuantities(
            prepackMatches = listOf(prepack),
            looseMatchesByOptionToken = mapOf(optionSmall to looseSmallMatch),
            inventoryItemByVendorInventoryId = mapOf(
                PACK_VENDOR_INVENTORY_ID to inventoryItem(PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 4L),
                LOOSE_VENDOR_INVENTORY_ID to inventoryItem(LOOSE_VENDOR_INVENTORY_ID, fulfillableQuantity = 5L),
            ),
            inFlightByVendorMatchToken = mapOf(
                prepack.vendorMatchToken to FulfillmentInFlightCases(normalCases = 1L),
                looseSmallMatch.vendorMatchToken to FulfillmentInFlightCases(normalCases = 2L),
            ),
            unitMultiplier = 1L,
        )

        assertThat(quantities).containsExactlyInAnyOrder(
            FulfillmentSyncVendorQuantity(optionToken = optionSmall, vendorOnHandQuantity = 17L),
            FulfillmentSyncVendorQuantity(optionToken = optionMedium, vendorOnHandQuantity = 15L),
        )
    }

    @Test
    fun `calculateVendorQuantities scales loose fallback by unitMultiplier without scaling pack stock`() {
        val optionSmall = Token.generate<PRODUCT_OPTION>()
        val optionMedium = Token.generate<PRODUCT_OPTION>()
        val prepack = prepackMatch(PACK_VENDOR_INVENTORY_ID, mapOf(optionSmall to 2L, optionMedium to 3L))
        val looseSmallMatch = LooseOptionMatch(Token.generate(), LOOSE_VENDOR_INVENTORY_ID)

        val quantities = PrepackInventoryCalculator.calculateVendorQuantities(
            prepackMatches = listOf(prepack),
            looseMatchesByOptionToken = mapOf(optionSmall to looseSmallMatch),
            inventoryItemByVendorInventoryId = mapOf(
                PACK_VENDOR_INVENTORY_ID to inventoryItem(PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 4L),
                LOOSE_VENDOR_INVENTORY_ID to inventoryItem(LOOSE_VENDOR_INVENTORY_ID, fulfillableQuantity = 5L),
            ),
            inFlightByVendorMatchToken = mapOf(
                prepack.vendorMatchToken to FulfillmentInFlightCases(normalCases = 1L),
                looseSmallMatch.vendorMatchToken to FulfillmentInFlightCases(normalCases = 2L),
            ),
            unitMultiplier = 6L,
        )

        assertThat(quantities).containsExactlyInAnyOrder(
            FulfillmentSyncVendorQuantity(optionToken = optionSmall, vendorOnHandQuantity = 52L),
            FulfillmentSyncVendorQuantity(optionToken = optionMedium, vendorOnHandQuantity = 15L),
        )
    }

    @Test
    fun `calculateVendorQuantities delegates exception quantities and null fulfillable fallback to on-hand calculator`() {
        val optionSmall = Token.generate<PRODUCT_OPTION>()
        val optionMedium = Token.generate<PRODUCT_OPTION>()
        val optionLarge = Token.generate<PRODUCT_OPTION>()
        val prepack = prepackMatch(PACK_VENDOR_INVENTORY_ID, mapOf(optionSmall to 2L, optionMedium to 3L))
        val nullFulfillablePrepack = prepackMatch(SECOND_PACK_VENDOR_INVENTORY_ID, mapOf(optionLarge to 2L))
        val looseSmallMatch = LooseOptionMatch(Token.generate(), LOOSE_VENDOR_INVENTORY_ID)

        val quantities = PrepackInventoryCalculator.calculateVendorQuantities(
            prepackMatches = listOf(prepack, nullFulfillablePrepack),
            looseMatchesByOptionToken = mapOf(optionSmall to looseSmallMatch),
            inventoryItemByVendorInventoryId = mapOf(
                PACK_VENDOR_INVENTORY_ID to inventoryItem(
                    vendorInventoryId = PACK_VENDOR_INVENTORY_ID,
                    fulfillableQuantity = 5L,
                    exceptionQuantity = 3L,
                ),
                SECOND_PACK_VENDOR_INVENTORY_ID to inventoryItem(
                    vendorInventoryId = SECOND_PACK_VENDOR_INVENTORY_ID,
                    onHandQuantity = 6L,
                    fulfillableQuantity = null,
                    exceptionQuantity = 2L,
                ),
                LOOSE_VENDOR_INVENTORY_ID to inventoryItem(
                    vendorInventoryId = LOOSE_VENDOR_INVENTORY_ID,
                    fulfillableQuantity = 4L,
                    exceptionQuantity = 1L,
                ),
            ),
            inFlightByVendorMatchToken = mapOf(
                prepack.vendorMatchToken to FulfillmentInFlightCases(normalCases = 1L, exceptionCases = 1L),
                nullFulfillablePrepack.vendorMatchToken to FulfillmentInFlightCases(normalCases = 1L),
                looseSmallMatch.vendorMatchToken to FulfillmentInFlightCases(normalCases = 2L),
            ),
            unitMultiplier = 1L,
        )

        assertThat(quantities).containsExactlyInAnyOrder(
            FulfillmentSyncVendorQuantity(optionToken = optionSmall, vendorOnHandQuantity = 13L),
            FulfillmentSyncVendorQuantity(optionToken = optionMedium, vendorOnHandQuantity = 12L),
            FulfillmentSyncVendorQuantity(optionToken = optionLarge, vendorOnHandQuantity = 12L),
        )
    }

    @Test
    fun `calculateVendorQuantities treats omitted vendor inventory IDs as zero fulfillable and clamps negative totals`() {
        val optionSmall = Token.generate<PRODUCT_OPTION>()
        val optionMedium = Token.generate<PRODUCT_OPTION>()
        val prepack = prepackMatch(PACK_VENDOR_INVENTORY_ID, mapOf(optionSmall to 2L, optionMedium to 3L))
        val looseSmallMatch = LooseOptionMatch(Token.generate(), LOOSE_VENDOR_INVENTORY_ID)

        val quantities = PrepackInventoryCalculator.calculateVendorQuantities(
            prepackMatches = listOf(prepack),
            looseMatchesByOptionToken = mapOf(optionSmall to looseSmallMatch),
            inventoryItemByVendorInventoryId = mapOf(
                LOOSE_VENDOR_INVENTORY_ID to inventoryItem(
                    vendorInventoryId = LOOSE_VENDOR_INVENTORY_ID,
                    fulfillableQuantity = 1L,
                    exceptionQuantity = 5L,
                ),
            ),
            inFlightByVendorMatchToken = mapOf(prepack.vendorMatchToken to FulfillmentInFlightCases(normalCases = 1L)),
            unitMultiplier = 1L,
        )

        assertThat(quantities).containsExactlyInAnyOrder(
            FulfillmentSyncVendorQuantity(optionToken = optionSmall, vendorOnHandQuantity = 2L),
            FulfillmentSyncVendorQuantity(optionToken = optionMedium, vendorOnHandQuantity = 3L),
        )
    }

    @Test
    fun `filterOverlappingPrepacks skips conflicting prepacks when both have positive stock and preserves disjoint prepack`() {
        val sharedOption = Token.generate<PRODUCT_OPTION>()
        val prepack1 = prepackMatch(PACK_VENDOR_INVENTORY_ID, mapOf(Token.generate<PRODUCT_OPTION>() to 2L, sharedOption to 2L))
        val prepack2 = prepackMatch(SECOND_PACK_VENDOR_INVENTORY_ID, mapOf(sharedOption to 3L, Token.generate<PRODUCT_OPTION>() to 3L))
        val disjointPrepack = prepackMatch(THIRD_PACK_VENDOR_INVENTORY_ID, mapOf(Token.generate<PRODUCT_OPTION>() to 4L))

        val result = PrepackInventoryCalculator.filterOverlappingPrepacks(
            prepackMatches = listOf(prepack1, prepack2, disjointPrepack),
            inventoryItemByVendorInventoryId = mapOf(
                PACK_VENDOR_INVENTORY_ID to inventoryItem(PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 2L),
                SECOND_PACK_VENDOR_INVENTORY_ID to inventoryItem(SECOND_PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 0L),
                THIRD_PACK_VENDOR_INVENTORY_ID to inventoryItem(THIRD_PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 3L),
            ),
            inFlightByVendorMatchToken = mapOf(prepack2.vendorMatchToken to FulfillmentInFlightCases(normalCases = 1L)),
        )

        with(result) {
            assertThat(valid).containsExactly(disjointPrepack)
            assertThat(skipped).containsExactly(prepack1, prepack2)
        }
    }

    @ParameterizedTest
    @CsvSource(
        "0, 3, 5, 17, 6",
        "0, 0, 3, 3, 0",
    )
    fun `edited prepacks without dual positive stock pass overlap check and emit single entry per option`(
        oldPackFulfillable: Long,
        newPackFulfillable: Long,
        looseSmallFulfillable: Long,
        expectedSmallQuantity: Long,
        expectedMediumQuantity: Long,
    ) {
        val optionSmall = Token.generate<PRODUCT_OPTION>()
        val optionMedium = Token.generate<PRODUCT_OPTION>()
        val oldPrepack = prepackMatch(PACK_VENDOR_INVENTORY_ID, mapOf(optionSmall to 2L, optionMedium to 2L))
        val newPrepack = prepackMatch(SECOND_PACK_VENDOR_INVENTORY_ID, mapOf(optionSmall to 4L, optionMedium to 2L))
        val inventoryItems = mapOf(
            PACK_VENDOR_INVENTORY_ID to inventoryItem(PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = oldPackFulfillable),
            SECOND_PACK_VENDOR_INVENTORY_ID to inventoryItem(SECOND_PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = newPackFulfillable),
            LOOSE_VENDOR_INVENTORY_ID to inventoryItem(LOOSE_VENDOR_INVENTORY_ID, fulfillableQuantity = looseSmallFulfillable),
        )
        val inFlight = mapOf<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>()

        val filtered = PrepackInventoryCalculator.filterOverlappingPrepacks(
            prepackMatches = listOf(oldPrepack, newPrepack),
            inventoryItemByVendorInventoryId = inventoryItems,
            inFlightByVendorMatchToken = inFlight,
        )

        assertThat(filtered.skipped).isEmpty()
        assertThat(filtered.valid).containsExactly(oldPrepack, newPrepack)

        val quantities = PrepackInventoryCalculator.calculateVendorQuantities(
            prepackMatches = filtered.valid,
            looseMatchesByOptionToken = mapOf(
                optionSmall to LooseOptionMatch(Token.generate(), LOOSE_VENDOR_INVENTORY_ID),
            ),
            inventoryItemByVendorInventoryId = inventoryItems,
            inFlightByVendorMatchToken = inFlight,
            unitMultiplier = 1L,
        )

        assertThat(quantities).containsExactlyInAnyOrder(
            FulfillmentSyncVendorQuantity(optionToken = optionSmall, vendorOnHandQuantity = expectedSmallQuantity),
            FulfillmentSyncVendorQuantity(optionToken = optionMedium, vendorOnHandQuantity = expectedMediumQuantity),
        )
    }

    @Test
    fun `falls back to onHandQuantity when inFlightByVendorMatchToken is null`() {
        val optionSmall = Token.generate<PRODUCT_OPTION>()
        val optionMedium = Token.generate<PRODUCT_OPTION>()
        val activePrepack = prepackMatch(PACK_VENDOR_INVENTORY_ID, mapOf(optionSmall to 2L, optionMedium to 3L))
        val zeroOnHandOverlap = prepackMatch(SECOND_PACK_VENDOR_INVENTORY_ID, mapOf(optionSmall to 1L))
        val looseSmallMatch = LooseOptionMatch(Token.generate(), LOOSE_VENDOR_INVENTORY_ID)
        val inventoryItems = mapOf(
            PACK_VENDOR_INVENTORY_ID to inventoryItem(
                vendorInventoryId = PACK_VENDOR_INVENTORY_ID,
                onHandQuantity = 4L,
                fulfillableQuantity = 1L,
                exceptionQuantity = 3L,
            ),
            SECOND_PACK_VENDOR_INVENTORY_ID to inventoryItem(
                vendorInventoryId = SECOND_PACK_VENDOR_INVENTORY_ID,
                onHandQuantity = 0L,
                fulfillableQuantity = 5L,
            ),
            LOOSE_VENDOR_INVENTORY_ID to inventoryItem(
                vendorInventoryId = LOOSE_VENDOR_INVENTORY_ID,
                onHandQuantity = 5L,
                fulfillableQuantity = 2L,
                exceptionQuantity = 2L,
            ),
        )

        val filtered = PrepackInventoryCalculator.filterOverlappingPrepacks(
            prepackMatches = listOf(activePrepack, zeroOnHandOverlap),
            inventoryItemByVendorInventoryId = inventoryItems,
            inFlightByVendorMatchToken = null,
        )
        assertThat(filtered.skipped).isEmpty()
        assertThat(filtered.valid).containsExactly(activePrepack, zeroOnHandOverlap)

        val quantities = PrepackInventoryCalculator.calculateVendorQuantities(
            prepackMatches = filtered.valid,
            looseMatchesByOptionToken = mapOf(optionSmall to looseSmallMatch),
            inventoryItemByVendorInventoryId = inventoryItems,
            inFlightByVendorMatchToken = null,
            unitMultiplier = 2L,
        )

        assertThat(quantities).containsExactlyInAnyOrder(
            FulfillmentSyncVendorQuantity(optionToken = optionSmall, vendorOnHandQuantity = 18L),
            FulfillmentSyncVendorQuantity(optionToken = optionMedium, vendorOnHandQuantity = 12L),
        )
    }

    private fun prepackMatch(
        vendorInventoryId: String,
        quantitiesByOption: Map<Token<PRODUCT_OPTION>, Long>,
    ): PrepackMatch {
        return PrepackMatch(
            vendorMatchToken = Token.generate(),
            vendorInventoryId = vendorInventoryId,
            prepackRecipe = PrepackRecipe(quantitiesByOption),
        )
    }

    private fun inventoryItem(
        vendorInventoryId: String,
        fulfillableQuantity: Long? = 0L,
        onHandQuantity: Long = fulfillableQuantity ?: 0L,
        exceptionQuantity: Long? = null,
    ): InventoryItem = InventoryItem(
        vendorInventoryId = vendorInventoryId,
        sku = null,
        onHandQuantity = onHandQuantity,
        committedQuantity = 0L,
        fulfillableQuantity = fulfillableQuantity,
        exceptionQuantity = exceptionQuantity,
    )
}
