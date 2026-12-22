package com.faire.product_detail_page

import com.faire.address.Country
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.getStyleName
import com.faire.core.protos.isOpenSizing
import com.faire.core.protos.isOptionNotForIndividualSale
import com.faire.core.protos.isSize
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

/**
 * Converts the Layout-replicated [LayoutProduct] into the monolith [Product] at the seam between Layout's
 * own producers and the shared `core-products` helpers that are only typed on [Product].
 *
 * Converting once here means every shared helper (`filterInactiveOptions`, `filterPreorderOptions`,
 * `isOpenSizing`, `isPrePack`, `isProductOrderabilityMixed`, `PrePackUtils`, ...) keeps a single
 * implementation instead of a Layout copy that is free to drift.
 */
internal object LayoutProductToProductConverter {
    /**
     * [orderabilityCounts] is a required parameter rather than a derived value because
     * `Product.isProductOrderabilityMixed()` compares `null != 0L` on a null receiver and therefore reports
     * *every* product as having mixed orderability, silently hiding preorder options that should be visible.
     * Callers MUST source it from the replicated `product_orderability_counts` table; passing `null` is only
     * correct when the monolith would also have no counts row for the product.
     */
    fun LayoutProduct.toProductProto(orderabilityCounts: ProductOrderabilityCounts?): Product {
        val usaTesterPrice = usaTesterPrice()
        val product = Product(
            token = token,
            brandToken = brandToken,
            originalBrandName = originalBrandName,
            state = state,
            lifecycleState = lifecycleState,
            name = name,
            description = description,
            machineTranslatedEnglishName = machineTranslatedEnglishName,
            machineTranslatedEnglishDescription = machineTranslatedEnglishDescription,
            makerBestSeller = makerBestSeller,
            images = images,
            version = version,
            createdAt = createdAt,
            hasPrePacksAvailable = hasPrePacksAvailable,
            taxonomyType = taxonomyType,
            firstPurchasableAt = firstPurchasableAt,
            variationMap = variationMap,
            hasMixedShipDates = hasMixedShipDatesAcrossNonDeletedOptions(orderabilityCounts),
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            // `Product.isOpenSizing()` hard-asserts this field, so default it the way the monolith's
            // non-null `perStyleMinOrderQuantity` column does rather than propagating a null.
            perStyleMinOrderQuantity = perStyleMinOrderQuantity ?: 0L,
            isPromoted = isPromoted,
            promotedBy = promotedBy,
            preorderable = preorderable,
            unitMultiplier = unitMultiplier,
            minOrderQuantity = minOrderQuantity,
            madeInCountry = madeInCountry,
            nonReturnableReason = nonReturnableReason,
            orderByDate = orderByDate,
            testerPrice = usaTesterPrice,
            testerPriceCents = usaTesterPrice?.amountCents,
            testerPrices = testerPrices,
            customizations = customizations,
            options = options.map { it.toProductOptionProto(this, usaTesterPrice) },
            productOrderabilityCounts = orderabilityCounts,
            testerPromoPrice = null,
        )

        return product.copy(styleGroups = product.deriveStyleGroups())
    }

    /** The options [toProductProto] gives the product, for callers that need nothing else from [Product]. */
    fun LayoutProduct.toProductOptionProtos(): List<ProductOption> {
        val usaTesterPrice = usaTesterPrice()
        return options.map { it.toProductOptionProto(this, usaTesterPrice) }
    }

    fun LayoutProduct.usaTesterPrice(): FaireMoney? {
        return testerPrices
            .singleOrNull { it.geoConstraint?.country == Country.USA.iso3166alpha3 }
            ?.testerPrice
    }

    fun LayoutProduct.hasMixedShipDatesAcrossNonDeletedOptions(
        orderabilityCounts: ProductOrderabilityCounts?,
    ): Boolean {
        if (preorderable != true) return false

        val hasAtsAndPreorderOptions = orderabilityCounts != null &&
            orderabilityCounts.immediatelyOrderableOptionsCount != 0L &&
            orderabilityCounts.preorderableOptionsCount != 0L
        if (hasAtsAndPreorderOptions) return true

        return options
            .mapToSet { ShippingWindow.from(it.expectedShipDate ?: 0L, it.expectedShipWindowDays ?: 0L) }
            .size > 1
    }

