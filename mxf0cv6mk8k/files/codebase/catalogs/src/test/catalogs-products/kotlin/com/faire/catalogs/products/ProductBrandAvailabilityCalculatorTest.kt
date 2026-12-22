package com.faire.catalogs.products

import com.faire.catalogs.products.sale_state.service.ProductOpenSizingInventoryUtils.OptionOpenSizingPartitionData
import com.faire.catalogs.products.service.ProductBrandAvailabilityCalculator
import com.faire.catalogs.products.service.ProductBrandAvailabilityCalculator.ProductAvailabilityData
import com.faire.catalogs.products.service.ProductBrandAvailabilityCalculator.ProductOptionAvailabilityData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product.BrandAvailability
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val RESTOCK_DATE = DateTime(2026, 9, 1, 0, 0, DateTimeZone.UTC)
private const val PRODUCT_ORDER_MINIMUM = 6L

@TagProductArea(ProductArea.INVENTORY)
internal class ProductBrandAvailabilityCalculatorTest {

    private val calculator = ProductBrandAvailabilityCalculator()

    private val xsToken = Token.generate<PRODUCT_OPTION>()
    private val sToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `case-pack option needs the case size, not just one unit`() {
        val availabilities = calculator.computeOptionAvailabilities(
            caseProduct(
                minOrderQuantity = 1,
                unitMultiplier = 6,
                optionData(xsToken, Quantity.get(2)),
                optionData(sToken, Quantity.get(6)),
            ),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(
            mapOf(xsToken to OUT_OF_STOCK, sToken to IN_STOCK),
        )
    }

    @Test
    fun `single-item option needs one unit`() {
        val availabilities = calculator.computeOptionAvailabilities(
            caseProduct(
                minOrderQuantity = 1,
                unitMultiplier = 1,
                optionData(xsToken, Quantity.get(1)),
                optionData(sToken, Quantity.get(0)),
            ),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(
            mapOf(xsToken to IN_STOCK, sToken to OUT_OF_STOCK),
        )
    }

    @Test
    fun `open sizing compares the style total, not a single option`() {
        // XS alone is under the per-style minimum of 6, but its style has 1 + 20 units and can still ship.
        val availabilities = calculator.computeOptionAvailabilities(
            openSizingProduct(
                perStyleMinOrderQuantity = 6,
                openSizingOption(xsToken, availableUnits = 1, styleName = "Cream"),
                openSizingOption(sToken, availableUnits = 20, styleName = "Cream"),
            ),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(
            mapOf(xsToken to IN_STOCK, sToken to IN_STOCK),
        )
    }

    @Test
    fun `open sizing marks a style out of stock when its total misses the per-style minimum`() {
        val availabilities = calculator.computeOptionAvailabilities(
            openSizingProduct(
                perStyleMinOrderQuantity = 6,
                openSizingOption(xsToken, availableUnits = 1, styleName = "Cream"),
                openSizingOption(sToken, availableUnits = 2, styleName = "Cream"),
            ),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(
            mapOf(xsToken to OUT_OF_STOCK, sToken to OUT_OF_STOCK),
        )
    }

    @Test
    fun `verdict follows current inventory rather than the stored availability`() {
        // The stored column still says OUT_OF_STOCK from before the restock; the units say otherwise.
        val restocked = optionData(xsToken, Quantity.get(50), currentAvailability = OUT_OF_STOCK)

        val availabilities = calculator.computeOptionAvailabilities(
            caseProduct(minOrderQuantity = 6, unitMultiplier = 1, restocked),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(mapOf(xsToken to IN_STOCK))
    }

    @Test
    fun `unsellable-only prepack option is out of stock when open sizing for unpublished prepacks is off`() {
        val productData = prepackProductWithSettings(
            enableOpenSizingForUnpublishedPrePacks = false,
            unsellableOnlyPrepackOptionTokens = setOf(xsToken.id),
            options = arrayOf(optionData(xsToken, Quantity.get(100)), optionData(sToken, Quantity.get(100))),
        )

        val result = calculator.computeProductAvailability(productData)

        assertThat(result.optionAvailability).containsEntry(xsToken, OUT_OF_STOCK)
        assertThat(result.optionAvailability).containsEntry(sToken, IN_STOCK)
    }

    @Test
    fun `unsellable-only prepack option is out of stock even when the product has no published prepack`() {
        // The reported case: every prepack for the product is DRAFT, so PrePackDeactivator has cleared
        // soldInPrePacks on all options and hasPublishedPrepack is false. The exclusion must still apply.
        val productData = prepackProductWithSettings(
            enableOpenSizingForUnpublishedPrePacks = false,
            unsellableOnlyPrepackOptionTokens = setOf(xsToken.id),
            hasPublishedPrepack = false,
            options = arrayOf(optionData(xsToken, Quantity.get(100))),
        )

        val result = calculator.computeProductAvailability(productData)

        assertThat(result.optionAvailability).containsEntry(xsToken, OUT_OF_STOCK)
        assertThat(result.availability).isEqualTo(OUT_OF_STOCK)
    }

    @Test
    fun `computeOptionAvailabilities applies the unsellable-only exclusion too`() {
        // Both entry points feed verdicts that must agree: brand_availability and the option inventory_status
        // signal derived from it.
        val productData = prepackProductWithSettings(
            enableOpenSizingForUnpublishedPrePacks = false,
            unsellableOnlyPrepackOptionTokens = setOf(xsToken.id),
            hasPublishedPrepack = false,
            options = arrayOf(optionData(xsToken, Quantity.get(100)), optionData(sToken, Quantity.get(100))),
        )

        val availabilities = calculator.computeOptionAvailabilities(productData)

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(
            mapOf(xsToken to OUT_OF_STOCK, sToken to IN_STOCK),
        )
    }

    @Test
    fun `computeProductOptionAvailability applies the unsellable-only exclusion too`() {
        // The third entry point: RecomputeOptionInventorySignalsJobHandler resolves a single option through
        // ProductBrandAvailabilityManager.computeOptionAvailability, which lands here for a product that is
        // neither open sizing nor sold in *published* prepacks — precisely the reported case.
        val productData = prepackProductWithSettings(
            enableOpenSizingForUnpublishedPrePacks = false,
            unsellableOnlyPrepackOptionTokens = setOf(xsToken.id),
            hasPublishedPrepack = false,
            options = arrayOf(optionData(xsToken, Quantity.get(100)), optionData(sToken, Quantity.get(100))),
        )

        assertThat(
            calculator.computeProductOptionAvailability(productData, optionData(xsToken, Quantity.get(100))),
        ).isEqualTo(OUT_OF_STOCK)
        assertThat(
            calculator.computeProductOptionAvailability(productData, optionData(sToken, Quantity.get(100))),
        ).isEqualTo(IN_STOCK)
    }

    @Test
    fun `unsellable-only prepack option falls back to inventory when open sizing is enabled or unset`() {
        for (setting in listOf(true, null)) {
            val productData = prepackProductWithSettings(
                enableOpenSizingForUnpublishedPrePacks = setting,
                unsellableOnlyPrepackOptionTokens = setOf(xsToken.id),
                options = arrayOf(optionData(xsToken, Quantity.get(100))),
            )

            assertThat(calculator.computeProductAvailability(productData).optionAvailability)
                .containsEntry(xsToken, IN_STOCK)
        }
    }

    @Test
    fun `prepack option is in stock once it covers its own per-pack unit count`() {
        // XS needs 1 per pack and has exactly 1; the product-level minimum of 6 must not apply to it.
        val availabilities = calculator.computeOptionAvailabilities(
            prepackProduct(
                prepackOption(xsToken, Quantity.get(1), unitsPerPack = 1),
                prepackOption(sToken, Quantity.get(4), unitsPerPack = 2),
            ),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(
            mapOf(xsToken to IN_STOCK, sToken to IN_STOCK),
        )
    }

    @Test
    fun `prepack option is out of stock below its per-pack unit count`() {
        val availabilities = calculator.computeOptionAvailabilities(
            prepackProduct(
                prepackOption(xsToken, Quantity.get(1), unitsPerPack = 2),
                prepackOption(sToken, Quantity.get(4), unitsPerPack = 2),
            ),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(
            mapOf(xsToken to OUT_OF_STOCK, sToken to IN_STOCK),
        )
    }

    @Test
    fun `prepack option with no units is out of stock`() {
        val result = calculator.computeProductAvailability(
            prepackProduct(prepackOption(xsToken, Quantity.get(0), unitsPerPack = 1)),
        )

        with(result) {
            assertThat(optionAvailability).containsExactlyInAnyOrderEntriesOf(mapOf(xsToken to OUT_OF_STOCK))
            assertThat(availability).isEqualTo(OUT_OF_STOCK)
        }
    }

    @Test
    fun `prepack option with untracked inventory stays in stock`() {
        val availabilities = calculator.computeOptionAvailabilities(
            prepackProduct(
                prepackOption(xsToken, InventoryQuantity.Untracked, unitsPerPack = 4),
            ),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(mapOf(xsToken to IN_STOCK))
    }

    @Test
    fun `prepack option with a restock date is out of stock even when it covers its per-pack count`() {
        val result = calculator.computeProductAvailability(
            prepackProduct(
                prepackOption(xsToken, Quantity.get(10), unitsPerPack = 1, backorderedUntilDate = RESTOCK_DATE),
            ),
        )

        with(result) {
            assertThat(optionAvailability).containsExactlyInAnyOrderEntriesOf(mapOf(xsToken to OUT_OF_STOCK))
            assertThat(availability).isEqualTo(OUT_OF_STOCK)
        }
    }

    @Test
    fun `option of a prepack product that is not in a pack falls back to the product order minimum`() {
        val availabilities = calculator.computeOptionAvailabilities(
            prepackProduct(
                prepackOption(xsToken, Quantity.get(1), unitsPerPack = 1),
                // The by-the-item style: sold on its own, so the product's minimum of 6 does apply.
                optionData(sToken, Quantity.get(3)),
            ),
        )

        assertThat(availabilities).containsExactlyInAnyOrderEntriesOf(
            mapOf(xsToken to IN_STOCK, sToken to OUT_OF_STOCK),
        )
    }

    @Test
    fun `option in an active published prepack stays in stock regardless of prepack settings`() {
        val productData = prepackProductWithSettings(
            enableOpenSizingForUnpublishedPrePacks = false,
            unsellableOnlyPrepackOptionTokens = setOf(),
            options = arrayOf(
                prepackOption(xsToken, Quantity.get(1), unitsPerPack = 1),
            ),
        )

        val result = calculator.computeProductAvailability(productData)

        assertThat(result.optionAvailability).containsEntry(xsToken, IN_STOCK)
    }

    private fun prepackProductWithSettings(
        enableOpenSizingForUnpublishedPrePacks: Boolean?,
        unsellableOnlyPrepackOptionTokens: Set<String>,
        hasPublishedPrepack: Boolean = true,
        options: Array<ProductOptionAvailabilityData>,
    ): ProductAvailabilityData = ProductAvailabilityData(
        isOpenSizing = false,
        hasPublishedPrepack = hasPublishedPrepack,
        perStyleMinOrderQuantity = Quantity.get(0),
        minOrderQuantity = Quantity.get(1),
        unitMultiplier = 1,
        nonDeletedOptionData = options.toList(),
        unsellableOnlyPrepackOptionTokens = unsellableOnlyPrepackOptionTokens,
        enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks,
    )

    private fun caseProduct(
        minOrderQuantity: Long,
        unitMultiplier: Long,
        vararg options: ProductOptionAvailabilityData,
    ): ProductAvailabilityData = ProductAvailabilityData(
        isOpenSizing = false,
        hasPublishedPrepack = false,
        perStyleMinOrderQuantity = Quantity.get(0),
        minOrderQuantity = Quantity.get(minOrderQuantity),
        unitMultiplier = unitMultiplier,
        nonDeletedOptionData = options.toList(),
    )

    private fun openSizingProduct(
        perStyleMinOrderQuantity: Long,
        vararg options: ProductOptionAvailabilityData,
    ): ProductAvailabilityData = ProductAvailabilityData(
        isOpenSizing = true,
        hasPublishedPrepack = false,
        perStyleMinOrderQuantity = Quantity.get(perStyleMinOrderQuantity),
        minOrderQuantity = Quantity.get(0),
        unitMultiplier = 1,
        nonDeletedOptionData = options.toList(),
    )

    private fun prepackProduct(vararg options: ProductOptionAvailabilityData): ProductAvailabilityData =
        ProductAvailabilityData(
            isOpenSizing = false,
            hasPublishedPrepack = true,
            perStyleMinOrderQuantity = Quantity.get(0),
            minOrderQuantity = Quantity.get(PRODUCT_ORDER_MINIMUM),
            unitMultiplier = 1,
            nonDeletedOptionData = options.toList(),
        )

    private fun openSizingOption(
        token: Token<PRODUCT_OPTION>,
        availableUnits: Long,
        styleName: String,
    ): ProductOptionAvailabilityData = optionData(
        token = token,
        availableQuantity = Quantity.get(availableUnits),
        openSizingPartitionData = OptionOpenSizingPartitionData(
            token = token,
            styleName = styleName,
            availableQuantity = Quantity.get(availableUnits),
        ),
    )

    private fun prepackOption(
        token: Token<PRODUCT_OPTION>,
        availableQuantity: InventoryQuantity,
        unitsPerPack: Long,
        backorderedUntilDate: DateTime? = null,
    ): ProductOptionAvailabilityData = optionData(
        token = token,
        availableQuantity = availableQuantity,
        activePrepackUnitsPerPack = unitsPerPack,
        backorderedUntilDate = backorderedUntilDate,
    )

    private fun optionData(
        token: Token<PRODUCT_OPTION>,
        availableQuantity: InventoryQuantity,
        currentAvailability: BrandAvailability = BrandAvailability.BRAND_AVAILABILITY_UNKNOWN,
        openSizingPartitionData: OptionOpenSizingPartitionData? = null,
        activePrepackUnitsPerPack: Long? = null,
        backorderedUntilDate: DateTime? = null,
    ): ProductOptionAvailabilityData = ProductOptionAvailabilityData(
        token = token,
        availableQuantity = availableQuantity,
        backorderedUntilDate = backorderedUntilDate,
        activePrepackUnitsPerPack = activePrepackUnitsPerPack,
        currentAvailability = currentAvailability,
        openSizingPartitionData = openSizingPartitionData,
    )
}
