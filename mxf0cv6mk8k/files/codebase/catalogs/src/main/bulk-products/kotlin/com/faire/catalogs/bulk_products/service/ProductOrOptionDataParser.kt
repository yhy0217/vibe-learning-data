package com.faire.catalogs.bulk_products.service

import com.faire.address.GeoConstraints.AUS_GEOCONSTRAINT
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.GBR_GEOCONSTRAINT
import com.faire.address.GeoConstraints.MEX_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.AUS_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.CAN_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.EU_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.GBR_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.MEX_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.address.toGeoConstraint
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.ProductTypeLegacyNameMapper
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.errors.service.getWarning
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus.DELETED
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus.DRAFT
import com.faire.catalogs.bulk_products.validators.service.PrepackOptionMismatchValidator
import com.faire.catalogs.bulk_products.validators.service.PrepackSpecValidator
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.nullIfBlank
import com.faire.common.nullIfEmpty
import com.faire.common.runIf
import com.faire.core.money.moneyOf
import com.faire.core.protos.findPrice
import com.faire.core.protos.getPriceGeoConstraintOrNull
import com.faire.core.protos.getStyleName
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.prepack.ProductCollectionDatabaseConstants.EN_DASH
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.product.ProductVariationHelper
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.product.generateVariationMap
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.Measurements
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.columns.EditablePriceColumn.Companion.BLANK
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import misk.scope.ActionScoped
import java.util.Optional

private const val SEMICOLON = ";"
private const val HYPHEN = "-"
private const val PRODUCT_LEVEL_ROW_INDEX = 0

