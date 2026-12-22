@file:TagProductArea(ProductArea.INVENTORY)

package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.sale_state.service.ProductOpenSizingInventoryUtils
import com.faire.catalogs.products.sale_state.service.ProductOpenSizingInventoryUtils.OptionOpenSizingPartitionData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.prepacks.PrepackPurchasabilityResolver
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.BrandAvailability
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class ProductBrandAvailabilityCalculator @Inject constructor() {
    fun computeProductAvailability(
        productData: ProductAvailabilityData,
    ): ProductAvailabilityResult {
        val nonBackorderedOptions = if (productData.isOpenSizing) {
            computeOptionBrandAvailabilityForOpenSizing(productData)
        } else {
            mapOf()
        }

        val prepackOptions = if (productData.hasPublishedPrepack) {
            computeOptionBrandAvailabilityForPrePacks(productData)
        } else {
            mapOf()
        }

        // combine the availabilities, last in wins
        val optionAvailabilities = productData.nonDeletedOptionData.associate { it.token to it.currentAvailability } +
            nonBackorderedOptions +
            prepackOptions +
            computeExcludedUnsellableOnlyPrepackOptions(productData)

        val hasOptionsInStock = optionAvailabilities.values.any { it == BrandAvailability.IN_STOCK }
        return ProductAvailabilityResult(
            availability = if (hasOptionsInStock) BrandAvailability.IN_STOCK else BrandAvailability.OUT_OF_STOCK,
            optionAvailability = optionAvailabilities,
        )
    }

    data class ProductAvailabilityResult(
        val availability: BrandAvailability,
        val optionAvailability: Map<Token<PRODUCT_OPTION>, BrandAvailability>,
    )

    /**
     * Per-option availability derived entirely from the options' current inventory.
     *
     * Same selling-method precedence as [computeProductAvailability], but seeded from a live per-option
     * computation instead of the stored `brandAvailability`. Callers that react to an inventory write need
     * the verdict for the units they just saw, and several inventory paths update those units without
     * refreshing the stored column in the same transaction. Seeding also keeps the map total, since the
     * open-sizing partition drops backordered options before grouping them by style.
     */
    fun computeOptionAvailabilities(
        productData: ProductAvailabilityData,
    ): Map<Token<PRODUCT_OPTION>, BrandAvailability> {
        val nonBackorderedOptions = if (productData.isOpenSizing) {
            computeOptionBrandAvailabilityForOpenSizing(productData)
        } else {
            mapOf()
        }

        val prepackOptions = if (productData.hasPublishedPrepack) {
            computeOptionBrandAvailabilityForPrePacks(productData)
        } else {
            mapOf()
        }

        return productData.nonDeletedOptionData
            .associate { it.token to computeProductOptionAvailability(productData, it) } +
            nonBackorderedOptions +
            prepackOptions +
            computeExcludedUnsellableOnlyPrepackOptions(productData)
    }

    private fun computeOptionBrandAvailabilityForOpenSizing(
        productData: ProductAvailabilityData,
    ): Map<Token<PRODUCT_OPTION>, BrandAvailability> {
        val optionsMaybeInStock = productData.nonDeletedOptionData.asSequence()
            .filter { it.backorderedUntilDate == null }
            .associateBy { it.token }

        val optionsByInventory = ProductOpenSizingInventoryUtils.partitionProductOptionsByInventory(
            optionData = optionsMaybeInStock.values.map { optionAvailabilityData ->
                checkNotNull(optionAvailabilityData.openSizingPartitionData) {
                    "${optionAvailabilityData.token} missing openSizingPartitionData, but product has isOpenSizing"
                }
            },
            perStyleMinOrderQuantity = productData.perStyleMinOrderQuantity,
        )

        return optionsByInventory.optionsInStock.associateWith { BrandAvailability.IN_STOCK } +
            optionsByInventory.optionsOutOfStock.associateWith { BrandAvailability.OUT_OF_STOCK }
    }

    private fun computeOptionBrandAvailabilityForPrePacks(
        productData: ProductAvailabilityData,
    ): Map<Token<PRODUCT_OPTION>, BrandAvailability> {
        val optionsAvailability = productData.nonDeletedOptionData
            .associate { option ->
                val availability = option.activePrepackUnitsPerPack
                    ?.let { computePrepackOptionAvailability(option, it) }
                    ?: computeProductOptionAvailability(productData, option)
                option.token to availability
            }

        return optionsAvailability
    }

    /**
     * A style sold in a published prepack only has to cover its own share of the pack, not the product's order
     * minimum. A pack built on the size run XS/S/M/L at 1/2/2/1 contains a single XS, so one XS on hand ships a
     * whole pack, while the product's minimum of six spans every style in that pack and never applies to XS
     * alone.
     *
     * Layered last over the base verdict, so it restates the restock check rather than inheriting it.
     */
    private fun computePrepackOptionAvailability(
        productOptionData: ProductOptionAvailabilityData,
        unitsPerPack: Long,
    ): BrandAvailability {
        val hasSufficientInventory = when (val units = productOptionData.availableQuantity) {
            is InventoryQuantity.Untracked -> true
            is InventoryQuantity.Quantity -> units.quantity >= unitsPerPack
        }

        return if (productOptionData.backorderedUntilDate == null && hasSufficientInventory) {
            BrandAvailability.IN_STOCK
        } else {
            BrandAvailability.OUT_OF_STOCK
        }
    }

    /**
     * Marks every unsellable-only option [BrandAvailability.OUT_OF_STOCK] when the brand's
     * `enableOpenSizingForUnpublishedPrePacks` is `false`, mirroring the PDP's
     * [PrepackSettingsOptionFilter][com.faire.pdp.producers.PrepackSettingsOptionFilter] dropping those options
     * entirely.
     *
     * Deliberately applied outside the [ProductAvailabilityData.hasPublishedPrepack] branch: a product whose every
     * prepack is DRAFT has it `false`. Gating this on it would skip precisely the reported case (all prepacks
     * draft, open sizing off) and leave the option `IN_STOCK` from its raw inventory.
     *
     * Enforced in [computeProductOptionAvailability] so that every entry point inherits it, and re-applied as an
     * overlay by [computeProductAvailability] and [computeOptionAvailabilities]: the first seeds from the stored
     * `brand_availability` rather than a live per-option computation, and both then layer the open-sizing and
     * prepack maps on top, either of which would otherwise put an unsellable-only option back
     * [BrandAvailability.IN_STOCK].
     *
     * When the setting instead allows open sizing, the PDP overrides the whole style group's selling method to
     * `PER_STYLE_MOQ` and re-partitions its aggregate inventory. There is no per-style-group open-sizing partition
     * to fall back to here, so that case is left on the ordinary per-option inventory check — unchanged from
     * before this rule existed, and not a full mirror of the PDP.
     */
    private fun isUnsellableOnlyOptionExcludedFromSale(
        productData: ProductAvailabilityData,
        optionToken: Token<PRODUCT_OPTION>,
    ): Boolean {
        if (optionToken.id !in productData.unsellableOnlyPrepackOptionTokens) return false

        return PrepackPurchasabilityResolver.shouldExcludeUnsellableOnlyOptions(
            productData.enableOpenSizingForUnpublishedPrePacks,
        )
    }

    private fun computeExcludedUnsellableOnlyPrepackOptions(
        productData: ProductAvailabilityData,
    ): Map<Token<PRODUCT_OPTION>, BrandAvailability> = productData.nonDeletedOptionData
        .filter { isUnsellableOnlyOptionExcludedFromSale(productData, it.token) }
        .associate { it.token to BrandAvailability.OUT_OF_STOCK }

    /**
     * The by-the-item and case-pack rule: a style has to cover the product's own order floor,
     * `max(minOrderQuantity, unitMultiplier)`.
     *
     * Not the rule for a style sold in a published prepack. That floor spans every style in the pack rather than
     * any one of them, which is what marked genuinely orderable options out of stock in CG-4816;
     * [computePrepackOptionAvailability] applies the per-pack count instead.
     */
    fun computeProductOptionAvailability(
        productData: ProductAvailabilityData,
        productOptionData: ProductOptionAvailabilityData,
    ): BrandAvailability {
        if (isUnsellableOnlyOptionExcludedFromSale(productData, productOptionData.token)) {
            return BrandAvailability.OUT_OF_STOCK
        }

        val units = productOptionData.availableQuantity
        val minimumInStockLevel = productData.minOrderQuantity
            .coerceAtLeast(productData.unitMultiplier)
        val hasSufficientInventory = when (units) {
            is InventoryQuantity.Untracked -> true
            is InventoryQuantity.Quantity -> units >= minimumInStockLevel
        }

        return if (productOptionData.backorderedUntilDate == null && hasSufficientInventory) {
            BrandAvailability.IN_STOCK
        } else {
            BrandAvailability.OUT_OF_STOCK
        }
    }

    data class ProductAvailabilityData(
        val isOpenSizing: Boolean,
        val hasPublishedPrepack: Boolean,
        val perStyleMinOrderQuantity: InventoryQuantity.Quantity,
        val minOrderQuantity: InventoryQuantity.Quantity,
        val unitMultiplier: Long,
        val nonDeletedOptionData: List<ProductOptionAvailabilityData>,
        /** Option tokens (as [Token.id] strings) in a PUBLISHED or DRAFT prepack but in no sellable PUBLISHED one. */
        val unsellableOnlyPrepackOptionTokens: Set<String> = setOf(),
        /** The brand's `ProductPrepackSettings.enableOpenSizingForUnpublishedPrePacks`, null if no settings row. */
        val enableOpenSizingForUnpublishedPrePacks: Boolean? = null,
    )

    data class ProductOptionAvailabilityData(
        val token: Token<PRODUCT_OPTION>,
        val availableQuantity: InventoryQuantity,
        val backorderedUntilDate: DateTime?,
        /** Units of this option one pack contains, min across its sellable published packs. Non-null iff in one. */
        val activePrepackUnitsPerPack: Long?,
        val currentAvailability: BrandAvailability,
        /** Non-null only if the parent product `isOpenSizing` */
        val openSizingPartitionData: OptionOpenSizingPartitionData?,
    ) {
        companion object {
            fun fromDbProductOption(
                session: ReadSession,
                dbProductOption: DbCatalogProductOption,
                backorderedUntilDate: DateTime?,
                activePrepackUnitsPerPack: Long?,
                availableQuantity: InventoryQuantity,
            ): ProductOptionAvailabilityData = ProductOptionAvailabilityData(
                token = dbProductOption.token,
                availableQuantity = availableQuantity,
                backorderedUntilDate = backorderedUntilDate,
                activePrepackUnitsPerPack = activePrepackUnitsPerPack,
                currentAvailability = dbProductOption.brandAvailability,
                openSizingPartitionData = if (dbProductOption.product.accessReplicatedAsNotNull().orderability.isOpenSizing) {
                    OptionOpenSizingPartitionData.fromDbCatalogProductOption(
                        session = session,
                        dbCatalogProductOption = dbProductOption,
                        availableQuantity = availableQuantity,
                    )
                } else {
                    null
                },
            )
        }
    }
}