    private fun LayoutProductOption.toProductOptionProto(
        product: LayoutProduct,
        productTesterPrice: FaireMoney?,
    ): ProductOption {
        val testerPrice = productTesterPrice.takeIf { hasTesters == true }
        val orderedVariations = variations.inVariationMapOrder(product.variationMap)
        return ProductOption(
            token = token,
            brandToken = brandToken,
            productToken = productToken,
            state = state,
            lifecycleState = lifecycleState,
            deleted = lifecycleState == Product.LifecycleState.SOFT_DELETED,
            displayName = orderedVariations.joinToString(VARIATION_SEPARATOR) { it.value_.orEmpty() },
            brandCode = brandCode,
            images = images,
            type = type,
            version = version,
            orderabilityType = orderabilityType,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            variations = orderedVariations,
            prices = prices,
            soldInPrePacks = soldInPrePacks,
            unitMultiplier = product.unitMultiplier,
            minOrderQuantity = product.minOrderQuantity,
            unitCountPerCartItem = unitCountPerCartItem ?: 1L,
            id = id,
            availableUnits = availableUnits,
            measurements = measurements,
            name = name,
            hasTesters = hasTesters,
            testerPrice = testerPrice,
            testerPriceCents = testerPrice?.amountCents,
            brandAvailability = brandAvailability,
            gtin = gtin,
            tariffCode = tariffCode,
            caseMeasurements = caseMeasurements,
            stopSellingAt = stopSellingAt,
            idempotenceToken = idempotenceToken,
            backorderedUntilDate = backorderedUntilDate,
        )
    }

    private fun List<ProductVariation>.inVariationMapOrder(variationMap: ProductVariationMap?): List<ProductVariation> {
        val positionByEntryName = variationMap?.entries.orEmpty()
            .withIndex()
            .mapNotNull { (index, entry) -> entry.name?.let { normalizedEntryName(it) to index } }
            .toMap()

        return sortedBy { variation -> variation.name?.let { positionByEntryName[normalizedEntryName(it)] } ?: -1 }
    }

    private fun normalizedEntryName(name: String): String = name.trim().lowercase()

    /**
     * Mirrors `DbCatalogProduct#getStyleGroups`, which computes `Product.styleGroups` at `toWire` time and so has
     * no replicated counterpart on [LayoutProduct]. Both option filters narrow `styleGroups` alongside `options`,
     * so an empty map here would silently drop every style group from the response.
     *
     * The monolith indexes sizes off the entity's ordered value list; `ProductVariationMap.Entry.entryValues`
     * carries the same values in the same order (the deprecated `values` field is derived from it), so it is used
     * here in place of the deprecated field.
     */
    private fun Product.deriveStyleGroups(): Map<String, Product.OptionTokenList> {
        val sizeVariationEntry = variationMap?.entries?.singleOrNull { it.type == ProductVariationType.SIZE }
            ?: return mapOf()

        val sizeIndexMap = sizeVariationEntry.entryValues
            .withIndex()
            .mapNotNull { (index, entryValue) -> entryValue.value_?.let { it to index } }
            .toMap()

        return options.groupBy { it.getStyleName() ?: "" }
            .mapValues { (_, styleOptions) ->
                val firstOption = styleOptions.first()
                Product.OptionTokenList(
                    optionTokens = styleOptions
                        .sortedBy { option ->
                            val sizeValue = option.variations.singleOrNull { it.isSize() }?.value_
                            if (sizeValue == null) {
                                logger.warn("Missing size variations for $token ${option.token}")
                                return@sortedBy -1
                            }
                            sizeIndexMap[sizeValue] ?: -1
                        }
                        .map { it.token!! },
                    sellingMethod = styleSellingMethod(firstOption),
                    styleVariations = firstOption.variations.filter { !it.isSize() },
                )
            }
    }

    private fun Product.styleSellingMethod(option: ProductOption): Product.SellingMethod {
        return when {
            isOptionNotForIndividualSale(option) -> Product.SellingMethod.PREPACK
            isOpenSizing() -> Product.SellingMethod.PER_STYLE_MOQ
            else -> Product.SellingMethod.CASE
        }
    }
}