internal class ProductOrOptionDataParser @AssistedInject internal constructor(
    @Assisted private val originalProduct: Product,
    @Assisted private val fileNamesToImages: Map<String, Image>,
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val stringTranslator: StringTranslator,
    private val geoSpecificPricing: GeoSpecificPricing,
    private val productVariationHelper: ProductVariationHelper,
    private val settings: Settings,
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val attributeTokenLookupProvider: AttributeColumnIdentifierToAttributeTokenLookupProvider,
    private val productTypeRenameMapper: ProductTypeLegacyNameMapper,
    productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
    brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val productOptionSorter: ProductOptionSorter,
    private val productCustomizationResolver: ProductCustomizationResolver,
) {
    private data class WarningLog(val rowIndex: Int, val warning: BulkImportError)

    private val productVariationOptionNames = productVariationOptionNamesProvider.get()
    private val originalProductOptions
        get() = originalProduct.options
    private val warnings: MutableList<WarningLog> = mutableListOf()
    private val catalogLocales = brandCatalogLocaleKeyProvider.getActiveBrandCatalogLocales(
        // We should always have access to the brand token
        brandTokenProvider.get().get(),
    )
    private val brandDefaultLocale = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandTokenProvider.get().get())

    data class ParseResult(
        val product: Product,
        val inventoryMapping: Map<String, InventoryQuantity>, // A mapping from option.key() to its inventory quantity
        val prepacks: List<PrePackSpec>,
        val productOptionMapping: Map<String, Int>, // A mapping from option.key() to its row number in the sheet
        val prepackMapping: Map<PrePackSpec, Int>,
        val reducedTaxRate: ReducedTaxRate?, // A product's reduced tax rate, if set
        val productAttributesModified: Boolean,
        val warnings: List<Pair<Int, BulkImportError>>, // warnings generated while processing the chunk. row number -> warning
        val customLeadTimeRange: CustomLeadTimeRange?,
        val existingCustomLeadTimeRange: CustomLeadTimeRange?,
    ) {
        fun hasCustomLeadTimeChanged(): Boolean = customLeadTimeRange != existingCustomLeadTimeRange
    }

    internal data class InternalParseResult(
        val productOptions: List<ProductOption>, // individual product options (excluding ones from prepacks)
        val inventoryMapping: Map<String, InventoryQuantity>, // A mapping from option.key() to its inventory quantity
        val prepacks: List<Pair<PrePackSpec, List<ProductOption>>>, // prepacks and their options
        val productOptionMapping: Map<String, Int>, // A mapping from option.key() to its row number in the sheet
        val prepackMapping: Map<PrePackSpec, Int>,
    )

    fun parse(
        productOrOptionDataList: List<ProductOrOptionData>,
    ): ParseResult {
        val parsedResults = parseRows(
            productOrOptionDataList,
            (0..productOrOptionDataList.size).asSequence(),
        )

        validateResult(parsedResults, productOrOptionDataList.first().noSellingMethod())

        val options = parsedResults.productOptions + mergeOptionsFromPrepacks(parsedResults.prepacks)
        val prepacks = parsedResults.prepacks.asSequence()
            .map { it.first }
            .toList()

        val isExistingProduct = originalProduct.options.isNotEmpty()
        validatePrePackSpecs(prepacks, options)
        validateVariations(originalProductOptions, options)
        val testersErrorKey = ProductOptionTestersRules.mixedTesterStateErrorKey(originalProductOptions, options)
        if (testersErrorKey != null) {
            throw ImportException(stringTranslator.getError(testersErrorKey))
        }

        if (!isExistingProduct && options.any { it.lifecycleState == SOFT_DELETED }) {
            throw ImportException(stringTranslator.getError("xlsx_bulk_uploader.error.cannot_delete_added_option"))
        }

        // Combine with existing product options
        // Reordered to fit the variation map specified order previously configured
        val combinedOptions = ProductOptionMerger.combineWithExistingOptions(
            existingOptions = productOptionSorter.sortedOptionsByVariationMapOrderIfEnabled(originalProduct),
            parsedOptions = options,
        )

        if (combinedOptions.all { it.lifecycleState == SOFT_DELETED }) {
            throw ImportException(stringTranslator.getError("xlsx_bulk_uploader.error.cannot_delete_all_options"))
        }

        val parsedProduct = parseProductWithoutOptions(productOrOptionDataList)
        val optionVariationError = OptionVariationErrorResolver.resolve(combinedOptions, stringTranslator)
        if (optionVariationError != null) throw ImportException(optionVariationError)
        val variationMap = if (originalProduct.variationMap != null) {
            productVariationHelper.patchProductVariationMapEntryImages(
                existingProductVariationMap = originalProduct.variationMap!!,
                newProductVariationMap = combinedOptions.generateVariationMap(),
            )
        } else {
            combinedOptions.generateVariationMap()
        }
        val product = parsedProduct.copy(
            options = combinedOptions,
            variationMap = variationMap,
        )

        val (newProduct, isNoOp) = product.modifyAttributesFromProductOrOptionData(
            productOrOptionDataList.first(),
            settings,
            taxonomyLoader,
            attributeTokenLookupProvider,
        )

        return ParseResult(
            product = newProduct,
            inventoryMapping = parsedResults.inventoryMapping,
            prepacks = prepacks,
            productOptionMapping = parsedResults.productOptionMapping,
            prepackMapping = parsedResults.prepackMapping,
            reducedTaxRate = productOrOptionDataList.first().reducedTaxRate,
            productAttributesModified = !isNoOp,
            warnings = warnings.map { it.rowIndex to it.warning },
            customLeadTimeRange = productOrOptionDataList.first().customLeadTimeRange,
            existingCustomLeadTimeRange = productOrOptionDataList.first().existingCustomLeadTimeRange,
        )
    }

    private fun mergeOptionsFromPrepacks(prepacks: List<Pair<PrePackSpec, List<ProductOption>>>): List<ProductOption> {
        return prepacks.asSequence()
            .flatMap { it.second }
            .groupBy { it.key() }
            .map { (key, options) ->
                fun <T> getIfSame(fieldExtractor: (ProductOption) -> T?): T? {
                    return options.mapNotNullToSet { fieldExtractor(it) }.singleOrNull()
                }

                val existingOption = originalProductOptions.firstOrNull { it.key() == key }

                fun ensureSameMeasurementValuesOrFallbackToExisting(
                    measurement: (ProductOption?) -> Measurements?,
                ): Measurements {
                    val existingOptionMeasurement = measurement(existingOption)
                    return Measurements(
                        weight = getIfSame { measurement(it)?.weight } ?: existingOptionMeasurement?.weight,
                        height = getIfSame { measurement(it)?.height } ?: existingOptionMeasurement?.height,
                        length = getIfSame { measurement(it)?.length } ?: existingOptionMeasurement?.length,
                        width = getIfSame { measurement(it)?.width } ?: existingOptionMeasurement?.width,
                        distanceUnit = getIfSame { measurement(it)?.distanceUnit }
                            ?: existingOptionMeasurement?.distanceUnit,
                        massUnit = getIfSame { measurement(it)?.massUnit } ?: existingOptionMeasurement?.massUnit,
                    )
                }
                // options with the same key from different prepacks
                // the fallback to existing option here is in case none of the option has that field set (i.e. size == 0)
                // because all prepacks of the product have that field different.
                val firstOption = options.first()
                firstOption.copy(
                    brandCode = getIfSame { it.brandCode?.nullIfEmpty() } ?: existingOption?.brandCode,
                    gtin = getIfSame { it.gtin } ?: existingOption?.gtin,
                    prices = firstOption.prices
                        .mapNotNull { price ->
                            getIfSame { option ->
                                option.findPrice(price.getPriceGeoConstraintOrNull()!!)
                                    ?.takeIf { it.retailPrice != null && it.wholesalePrice != null }
                            } ?: existingOption?.findPrice(price.getPriceGeoConstraintOrNull()!!)
                        },
                    images = getIfSame { it.images } ?: existingOption?.images ?: listOf(),
                    tariffCode = getIfSame { it.tariffCode?.nullIfBlank() } ?: existingOption?.tariffCode,
                    /**
                     * For older spreadsheets without selling method and item measurements,
                     * only take if units are specified. In the new sheet version with selling methods,
                     * [com.faire.catalogs.bulk_products.validators.service.MeasurementsValidator] will force the units
                     * to be specified
                     */
                    measurements = ensureSameMeasurementValuesOrFallbackToExisting { it?.measurements }
                        .takeIf { it.distanceUnit != null || it.massUnit != null },
                    caseMeasurements = ensureSameMeasurementValuesOrFallbackToExisting { it?.caseMeasurements },
                    orderabilityType = getIfSame { it.orderabilityType } ?: existingOption?.orderabilityType,
                    expectedShipDate = getIfSame { it.expectedShipDate } ?: existingOption?.expectedShipDate,
                    expectedShipWindowDays = getIfSame { it.expectedShipWindowDays }
                        ?: existingOption?.expectedShipWindowDays,
                    stopSellingAt = getIfSame { it.stopSellingAt } ?: existingOption?.stopSellingAt,
                )
            }
    }

    // Since option images are optional, we don't need to err out if it's missing
    private fun getOptionImage(productOrOptionData: ProductOrOptionData, key: String): List<Image> {
        val optionImage = productOrOptionData.optionImage

        val previousOption = originalProductOptions.singleOrNull { it.key() == key }

        return when {
            // Add: only set an option image when the Option Image column has a value.
            previousOption == null && !optionImage.isNullOrBlank() -> {
                listOfNotNull(fileNamesToImages[optionImage]?.copy(sequence = 0L))
            }
            previousOption == null -> listOf()
            // Edit
            optionImage.isNullOrBlank() -> previousOption.images
            else -> {
                val newImage = previousOption.images.firstOrNull { it.url == optionImage } ?: fileNamesToImages[optionImage]
                return if (newImage == null) {
                    previousOption.images
                } else {
                    listOf(newImage)
                }
            }
        }
    }

    private fun toProductOptionInventory(productOrOptionData: ProductOrOptionData, rowIndex: Int): InventoryQuantity {
        // if inventory has changed while the sheet is being edited, give a warning
        val isUpdatingInventoryUnits = productOrOptionData.inventoryOriginal != productOrOptionData.inventory
        val inventoryUnitsChanged = productOrOptionData.existingBrandManagedOnHandQuantity?.asNullableLong?.toInt() !=
            productOrOptionData.inventoryOriginal

        if (isUpdatingInventoryUnits && inventoryUnitsChanged) {
            warnings.add(
                WarningLog(
                    rowIndex,
                    stringTranslator.getWarning("xlsx_bulk_uploader.warning.inventory_change"),
                ),
            )
        }

        return if (isUpdatingInventoryUnits) {
            InventoryQuantity.fromNullableLong(productOrOptionData.inventory?.toLong())
        } else {
            productOrOptionData.existingBrandManagedOnHandQuantity ?: InventoryQuantity.Untracked
        }
    }

    // Remember to also change `combineWithExistingOptions`
    private fun toProductOption(
        productOrOptionData: ProductOrOptionData,
        rowIndex: Int,
        key: String = productOrOptionData.key(),
    ): ProductOption {
        val existingOption = productOrOptionData.getExistingOption(key)
        val usaProductOptionPrice = getProductOptionPriceForCountry(productOrOptionData, key, USA_PRICE_GEOCONSTRAINT)
        val mexicanProductOptionPrice = getProductOptionPriceForCountry(productOrOptionData, key, MEX_PRICE_GEOCONSTRAINT)

        if (
            !productOrOptionData.noSellingMethod() &&
            productOrOptionData.getSellingMethod() == SellingMethod.BY_THE_CASE &&
            productOrOptionData.caseQuantity == 1
        ) {
            warnings.add(
                WarningLog(
                    rowIndex,
                    stringTranslator.getWarning("xlsx_bulk_uploader.warning.by_the_case_converted_to_by_the_item"),
                ),
            )
        }

        val productOption = ProductOption(
            lifecycleState = productOrOptionData.optionStatus?.toLifecycleState() ?: Product.LifecycleState.PUBLISHED,
            brandCode = productOrOptionData.sku?.nullIfBlank(),
            gtin = productOrOptionData.gtinCode?.nullIfBlank(),
            wholesalePriceCents = usaProductOptionPrice?.wholesalePrice?.amountCents, // null if no USD price set
            retailPriceCents = usaProductOptionPrice?.retailPrice?.amountCents, // null if no USD price set
            prices = listOfNotNull(
                usaProductOptionPrice,
                getProductOptionPriceForCountry(productOrOptionData, key, CAN_PRICE_GEOCONSTRAINT),
                getProductOptionPriceForCountry(productOrOptionData, key, GBR_PRICE_GEOCONSTRAINT),
                getProductOptionPriceForCountry(productOrOptionData, key, EU_PRICE_GEOCONSTRAINT),
                getProductOptionPriceForCountry(productOrOptionData, key, AUS_PRICE_GEOCONSTRAINT),
                mexicanProductOptionPrice,
            ),
            variations = productOrOptionData.getVariations(),
            images = getOptionImage(productOrOptionData, key),
            hasTesters = ProductOptionTestersRules.hasTesters(
                testerPrice = productOrOptionData.testerPrice,
                canadianTesterPrice = productOrOptionData.canadianTesterPrice,
                ukTesterPrice = productOrOptionData.ukTesterPrice,
                euTesterPrice = productOrOptionData.euTesterPrice,
                australianTesterPrice = productOrOptionData.australianTesterPrice,
                mexicanTesterPrice = productOrOptionData.mexicanTesterPrice,
                existingHasTesters = existingOption?.hasTesters,
            ),
            tariffCode = (productOrOptionData.tariffCode ?: existingOption?.tariffCode)
                .runIf(existingOption?.tariffCode == null) { this?.nullIfEmpty() },
            measurements = productOrOptionData.itemMeasurements(),
            caseMeasurements = productOrOptionData.caseMeasurements(),
            backorderedUntilDate = productOrOptionData.restockDate?.millis,
        )
        return ProductOptionOrderabilityApplier.applyOrderability(
            productOption = productOption,
            preorderable = productOrOptionData.preorderable,
            shipByStartDate = productOrOptionData.shipByStartDate,
            shipByEndDate = productOrOptionData.shipByEndDate,
            orderByDate = productOrOptionData.orderByDate,
            keepActivePastOrderByDate = productOrOptionData.keepActivePastOrderByDate,
        )
    }

    private fun handleProductOptionRow(
        productOrOptionData: ProductOrOptionData,
        index: Int,
    ): InternalParseResult {
        val productOption = toProductOption(productOrOptionData, index)
        val inventoryQuantity = toProductOptionInventory(productOrOptionData, index)

        val translationOverrideLocales = productOrOptionData.productTranslationOverrides.mapToSet { it.localeKey }
        val invalidLocales = translationOverrideLocales - catalogLocales

        if (invalidLocales.isNotEmpty()) {
            warnings.add(
                WarningLog(
                    rowIndex = index,
                    warning = stringTranslator.getWarning(
                        "xlsx_bulk_uploader.warning.translation_override_locales_must_be_catalog_locales",
                        mapOf("count" to invalidLocales.size),
                    ),
                ),
            )
        }

        val defaultLocale = localeKeyProvider.get()

        val nonDefaultCatalogLocales = catalogLocales - defaultLocale
        val shouldWarnForName = originalProduct.name != productOrOptionData.name
            && nonDefaultCatalogLocales.any { locale ->
                overrideForFieldNameAndLocaleHasNotChanged(
                    productOrOptionData = productOrOptionData,
                    fieldName = "NAME",
                    localeKey = locale,
                )
            }
        val shouldWarnForDescription = originalProduct.description != productOrOptionData.description
            && nonDefaultCatalogLocales.any { locale ->
                overrideForFieldNameAndLocaleHasNotChanged(
                    productOrOptionData = productOrOptionData,
                    fieldName = "DESCRIPTION",
                    localeKey = locale,
                )
            }
        if (shouldWarnForName || shouldWarnForDescription) {
            val warning = stringTranslator.getWarning(
                "xlsx_bulk_uploader.warning.translation_override_updated_for_default_locale_but_not_for_other_locales",
            )
            warnings.add(WarningLog(rowIndex = index, warning = warning))
        }

        return InternalParseResult(
            productOptions = listOf(productOption),
            inventoryMapping = mapOf(productOption.key() to inventoryQuantity),
            prepacks = listOf(),
            productOptionMapping = mapOf(productOption.key() to index),
            prepackMapping = mapOf(),
        )
    }

    private fun overrideForFieldNameAndLocaleHasNotChanged(
        productOrOptionData: ProductOrOptionData,
        fieldName: String,
        localeKey: LocaleKey,
    ): Boolean {
        val fieldValueForNewOverride = productOrOptionData
            .getProductTranslationOverride(fieldName = fieldName, localeKey = localeKey)?.value

        val fieldValueForOriginalOverride = originalProduct.translationOverrides.singleOrNull {
            it.fieldName == fieldName && it.locale == localeKey.toProto()
        }?.fieldValue

        return (fieldValueForNewOverride == fieldValueForOriginalOverride)
    }

    private fun handleMultipleValuesRow(
        productOrOptionData: ProductOrOptionData,
        index: Int,
    ): InternalParseResult {
        val multiOptionValueExpander = productOrOptionData
            .getMultipleValueOptionValues(productVariationOptionNames)!!

        // When a option name has the |Multiple suffix, we want to expand each of the values in the comma-separated
        // list to its own option, copying all other fields from the row
        val expandedList = multiOptionValueExpander.optionValues().map { optionValue ->
            multiOptionValueExpander.copyFunc(
                productOrOptionData,
                ProductOptionData(
                    name = productVariationOptionNames
                        .removeMultipleOptionNameSuffix(multiOptionValueExpander.optionName),
                    value = optionValue.trim(),
                ),
            )
        }

        return parseRows(expandedList, generateSequence { index })
    }

    // Return list of ProductOptions in the prepack and pack description in the #-#-#-#; size-size-size-size format
    // that will be used to create the prepack once the options are created
    private fun handlePrepackRow(
        productOrOptionData: ProductOrOptionData,
        index: Int,
    ): InternalParseResult {
        // We should have ensured this is a prepack row before entering this function
        val sizeValue = productOrOptionData.getPrePackSizeValue(productVariationOptionNames)!!

        val parts = sizeValue.split(SEMICOLON)
        if (parts.size != 2) {
            throw ProductOrOptionDataPrePackException(
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.invalid_prepack_syntax",
                    sizeValue,
                    productVariationOptionNames.bulkUploaderPrepackOptionName,
                ),
            )
        }

        val quantityStrings = parts[0].split(EN_DASH, HYPHEN).map { it.trim() }
        val sizes = parts[1].split(EN_DASH, HYPHEN).map { it.trim() }
        if (quantityStrings.size != sizes.size) {
            throw ProductOrOptionDataPrePackException(
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.invalid_prepack_syntax",
                    sizeValue,
                    productVariationOptionNames.bulkUploaderPrepackOptionName,
                ),
            )
        }

        val quantities = try {
            quantityStrings.map { it.toLong() }
        } catch (e: NumberFormatException) {
            throw ProductOrOptionDataPrePackException(
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.invalid_prepack_syntax",
                    sizeValue,
                    productVariationOptionNames.bulkUploaderPrepackOptionName,
                ),
            )
        }

        val variations = productOrOptionData.getVariations()

        val prePackSpec = PrePackSpec(
            styleName = variations
                .filter { variation ->
                    !productVariationOptionNames.normalizesTo(
                        variation.name,
                        productVariationOptionNames.bulkUploaderPrepackOptionName,
                    )
                }
                .getStyleName(),
            sizesAndQuantities = quantities.mapIndexed { idx, quantity ->
                SizeAndQuantity(
                    sizeValue = sizes[idx],
                    quantity = quantity,
                )
            },
            status = productOrOptionData.optionStatus,
        )

        val productOptions = sizes.map { size ->
            // Create product variations but swap out the "Size|Prepack" option value
            // that represents the sizes and ratios in a prepack with a single "Size" value that is part of the pack
            val optionVariations = variations.map { variation ->
                if (productVariationOptionNames.normalizesTo(
                        variation.name,
                        productVariationOptionNames.bulkUploaderPrepackOptionName,
                    )
                ) {
                    variation.copy(name = productVariationOptionNames.bulkUploaderSizeOptionName.capitalize(), value_ = size)
                } else {
                    variation
                }
            }
            val key = optionVariations.joinToString(VARIATION_SEPARATOR) { it.value_!! }
            val existingOption = productOrOptionData.getExistingOption(key)

            toProductOption(productOrOptionData, index, key).copy(
                lifecycleState = existingOption?.lifecycleState ?: Product.LifecycleState.PUBLISHED,
                variations = optionVariations,
                brandCode = productOrOptionData.sku ?: existingOption?.brandCode,
            )
        }

        return InternalParseResult(
            productOptions = listOf(),
            inventoryMapping = mapOf(),
            prepacks = listOf(prePackSpec to productOptions),
            productOptionMapping = productOptions.associate { it.key() to index },
            prepackMapping = mapOf(prePackSpec to index),
        )
    }

    private fun parseRow(
        productOrOptionData: ProductOrOptionData,
        index: Int,
    ): InternalParseResult {
        return when {
            // Handle |Multiple syntax
            productOrOptionData.getMultipleValueOptionValues(productVariationOptionNames) != null -> {
                handleMultipleValuesRow(productOrOptionData, index)
            }
            // Handle |Prepack syntax
            productOrOptionData.getPrePackSizeValue(productVariationOptionNames) != null -> {
                handlePrepackRow(productOrOptionData, index)
            }
            else -> {
                handleProductOptionRow(productOrOptionData, index)
            }
        }
    }

    private fun validateResult(parseResult: InternalParseResult, withoutSellingMethodColumn: Boolean) {
        val optionsInPrepacks = parseResult.prepacks.asSequence()
            .flatMap { it.second }
            .groupBy { it.key() }
        val optionsInActivePrepacks = parseResult.prepacks.asSequence()
            .filter { it.first.status == null || it.first.status == ProductOrOptionStatus.PUBLISHED }
            .flatMap { it.second }
            .groupBy { it.key() }

        val optionKeysWithMismatchedPrices = optionsInPrepacks.asSequence()
            .filter { options ->
                options.value.mapNotNullToSet { it.findPrice(USA)?.wholesalePrice }.size > 1 ||
                    options.value.mapNotNullToSet { it.findPrice(USA)?.retailPrice }.size > 1 ||
                    options.value.first().prices.any { price ->
                        options.value.mapNotNullToSet { option ->
                            option.findPrice(price.getPriceGeoConstraintOrNull()!!)?.wholesalePrice
                        }.size > 1 ||
                            options.value.mapNotNullToSet { option ->
                                option.findPrice(price.getPriceGeoConstraintOrNull()!!)?.retailPrice
                            }.size > 1
                    }
            }
            .map { it.key }
            .toList()

        if (optionKeysWithMismatchedPrices.isNotEmpty()) {
            throw ProductOrOptionDataPrePackException(
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_prices",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedPrices),
                ),
            )
        }

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_skus",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.brandCode?.nullIfEmpty() },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_tariff_codes",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.tariffCode?.nullIfEmpty() },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    if (withoutSellingMethodColumn) {
                        "xlsx_bulk_uploader.error.prepack_options_mismatched_weights"
                    } else {
                        "xlsx_bulk_uploader.error.prepack_options_mismatched_item_weights"
                    },
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.measurements?.weight },
        )

        // no need to check for selling method column because old design hardcoded the same weight unit to be pounds
        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_item_weight_units",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.measurements?.massUnit },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    if (withoutSellingMethodColumn) {
                        "xlsx_bulk_uploader.error.prepack_options_mismatched_heights"
                    } else {
                        "xlsx_bulk_uploader.error.prepack_options_mismatched_item_heights"
                    },
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.measurements?.height },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    if (withoutSellingMethodColumn) {
                        "xlsx_bulk_uploader.error.prepack_options_mismatched_lengths"
                    } else {
                        "xlsx_bulk_uploader.error.prepack_options_mismatched_item_lengths"
                    },
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.measurements?.length },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    if (withoutSellingMethodColumn) {
                        "xlsx_bulk_uploader.error.prepack_options_mismatched_widths"
                    } else {
                        "xlsx_bulk_uploader.error.prepack_options_mismatched_item_widths"
                    },
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.measurements?.width },
        )

        // no need to check for selling method column because old design hardcoded the dimensions unit to be inches
        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_item_dimension_units",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.measurements?.distanceUnit },
        )

        validateNoMismatchedCaseMeasurements(optionsInPrepacks)

        val duplicated = parseResult.productOptions.asSequence()
            .mapToSet { it.key() }
            .intersect(optionsInActivePrepacks.keys)
        if (duplicated.isNotEmpty()) {
            throw ProductOrOptionDataPrePackException(
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_duplicated",
                    stringTranslator.concatenateListWithAnd(duplicated.toList()),
                ),
            )
        }
    }

    /**
     * Used to check if the values of options with the same key used across prepacks are different
     */
    private fun <T> validateNoMismatchedValue(
        optionsInPrepacks: Map<String, List<ProductOption>>,
        localizedErrorFunc: (List<String>) -> BulkImportError,
        valueExtractor: (ProductOption) -> T?,
    ) {
        val optionKeysWithMismatchedValues = PrepackOptionMismatchValidator.findKeysWithMismatched(
            optionsInPrepacks = optionsInPrepacks,
            valueExtractor = valueExtractor,
        )

        if (optionKeysWithMismatchedValues.isNotEmpty()) {
            throw ProductOrOptionDataPrePackException(error = localizedErrorFunc(optionKeysWithMismatchedValues))
        }
    }

    private fun validateNoMismatchedCaseMeasurements(
        optionsInPrepacks: Map<String, List<ProductOption>>,
    ) {
        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_case_weights",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.caseMeasurements?.weight },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_case_weight_units",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.caseMeasurements?.massUnit },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_case_widths",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.caseMeasurements?.width },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_case_lengths",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.caseMeasurements?.length },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_case_heights",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.caseMeasurements?.height },
        )

        validateNoMismatchedValue(
            optionsInPrepacks = optionsInPrepacks,
            localizedErrorFunc = { optionKeysWithMismatchedValues ->
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_options_mismatched_case_dimension_units",
                    stringTranslator.concatenateListWithAnd(optionKeysWithMismatchedValues),
                )
            },
            valueExtractor = { it.caseMeasurements?.distanceUnit },
        )
    }

    private fun parseRows(
        productOrOptionDataList: List<ProductOrOptionData>,
        indices: Sequence<Int>,
    ): InternalParseResult {
        val indexIterator = indices.iterator()
        val parsedResults = productOrOptionDataList.asSequence()
            .map { parseRow(it, indexIterator.next()) }
            .toList()
        val productOptions = parsedResults.asSequence()
            .flatMap { it.productOptions }
            .toList()

        return InternalParseResult(
            productOptions = productOptions,
            inventoryMapping = parsedResults.asSequence()
                .flatMap { parsedResult ->
                    parsedResult.inventoryMapping.asSequence().map { it.toPair() }
                }
                .toMap(),
            prepacks = parsedResults.asSequence()
                .flatMap { it.prepacks }
                .toList(),
            productOptionMapping = parsedResults.asSequence()
                .flatMap { it.productOptionMapping.entries.asSequence() }
                .groupBy { it.key }
                .mapValues { it.value.first().value },
            prepackMapping = parsedResults.asSequence()
                .flatMap { it.prepackMapping.entries.asSequence() }
                .groupBy { it.key }
                .mapValues { it.value.first().value },
        )
    }

    private fun parseProductWithoutOptions(
        productOrOptionDataList: List<ProductOrOptionData>,
    ): Product {
        // Use first() for all values that should be the same across options
        val productOrOptionData = productOrOptionDataList.first()
        val productStatus = productOrOptionDataList.firstOrNull { it.status != DELETED }?.status
            ?: productOrOptionData.status
        val caseQuantity = productOrOptionData.caseQuantity?.toLong()
        val resolvedCustomizations = productCustomizationResolver.resolve(
            existingProduct = originalProduct,
            productOrOptionData = productOrOptionData,
        )

        return originalProduct
            .copy(
                name = productOrOptionData.name,
                description = productOrOptionData.description,
                taxonomyType = parseTaxonomyType(productOrOptionData, PRODUCT_LEVEL_ROW_INDEX),
                lifecycleState = productStatus?.toLifecycleState() ?: Product.LifecycleState.PUBLISHED,
                images = getProductImages(productOrOptionDataList),
                madeInCountry = productOrOptionData.madeInCountry?.iso3166alpha3?.name,

                preorderable = originalProduct.preorderable,
                expectedShipDate = originalProduct.expectedShipDate,
                expectedShipWindowDays = originalProduct.expectedShipWindowDays,
                keepActivePastOrderByDate = originalProduct.keepActivePastOrderByDate,
                orderByDate = originalProduct.orderByDate,

                testerPriceCents = productOrOptionData.testerPrice?.takeIf { it != BLANK }?.amountCents,
                testerPrice = productOrOptionData.testerPrice?.takeIf { it != BLANK },
                testerPrices = listOfNotNull(
                    productOrOptionData.testerPrice
                        ?.takeIf { it != BLANK }
                        ?.let { ProductTesterPrice(USA_GEOCONSTRAINT, it) },
                    productOrOptionData.canadianTesterPrice
                        ?.takeIf { it != BLANK }
                        ?.let { ProductTesterPrice(CAN_GEOCONSTRAINT, it) },
                    productOrOptionData.ukTesterPrice
                        ?.takeIf { it != BLANK }
                        ?.let { ProductTesterPrice(GBR_GEOCONSTRAINT, it) },
                    productOrOptionData.euTesterPrice
                        ?.takeIf { it != BLANK }
                        ?.let { ProductTesterPrice(EU_GEOCONSTRAINT, it) },
                    productOrOptionData.australianTesterPrice
                        ?.takeIf { it != BLANK }
                        ?.let { ProductTesterPrice(AUS_GEOCONSTRAINT, it) },
                    productOrOptionData.mexicanTesterPrice
                        ?.takeIf { it != BLANK }
                        ?.let { ProductTesterPrice(MEX_GEOCONSTRAINT, it) },
                ),
                customizations = resolvedCustomizations.customizations,
                customizationsV2 = resolvedCustomizations.customizationsV2,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock(productOrOptionData),
                translationOverrides = TranslationOverridesResolver.resolve(
                    uploadedOverrides = productOrOptionData.productTranslationOverrides,
                    catalogLocales = catalogLocales,
                    existingOverrides = originalProduct.translationOverrides,
                ),
            )
            .let { product ->
                ProductCaseSizeAndMoqApplier.setCaseSizeAndMoq(
                    product = product,
                    productOrOptionData = productOrOptionData,
                    caseQuantity = caseQuantity,
                )
            }
    }

    private fun parseTaxonomyType(productOrOptionData: ProductOrOptionData, rowIndex: Int): TaxonomyType? {
        val localeKey = localeKeyProvider.get()

        if (productOrOptionData.productType.isNullOrBlank() &&
            productOrOptionData.cleanProductType.isNullOrBlank() &&
            productOrOptionData.targetCustomer.isNullOrBlank()
        ) {
            return null
        }

        val taxonomyTypeToken = productOrOptionData.productType?.let {
            productTypeRenameMapper.getTaxonomyTokenOrNull(localeKey, it)
        }

        return if (taxonomyTypeToken != null) {
            TaxonomyType(
                token = taxonomyTypeToken.id,
            )
        } else {
            val taxonomyType = taxonomyLoader.getFullyQualifiedTaxonomyTypeOrNull(
                taxonomyType = TaxonomyType(
                    name = productOrOptionData.productType,
                    cleanName = productOrOptionData.cleanProductType,
                    targetCustomerDisplayName = productOrOptionData.targetCustomer,
                ),
                localeKey = brandDefaultLocale,
            )

            // In Single Product Editor, taxonomy types are **required** to be specified. However, for all other surface
            // areas, they are optional. Thus, this is a _warning_ rather than an error.
            if (taxonomyType == null) {
                warnings.add(
                    WarningLog(
                        rowIndex = rowIndex,
                        warning = stringTranslator.getWarning("xlsx_bulk_uploader.warning.no_taxonomy_type"),
                    ),
                )
            }

            taxonomyType
        }
    }

    private fun validateVariations(existingOptions: List<ProductOption>, newOptions: List<ProductOption>) {
        if (existingOptions.isEmpty()) return // nothing to check if the product is new.

        val undeletedOptions = newOptions.filter { it.lifecycleState != SOFT_DELETED }
        val importedVariationNamesSet = undeletedOptions.mapToSet { option -> option.variations.map { it.name!! } }
        // variation names must be the same for an existing product
        val existingVariationNames = existingOptions.first().variations.map { it.name!! }
        val combinedVariationNames = listOf(existingVariationNames) + importedVariationNamesSet

        if (combinedVariationNames.toSet().size == 1) return

        when {
            // If when we ignore orders of the option names and they are all the same, it means the ordering is not consistent
            combinedVariationNames.asSequence().mapToSet { it.toSet() }.size == 1 -> {
                throw ImportException(stringTranslator.getError("xlsx_bulk_uploader.error.cannot_reorder_options"))
            }
            // If they don't have the same number of variations, it means variations are either added or removed
            combinedVariationNames.asSequence().mapToSet { it.size }.size != 1 -> {
                // Bulk uploader does not support adding or removing variations because it would essentially have to delete
                // the existing options and create new ones. This would be a poor experience for users with those options
                // in their cart, etc.
                // The wording on the message specifically mentions option names and not variations because users were
                // confused by "variations", but should understand "option names" because it references a column.
                throw ImportException(stringTranslator.getError("xlsx_bulk_uploader.error.cannot_add_or_remove_options"))
            }
            // Otherwise, the name of some variation is edited.
            else -> {
                throw ImportException(stringTranslator.getError("xlsx_bulk_uploader.error.cannot_modify_options"))
            }
        }
    }

    private fun priceColumnPrefix(priceGeoConstraint: PriceGeoConstraint): String = when (priceGeoConstraint) {
        USA_PRICE_GEOCONSTRAINT -> "USD"
        CAN_PRICE_GEOCONSTRAINT -> "CAD"
        GBR_PRICE_GEOCONSTRAINT -> "GBR"
        EU_PRICE_GEOCONSTRAINT -> "EUR"
        AUS_PRICE_GEOCONSTRAINT -> "AUD"
        MEX_PRICE_GEOCONSTRAINT -> "MXN"
        else -> throw IllegalArgumentException("No price columns for $priceGeoConstraint")
    }

    private fun getProductOptionPriceForCountry(
        productOrOptionData: ProductOrOptionData,
        key: String,
        priceGeoConstraint: PriceGeoConstraint,
    ): ProductOption.Price? {
        val existingPrice = productOrOptionData.getExistingOption(key)?.findPrice(priceGeoConstraint)

        // Only in prepacks do we want to treat BLANK entry as if the column does not exist.
        if (productOrOptionData.getPrePackSizeValue(productVariationOptionNames) != null) {
            return getProductOptionPriceForPrepack(productOrOptionData, existingPrice, priceGeoConstraint)
        }

        // Prices can only be null if they were never set on existingOption or if import is missing price columns while
        // also creating product options. Both cases should be treated the same as BLANK (unset price)
        val pricesForCountry = productOrOptionData.getPricesForCountry(priceGeoConstraint)
        val (newWholesalePrice, newRetailPrice) = pricesForCountry
            .let { (wholesalePrice, retailPrice) -> Pair(wholesalePrice ?: BLANK, retailPrice ?: BLANK) }

        // Both price columns should either be blank or set for non-draft products
        // Draft products may have retail and wholesale price set/unset independently
        if (productOrOptionData.status != DRAFT && pricesForCountry.isOneSided()) {
            throw ImportException(
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.need_both_country_price_columns",
                    priceColumnPrefix(priceGeoConstraint),
                ),
            )
        }

        // If both price cells are blank, return null to clear the price for the provided geoConstraint
        if (newWholesalePrice == BLANK && newRetailPrice == BLANK) {
            return null
        }

        // Blank implies unset, at this point both prices are not BLANK
        // A partial price (i.e having just retail or wholesale price defined) is expressed by the missing price
        // have amountCents zeroed out
        val currencyUnit = geoSpecificPricing.getCurrencyForPriceGeoConstraint(priceGeoConstraint)!!
        val wholesalePrice = moneyOf(
            amount = newWholesalePrice.amountCents.takeIf { newWholesalePrice != BLANK } ?: 0L,
            currency = currencyUnit,
        )
        val retailPrice = moneyOf(
            amount = newRetailPrice.amountCents.takeIf { newRetailPrice != BLANK } ?: 0L,
            currency = currencyUnit,
        )

        return ProductOption.Price(
            wholesalePrice = wholesalePrice,
            retailPrice = retailPrice,
            geoConstraint = priceGeoConstraint.toGeoConstraint(),
        )
    }

    private fun getProductOptionPriceForPrepack(
        productOrOptionData: ProductOrOptionData,
        existingPrice: ProductOption.Price?,
        priceGeoConstraint: PriceGeoConstraint,
    ): ProductOption.Price? {
        requireNotNull(productOrOptionData.getPrePackSizeValue(productVariationOptionNames)) { "Must be prepack" }
        val (newWholesalePrice, newRetailPrice) = productOrOptionData.getPricesForCountry(priceGeoConstraint)
            .let { (wholesalePrice, retailPrice) ->
                Pair(wholesalePrice?.takeUnless { it == BLANK }, retailPrice?.takeUnless { it == BLANK })
            }

        // Blank on create implies don't set
        if (newWholesalePrice == null && newRetailPrice == null && existingPrice == null) return null

        // If missing wholesale/retail price then fallback to original price (or 0 if new product)
        val currencyUnit = geoSpecificPricing.getCurrencyForPriceGeoConstraint(priceGeoConstraint)!!
        val wholesalePrice = moneyOf(
            amount = newWholesalePrice?.amountCents ?: existingPrice?.wholesalePrice?.amountCents ?: 0L,
            currency = currencyUnit,
        )
        val retailPrice = moneyOf(
            amount = newRetailPrice?.amountCents ?: existingPrice?.retailPrice?.amountCents ?: 0L,
            currency = currencyUnit,
        )

        return ProductOption.Price(
            wholesalePrice = wholesalePrice,
            retailPrice = retailPrice,
            geoConstraint = priceGeoConstraint.toGeoConstraint(),
        )
    }

    private fun validatePrePackSpecs(
        prePackSpecs: List<PrePackSpec>,
        productOptions: List<ProductOption>,
    ) {
        val error = PrepackSpecValidator.validate(prePackSpecs, productOptions) ?: return
        throw ProductOrOptionDataPrePackException(
            when (error) {
                is PrepackSpecValidator.Error.DuplicateKeys -> stringTranslator.getError(
                    "xlsx_bulk_uploader.error.duplicate_prepack_rows",
                    error.keys.joinToString(", "),
                )
                is PrepackSpecValidator.Error.MissingContinuousSizes -> stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepack_must_have_continuous_sizes",
                    error.prepackKey,
                    error.availableSizes,
                )
                is PrepackSpecValidator.Error.SizeOrderDisagrees -> stringTranslator.getError(
                    "xlsx_bulk_uploader.error.prepacks_disagree_size_order",
                    error.prepackKey,
                    error.otherPrepackKey,
                )
            },
        )
    }

    private fun getProductImages(productOrOptionDataList: List<ProductOrOptionData>): List<Image> {
        val images = productOrOptionDataList.asSequence()
            .flatMap { productOrOptionData ->
                productOrOptionData.productImages.asSequence() + sequenceOf(productOrOptionData.optionImage)
            }
            .filterNotNull()
            .filter { it.isNotBlank() }
            .distinct()
            .toList()

        return fixAndSetHeroImage(mergeImagesFromSheetAndOriginalProduct(images))
    }

    private fun mergeImagesFromSheetAndOriginalProduct(imagesFromSheet: List<String>): List<Image> {
        val productImages = mutableListOf<Image>()
        val productImagesSet = mutableSetOf<Image>()

        for (imageName in imagesFromSheet) {
            val image = fileNamesToImages[imageName]

            if (image != null && productImagesSet.add(image)) {
                productImages.add(image)
            }
        }

        return productImages
    }

    private fun allowSalesWhenOutOfStock(
        productOrOptionData: ProductOrOptionData,
    ): Boolean = productOrOptionData.continueSellingWhenOutOfStock ?: false

    interface Factory {
        fun create(
            originalProduct: Product,
            fileNamesToImages: Map<String, Image>,
        ): ProductOrOptionDataParser
    }
}

// Returns a list of images with the HERO image being first. Ensures HERO image has sequence 0
private fun fixAndSetHeroImage(images: List<Image>): List<Image> {
    val heroImage = images.firstOrNull { it.type == Image.Type.HERO }
        ?: images.firstOrNull()

    if (heroImage == null) {
        return listOf()
    }

    val fixedHeroImage = heroImage.copy(sequence = 0, type = Image.Type.HERO)
    // Force non-hero images to PRODUCT type. This both deduplicates stale HERO images
    // (avoiding the [HERO, HERO] payload that fails validateHeroImageCount) and aligns
    // bulk-uploader output with the rest of the codebase, where non-hero product images
    // are typed PRODUCT (see ProductConverter for the CSV import).
    val remainingImages = images.minusElement(heroImage)
        .mapIndexed { index, image -> image.copy(sequence = index + 1L, type = Image.Type.PRODUCT) }
    return listOf(fixedHeroImage) + remainingImages
}
