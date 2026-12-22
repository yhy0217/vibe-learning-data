package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.CustomLeadTimeBounds
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.findPrice
import com.faire.core.protos.getStyleName
import com.faire.core.protos.isSize
import com.faire.prepack.ProductCollectionDatabaseConstants.EN_DASH
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.product.prepacks.PrepackSellabilityResolver
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.iso3166.ISO3166Alpha3.CAN
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_EXPORT)

@Singleton
internal class BulkPrepackExporter @Inject constructor(
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
    private val productToProductOrOptionDataConverter: ProductToProductOrOptionDataConverter,
) {
  /*
   * Convert prepacks into the format expected during a xlsx export
   *
   * Some prepacks exist in invalid states, such as having collection items, backed by product options without a "Size"
   * variation. Such prepacks are excluded from being exported.
   */
    fun getPrepackRows(
        product: Product,
        prepackItems: List<ProductCollectionQueries.PrepackItemOfProduct>,
        combinedAvailableQuantitiesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        customLeadTime: CustomLeadTimeBounds? = null,
    ): List<ProductOrOptionData> {
        val optionLookup = product.options.associateBy { it.token!! }
        val prepacks = prepackItems
            .groupBy(
                keySelector = { ProductCollectionTokenAndState(it.prepackToken, it.state) },
                valueTransform = { ProductOptionTokenAndQuantity(it.optionToken, it.quantity) },
            )
            .asSequence()
            .mapNotNull { convertOrLogAndSkip(it, optionLookup) }
            .map { prepack ->
                // Sort items within the prepack by size order to ensure consistent export order
                prepack.copy(
                    itemTokensAndQuantities = sortPrepackItemsBySize(prepack.itemTokensAndQuantities, optionLookup, product),
                )
            }
            .sortedWith(
                compareBy<SimpleProductCollection> { simpleCollection ->
                    optionLookup.getValue(simpleCollection.itemTokensAndQuantities.first().optionToken.id).getStyleName()
                }
                    .thenBy { prepack ->
                        val smallestSize = optionLookup.getValue(prepack.itemTokensAndQuantities.first().optionToken.id)
                            .variations
                            .first { it.isSize() }
                            .value_
                        product.variationMap!!.entries
                            .first { it.isSize() }
                            .values
                            .indexOf(smallestSize)
                    },
            )
            .toList()

        return convertPrepacksToProductOrOptionData(
            prepacks = prepacks,
            optionLookup = optionLookup,
            product = product,
            combinedAvailableQuantitiesByToken = combinedAvailableQuantitiesByToken,
            customLeadTime = customLeadTime,
        )
    }

    private fun convertPrepacksToProductOrOptionData(
        prepacks: List<SimpleProductCollection>,
        optionLookup: Map<String, ProductOption>,
        product: Product,
        combinedAvailableQuantitiesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        customLeadTime: CustomLeadTimeBounds?,
    ): List<ProductOrOptionData> {
        return prepacks.map { prepack ->
            val option = optionLookup.getValue(prepack.itemTokensAndQuantities.first().optionToken.id)

            val sizeIdx = option.variations.indexOfFirst { it.isSize() }
            val preorderable = getIfValuesAreSame(prepack, optionLookup) { it.orderabilityType == PREORDER }
            productToProductOrOptionDataConverter.convertProduct(product, customLeadTime).copy(
                // use option status column to represent prepack status.
                optionStatus = ProductOrOptionStatus.from(
                    pcState = prepack.productCollectionTokenAndState.collectionState,
                    isSellable = isSellable(prepack, combinedAvailableQuantitiesByToken, product),
                ),
                option1Name = exportOptionName(option.variations, sizeIdx, 0),
                option1Value = exportOptionValue(option.variations, sizeIdx, 0, prepack, optionLookup),
                option2Name = exportOptionName(option.variations, sizeIdx, 1),
                option2Value = exportOptionValue(option.variations, sizeIdx, 1, prepack, optionLookup),
                option3Name = exportOptionName(option.variations, sizeIdx, 2),
                option3Value = exportOptionValue(option.variations, sizeIdx, 2, prepack, optionLookup),
                // Do not export sku, price & image if they do not match across all options in the pack since we do not
                // support importing different sku, prices & images per option in a prepack
                // When re-imported, blank values mean "do not change"
                wholesalePrice = getIfValuesAreSame(prepack, optionLookup) { it.findPrice(USA)?.wholesalePrice },
                retailPrice = getIfValuesAreSame(prepack, optionLookup) { it.findPrice(USA)?.retailPrice },
                optionImage = getIfValuesAreSame(prepack, optionLookup) { it.images.firstOrNull()?.url },
                sku = getIfValuesAreSame(prepack, optionLookup) { it.brandCode },
                canadianRetailPrice = getIfValuesAreSame(prepack, optionLookup) { it.findPrice(CAN)?.retailPrice },
                canadianWholesalePrice = getIfValuesAreSame(prepack, optionLookup) { it.findPrice(CAN)?.wholesalePrice },
                ukRetailPrice = getIfValuesAreSame(prepack, optionLookup) { it.findPrice(GBR)?.retailPrice },
                ukWholesalePrice = getIfValuesAreSame(prepack, optionLookup) { it.findPrice(GBR)?.wholesalePrice },
                euRetailPrice = getIfValuesAreSame(prepack, optionLookup) { it.findPrice(EUROPEAN_UNION)?.retailPrice },
                euWholesalePrice = getIfValuesAreSame(prepack, optionLookup) { it.findPrice(EUROPEAN_UNION)?.wholesalePrice },
                tariffCode = getIfValuesAreSame(prepack, optionLookup) { it.tariffCode },
                /**
                 * Support for sheets prior to selling method and case measurements redesign
                 */
                widthInInches = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.width },
                heightInInches = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.height },
                lengthInInches = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.length },
                weightInPounds = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.weight },
                itemWeight = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.weight },
                itemWeightUnit = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.massUnit },
                itemHeight = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.height },
                itemWidth = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.width },
                itemLength = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.length },
                itemDistanceUnit = getIfValuesAreSame(prepack, optionLookup) { it.measurements?.distanceUnit },
                caseWeight = getIfValuesAreSame(prepack, optionLookup) { it.caseMeasurements?.weight },
                caseWeightUnit = getIfValuesAreSame(prepack, optionLookup) { it.caseMeasurements?.massUnit },
                caseHeight = getIfValuesAreSame(prepack, optionLookup) { it.caseMeasurements?.height },
                caseWidth = getIfValuesAreSame(prepack, optionLookup) { it.caseMeasurements?.width },
                caseLength = getIfValuesAreSame(prepack, optionLookup) { it.caseMeasurements?.length },
                caseDistanceUnit = getIfValuesAreSame(prepack, optionLookup) { it.caseMeasurements?.distanceUnit },
                preorderable = preorderable,
                keepActivePastOrderByDate = if (preorderable == true) {
                    getIfValuesAreSame(prepack, optionLookup) { it.stopSellingAt == null }
                } else {
                    null
                },
                shipByStartDate = getIfValuesAreSame(prepack, optionLookup) {
                    it.expectedShipDate?.let { expectedShipDate -> DateTimes.fromMillis(expectedShipDate) }
                },
                shipByEndDate = getIfValuesAreSame(prepack, optionLookup) { optionLookup ->
                    val expectedShipDate = optionLookup.expectedShipDate
                    val expectedShipWindowDays = optionLookup.expectedShipWindowDays
                    if (expectedShipDate == null || expectedShipWindowDays == null) return@getIfValuesAreSame null

                    DateTimes.fromMillis(expectedShipDate).plusDays(expectedShipWindowDays.toInt())
                },
                orderByDate = getIfValuesAreSame(prepack, optionLookup) {
                    it.stopSellingAt?.let { stopSellingAt -> DateTimes.fromMillis(stopSellingAt) }
                },
            )
        }
    }

    private fun exportOptionName(variations: List<ProductVariation>, sizeIdx: Int, idx: Int): String? {
        val productVariationOptionNames = productVariationOptionNamesProvider.get()
        return if (sizeIdx == idx) {
            productVariationOptionNames.bulkUploaderPrepackOptionName
        } else {
            variations.getOrNull(idx)?.name
        }
    }

    private fun exportOptionValue(
        variations: List<ProductVariation>,
        sizeIdx: Int,
        idx: Int,
        prepack: SimpleProductCollection,
        optionLookup: Map<String, ProductOption>,
    ): String? {
        return if (sizeIdx == idx) {
            prePackToString(prepack, optionLookup)
        } else {
            variations.getOrNull(idx)?.value_
        }
    }

    // convert a prepack to string representation like "1-2-1;S-M-L"
    // Note that this is a convention specific to the bulk uploader and different from the standard prepack representation
    // (e.g. 1-2-1;S-L) that is used as the prepack description (e.g. DbProductCollection#getCustomPrePackDescription)
    // because we list out all of the sizes rather than just the first and last size
    private fun prePackToString(prepack: SimpleProductCollection, optionLookup: Map<String, ProductOption>): String {
        return prepack.itemTokensAndQuantities.joinToString(EN_DASH) { it.quantity.toString() } +
            ";" +
            prepack.itemTokensAndQuantities.joinToString(EN_DASH) { item ->
                optionLookup.getValue(item.optionToken.id).variations.single { it.isSize() }.value_!!
            }
    }

    private fun <T> getIfValuesAreSame(
        prePack: SimpleProductCollection,
        optionLookup: Map<String, ProductOption>,
        fieldExtractor: (ProductOption) -> T?,
    ): T? {
        return prePack.itemTokensAndQuantities
            .asSequence()
            .map { fieldExtractor(optionLookup.getValue(it.optionToken.id)) }
            .distinct()
            .singleOrNull()
    }

    private fun isSellable(
        prepack: SimpleProductCollection,
        combinedAvailableQuantitiesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        product: Product,
    ): Boolean = PrepackSellabilityResolver.isSellable(
        items = prepack.itemTokensAndQuantities.map { item ->
            val available = combinedAvailableQuantitiesByToken[item.optionToken]
            PrepackSellabilityResolver.Item(
                availableUnits = (available as? InventoryQuantity.Quantity)?.quantity,
                quantityPerPack = item.quantity,
            )
        },
        allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
    )

    private data class SimpleProductCollection(
        val productCollectionTokenAndState: ProductCollectionTokenAndState,
        val itemTokensAndQuantities: List<ProductOptionTokenAndQuantity>,
    )

    private data class ProductCollectionTokenAndState(
        val productCollectionToken: Token<PREPACK>,
        val collectionState: ProductCollection.State,
    )

    private data class ProductOptionTokenAndQuantity(
        val optionToken: Token<PRODUCT_OPTION>,
        val quantity: Long,
    )

    /**
     * Sorts prepack items by size order according to the product's variation map.
     * This ensures that sizes are exported in an order which allows them to be re-uploaded (e.g., S-M-L instead of M-S-L).
     */
    private fun sortPrepackItemsBySize(
        items: List<ProductOptionTokenAndQuantity>,
        optionLookup: Map<String, ProductOption>,
        product: Product,
    ): List<ProductOptionTokenAndQuantity> {
        val sizeVariationMap = product.variationMap?.entries?.firstOrNull { it.isSize() }
        if (sizeVariationMap == null) {
            return items
        }

        return items.sortedBy { item ->
            val option = optionLookup[item.optionToken.id]
            val sizeValue = option?.variations?.firstOrNull { it.isSize() }?.value_
            sizeVariationMap.values.indexOf(sizeValue)
        }
    }

    private fun convertOrLogAndSkip(
        mapEntry: Map.Entry<ProductCollectionTokenAndState, List<ProductOptionTokenAndQuantity>>,
        optionLookup: Map<String, ProductOption>,
    ): SimpleProductCollection? {
        val productCollectionToken = mapEntry.key.productCollectionToken
        val collectionState = mapEntry.key.collectionState
        for (productOptionTokenAndQuantity in mapEntry.value) {
            val optionInPrepackToken = productOptionTokenAndQuantity.optionToken

            val invalidPrepackReason = getInvalidPrepackReason(
                optionInPrepackToken,
                optionLookup,
                productCollectionToken,
                collectionState,
            )
            if (invalidPrepackReason != null) {
                logger.error(throwable = UnexportablePrepackException(), message = invalidPrepackReason)
                return null
            }

            // If option does is not found, it's likely deleted. This means the prepack is invalid and should be skipped.
            // This may occur in DRAFT prepacks
            if (optionInPrepackToken.id !in optionLookup) {
                return null
            }
        }

        return SimpleProductCollection(
            ProductCollectionTokenAndState(productCollectionToken, mapEntry.key.collectionState),
            mapEntry.value,
        )
    }

    companion object {
        @VisibleForTesting
        fun getInvalidPrepackReason(
            optionInPrepackToken: Token<PRODUCT_OPTION>,
            optionLookup: Map<String, ProductOption>,
            productCollectionToken: Token<PREPACK>,
            productCollectionState: ProductCollection.State,
        ): String? {
            val option = optionLookup[optionInPrepackToken.id]

            if (option == null && productCollectionState == PUBLISHED) {
                return "Could not export PUBLISHED $productCollectionToken with unknown option token $optionInPrepackToken"
            }

            if (option != null && option.variations.none { it.isSize() }) {
                return "Could not export $productCollectionToken due to $optionInPrepackToken missing Size variation"
            }

            return null
        }

        @VisibleForTesting
        val EXPORTABLE_PREPACK_COLLECTION_STATES = listOf(PUBLISHED)
    }

    private class UnexportablePrepackException : Exception()
}
