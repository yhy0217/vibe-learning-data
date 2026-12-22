package com.faire.catalogs.bulk_products.service

import com.faire.address.Country
import com.faire.address.PriceGeoConstraints.AUS_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.CAN_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.EU_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.GBR_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.MEX_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.common.DateTimes
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.protos.findPrice
import com.faire.core.protos.weight
import com.faire.localization.LocaleKey
import com.faire.prepack.ProductCollectionDatabaseConstants.EN_DASH
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.product.ProductVariationOptionNames
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductInformation.FieldName.BEAUTY_AND_WELLNESS_INGREDIENTS
import com.faire.proto.data.ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3.AUS
import com.faire.proto.iso3166.ISO3166Alpha3.CAN
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.MEX
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.taxonomy.TaxonomyCoreSettings.PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditablePriceColumn
import org.joda.time.DateTime

private const val SEMICOLON = ";"

internal data class ProductOrOptionData(
    var existingProduct: Product? = null,
    private var existingProductOption: ProductOption? = null,
    var existingBrandManagedOnHandQuantity: InventoryQuantity? = null,
    var brandToken: Token<BRAND>? = null,
    var token: String? = null,
    var status: ProductOrOptionStatus? = null,
    var sheetStatus: ProductOrOptionStatus? = status,
    var optionStatus: ProductOrOptionStatus? = null,
    var sku: String? = null,
    var gtinCode: String? = null,
    var fulfillmentBarcode: String? = null,
    var name: String? = null,
    var productType: String? = null,
    var cleanProductType: String? = null,
    var targetCustomer: String? = null,
    var description: String? = null,
    var option1Name: String? = null,
    var option1Value: String? = null,
    var option2Name: String? = null,
    var option2Value: String? = null,
    var option3Name: String? = null,
    var option3Value: String? = null,
    var wholesalePrice: FaireMoney? = null,
    var retailPrice: FaireMoney? = null,
    var canadianWholesalePrice: FaireMoney? = null,
    var canadianRetailPrice: FaireMoney? = null,
    var ukWholesalePrice: FaireMoney? = null,
    var ukRetailPrice: FaireMoney? = null,
    var euWholesalePrice: FaireMoney? = null,
    var euRetailPrice: FaireMoney? = null,
    var australianWholesalePrice: FaireMoney? = null,
    var australianRetailPrice: FaireMoney? = null,
    var mexicanWholesalePrice: FaireMoney? = null,
    var mexicanRetailPrice: FaireMoney? = null,
    var testerPrice: FaireMoney? = null,
    var canadianTesterPrice: FaireMoney? = null,
    var ukTesterPrice: FaireMoney? = null,
    var euTesterPrice: FaireMoney? = null,
    var australianTesterPrice: FaireMoney? = null,
    var mexicanTesterPrice: FaireMoney? = null,
    var caseQuantity: Int? = null,
    var minOrderQuantity: Int? = null,
    /**
     * TODO: replace this with sellingMethod once min order quantity type is completely removed
     *  from generation and accepted spreadsheets for import
     */
    var minOrderQuantityType: MinOrderQuantityType? = null,
    var itemWeight: Double? = null,
    var itemLength: Double? = null,
    var itemWidth: Double? = null,
    var itemHeight: Double? = null,
    var itemWeightUnit: MassUnit? = null,
    var itemDistanceUnit: DistanceUnit? = null,
    var caseWeight: Double? = null,
    var caseLength: Double? = null,
    var caseWidth: Double? = null,
    var caseHeight: Double? = null,
    var caseWeightUnit: MassUnit? = null,
    var caseDistanceUnit: DistanceUnit? = null,
    var caseWeightSourceColumn: ProductColumnIdentifier? = null,
    var caseLengthSourceColumn: ProductColumnIdentifier? = null,
    var caseWidthSourceColumn: ProductColumnIdentifier? = null,
    var caseHeightSourceColumn: ProductColumnIdentifier? = null,
    var optionImage: String? = null,
    /**
     * This is a list of images (either URL, or file name) that are associated with the product.
     */
    var productImages: List<String> = listOf(),
    /**
     * null [fabricContent] means that the column was not present in the spreadsheet. Empty string means that the
     * column was present, and either set to null or left null by the brand.
     */
    var fabricContent: String? = null,
    var ingredients: String? = null,
    /**
     * If an attribute column is not in this map, a the column was not in the spreadsheet submitted by the brand.
     * If the value is null, then the column was present but the cell was empty.
     */
    val attributes: MutableMap<ColumnIdentifier, ProductTaxonomyAttributeValues?> = mutableMapOf(),
    var madeInCountry: Country? = null,
    var preorderable: Boolean? = null,
    var shipByStartDate: DateTime? = null,
    var shipByEndDate: DateTime? = null,
    var orderByDate: DateTime? = null,
    var keepActivePastOrderByDate: Boolean? = null,
    var hasCustomization: Boolean? = null,
    var customizationInstructions: String? = null,
    var customizationInputRequired: Boolean? = null,
    var customizationInputLimit: Int? = null,
    var customizationMOQ: Int? = null,
    var customizationGroups: List<CustomizationGroupData> = CustomizationGroupData.emptyGroups(),
    var customLeadTimeRange: CustomLeadTimeRange? = null,
    val existingCustomLeadTimeRange: CustomLeadTimeRange? = null,
    private var customizationLegacyAliasWrites: CustomizationLegacyAliasWrites = CustomizationLegacyAliasWrites(),
    var customizationCharge: FaireMoney? = null,
    var canadianCustomizationCharge: FaireMoney? = null,
    var ukCustomizationCharge: FaireMoney? = null,
    var euCustomizationCharge: FaireMoney? = null,
    var australianCustomizationCharge: FaireMoney? = null,
    var mexicanCustomizationCharge: FaireMoney? = null,
    var bestSeller: Boolean? = null,
    var tariffCode: String? = null,
    var weightInPounds: Double? = null,
    var widthInInches: Double? = null,
    var heightInInches: Double? = null,
    var lengthInInches: Double? = null,
    var continueSellingWhenOutOfStock: Boolean? = null,
    var restockDate: DateTime? = null,
    var createdAt: DateTime? = null,
    var inventory: Int? = null,
    var inventoryOriginal: Int? = null,
    var faireManagedOnHand: Int? = null,
    var reducedTaxRate: ReducedTaxRate? = null,
    val productTranslationOverrides: MutableList<InternalTranslationOverride> = mutableListOf(),
    var invalidOptionalCells: List<InvalidOptionalCell> = listOf(),
    private var sellingMethod: SellingMethod? = null,
    private var sellingMethodAssigned: Boolean = false,
) {
    var createIdempotenceToken: String? = null

    fun applyLegacyCustomizationInputLimit(value: Int?) {
        customizationLegacyAliasWrites = customizationLegacyAliasWrites.copy(legacyCharLimit = value)
        customizationInputLimit = value
    }

    fun applyCustomizationGroupCharLimit(groupIndex: Int, value: Int?) {
        if (groupIndex == 0) {
            customizationLegacyAliasWrites = customizationLegacyAliasWrites.copy(groupOneCharLimit = value)
        }
        updateCustomizationGroup(groupIndex) { copy(charLimit = value) }
    }

    fun updateCustomizationGroup(
        groupIndex: Int,
        transform: CustomizationGroupData.() -> CustomizationGroupData,
    ) {
        require(groupIndex in customizationGroups.indices) { "No customization group at index $groupIndex" }
        customizationGroups = customizationGroups.mapIndexed { index, group ->
            if (index == groupIndex) group.transform() else group
        }
    }

    fun hasLegacyCustomizationConflict(): Boolean = customizationLegacyAliasWrites.hasConflict()

    fun customizationGroupOneCharLimit(): Int? =
        customizationLegacyAliasWrites.writtenCharLimit() ?: customizationGroups.first().charLimit

    fun productMinOrderQuantity(): Long? = minOrderQuantity?.toLong() ?: existingProduct?.minOrderQuantity

    fun isOpenSizing(): Boolean = when {
        !noSellingMethod() -> getSellingMethod() == SellingMethod.OPEN_SIZING
        minOrderQuantityType != null -> minOrderQuantityType == MinOrderQuantityType.OPEN_PACK
        else -> (existingProduct?.perStyleMinOrderQuantity ?: 0L) > 0L
    }

    fun isCustomizationRequired(exported: ProductCustomizationsV2?): Boolean =
        customizationInputRequired ?: exported?.required ?: false

    fun defaultCustomizationMinOrderQuantity(required: Boolean): Long? =
        if (required && isOpenSizing()) 0L else productMinOrderQuantity()

    fun resolvedCustomizationMinOrderQuantity(required: Boolean): Long? {
        val sheetValue = customizationMOQ?.toLong() ?: return defaultCustomizationMinOrderQuantity(required)
        val perStyleMinOrderQuantity = minOrderQuantity?.toLong() ?: existingProduct?.perStyleMinOrderQuantity
        val isPerStyleOnRequiredOpenSizing = required && isOpenSizing() && sheetValue == perStyleMinOrderQuantity
        return if (isPerStyleOnRequiredOpenSizing) 0L else sheetValue
    }

    fun setSellingMethod(sellingMethod: SellingMethod?) {
        check(!sellingMethodAssigned) { "Programming error: selling method is already assigned" }

        this.sellingMethod = sellingMethod
        // on imports of sheet with selling method column, we mark the field as having been assigned
        this.sellingMethodAssigned = true
    }

    fun getSellingMethod(): SellingMethod? {
        check(sellingMethodAssigned) { "Programming error: trying to access selling method when it is not yet assigned" }

        return sellingMethod
    }

    /**
     * We derive the selling method from the product or option data because of the check
     * on [sellingMethod] that it needs to be assigned
     *
     * On export, this is not something that can be easily guaranteed
     * due to numerous places where the [ProductOrOptionData] can be constructed from.
     * So we derive based on the MOQ type and min order quantity
     *
     * Keep the ordering of the checks
     */
    fun deriveSellingMethodForWritingToSpreadsheet(): SellingMethod {
        return when {
            minOrderQuantityType == MinOrderQuantityType.OPEN_PACK -> SellingMethod.OPEN_SIZING
            caseQuantity == 1 -> SellingMethod.BY_THE_ITEM
            else -> SellingMethod.BY_THE_CASE
        }
    }

    fun getPricesForCountry(priceGeoConstraint: PriceGeoConstraint): PricesForCountry = when (priceGeoConstraint) {
        PriceGeoConstraint(country = USA) -> PricesForCountry(wholesalePrice, retailPrice)
        PriceGeoConstraint(country = CAN) -> PricesForCountry(canadianWholesalePrice, canadianRetailPrice)
        PriceGeoConstraint(country = GBR) -> PricesForCountry(ukWholesalePrice, ukRetailPrice)
        PriceGeoConstraint(countryGroup = EUROPEAN_UNION) -> PricesForCountry(euWholesalePrice, euRetailPrice)
        PriceGeoConstraint(country = AUS) -> PricesForCountry(australianWholesalePrice, australianRetailPrice)
        PriceGeoConstraint(country = MEX) -> PricesForCountry(mexicanWholesalePrice, mexicanRetailPrice)
        else ->
            throw Exception("Prices for ${priceGeoConstraint.country ?: priceGeoConstraint.countryGroup} is not defined")
    }

    fun key(): String {
        return getVariations().joinToString(VARIATION_SEPARATOR) { it.value_!! }
    }

    fun getVariations(): List<ProductVariation> {
        return listOf(
            ProductVariation(option1Name, option1Value),
            ProductVariation(option2Name, option2Value),
            ProductVariation(option3Name, option3Value),
        ).filter { !it.name.isNullOrBlank() && !it.value_.isNullOrBlank() }
    }

    fun getExistingOption(key: String = key()): ProductOption? {
        return existingProductOption ?: existingProduct?.options?.singleOrNull { it.key() == key }
    }

    fun getPrePackSizeValue(productVariationOptionNames: ProductVariationOptionNames): String? {
        return when {
            productVariationOptionNames.normalizesTo(
                option1Name,
                productVariationOptionNames.bulkUploaderPrepackOptionName,
            ) -> option1Value
            productVariationOptionNames.normalizesTo(
                option2Name,
                productVariationOptionNames.bulkUploaderPrepackOptionName,
            ) -> option2Value
            productVariationOptionNames.normalizesTo(
                option3Name,
                productVariationOptionNames.bulkUploaderPrepackOptionName,
            ) -> option3Value
            else -> null
        }
    }

    fun getProductTranslationOverride(fieldName: String, localeKey: LocaleKey): InternalTranslationOverride? {
        return productTranslationOverrides.firstOrNull { translationOverride ->
            val nameEqual = translationOverride.fieldName.equals(
                fieldName,
                ignoreCase = true,
            )
            nameEqual && translationOverride.localeKey == localeKey
        }
    }

    fun addOrUpdateProductTranslationOverride(newOverride: InternalTranslationOverride) {
        // Remove an existing override for the same field and locale
        val existingOverride = getProductTranslationOverride(newOverride.fieldName, newOverride.localeKey)
        if (existingOverride != null) {
            productTranslationOverrides.remove(existingOverride)
        }
        productTranslationOverrides.add(newOverride)
    }

    fun getMultipleValueOptionValues(
        productVariationOptionNames: ProductVariationOptionNames,
    ): MultipleOptionValuesExpander? {
        return when {
            option1Name?.let { productVariationOptionNames.removeMultipleOptionNameSuffix(it) } != option1Name ->
                MultipleOptionValuesExpander(option1Name!!, option1Value!!) { p: ProductOrOptionData, o: ProductOptionData ->
                    p.copy(option1Name = o.name, option1Value = o.value)
                }

            option2Name?.let { productVariationOptionNames.removeMultipleOptionNameSuffix(it) } != option2Name ->
                MultipleOptionValuesExpander(option2Name!!, option2Value!!) { p: ProductOrOptionData, o: ProductOptionData ->
                    p.copy(option2Name = o.name, option2Value = o.value)
                }

            option3Name?.let { productVariationOptionNames.removeMultipleOptionNameSuffix(it) } != option3Name ->
                MultipleOptionValuesExpander(option3Name!!, option3Value!!) { p: ProductOrOptionData, o: ProductOptionData ->
                    p.copy(option3Name = o.name, option3Value = o.value)
                }

            else -> null
        }
    }

    fun noSellingMethod(): Boolean = !sellingMethodAssigned

    fun itemMeasurements(): Measurements? {
        val dataHasItemDimensionsValue = hasItemDimensionsValue()
        val dataHasItemWeightValue = hasItemWeightValue()
        if (!dataHasItemDimensionsValue && !dataHasItemWeightValue) {
            return null
        }

        return if (noSellingMethod()) {
            Measurements(
                weight = weightInPounds,
                height = heightInInches,
                width = widthInInches,
                length = lengthInInches,
                distanceUnit = DistanceUnit.INCHES.takeIf { dataHasItemDimensionsValue },
                massUnit = MassUnit.POUNDS.takeIf { dataHasItemWeightValue },
            )
        } else {
            Measurements(
                weight = itemWeight,
                massUnit = itemWeightUnit,
                height = itemHeight,
                width = itemWidth,
                length = itemLength,
                distanceUnit = itemDistanceUnit,
            )
        }
    }

    fun caseMeasurements(): Measurements? {
        if (!hasCaseWeightValue() && !hasCaseDimensionsValue()) return null

        return Measurements(
            weight = caseWeight,
            massUnit = caseWeightUnit,
            height = caseHeight,
            width = caseWidth,
            length = caseLength,
            distanceUnit = caseDistanceUnit,
        )
    }

    fun hasItemWeightValue(): Boolean {
        return if (noSellingMethod()) {
            weightInPounds != null
        } else {
            itemWeight != null
        }
    }

    fun hasCaseWeightValue(): Boolean {
        return if (!noSellingMethod()) caseWeight != null else false
    }

    fun hasItemDimensionsValue(): Boolean {
        return if (noSellingMethod()) {
            heightInInches != null || widthInInches != null || lengthInInches != null
        } else {
            itemHeight != null || itemWidth != null || itemLength != null
        }
    }

    fun hasCaseDimensionsValue(): Boolean {
        return if (!noSellingMethod()) {
            caseHeight != null || caseWidth != null || caseLength != null
        } else {
            false
        }
    }

    fun revertItemWeightToExisting() {
        itemWeight = existingProductOption?.measurements?.weight
        itemWeightUnit = existingProductOption?.measurements?.massUnit
    }

    fun revertItemDimensionsToExisting() {
        val measurements = existingProductOption?.measurements
        itemLength = measurements?.length
        itemWidth = measurements?.width
        itemHeight = measurements?.height
        itemDistanceUnit = measurements?.distanceUnit
    }

    fun revertCaseWeightToExisting() {
        caseWeight = existingProductOption?.caseMeasurements?.weight
        caseWeightUnit = existingProductOption?.caseMeasurements?.massUnit
    }

    fun applyCaseWeight(value: Double?, sourceColumn: ProductColumnIdentifier) {
        caseWeight = value
        caseWeightSourceColumn = sourceColumn
    }

    fun applyCaseLength(value: Double?, sourceColumn: ProductColumnIdentifier) {
        caseLength = value
        caseLengthSourceColumn = sourceColumn
    }

    fun applyCaseWidth(value: Double?, sourceColumn: ProductColumnIdentifier) {
        caseWidth = value
        caseWidthSourceColumn = sourceColumn
    }

    fun applyCaseHeight(value: Double?, sourceColumn: ProductColumnIdentifier) {
        caseHeight = value
        caseHeightSourceColumn = sourceColumn
    }

    fun revertCaseDimensionsToExisting() {
        val measurements = existingProductOption?.caseMeasurements
        caseLength = measurements?.length
        caseWidth = measurements?.width
        caseHeight = measurements?.height
        caseDistanceUnit = measurements?.distanceUnit
    }

    fun fillOptionLevelData(
        option: ProductOption,
        brandManagedOnHandQuantity: InventoryQuantity?,
        faireManagedOnHandQuantity: InventoryQuantity? = null,
        fulfillmentBarcode: String? = null,
        continueSellingWhenOutOfStock: Boolean? = this.continueSellingWhenOutOfStock,
    ): ProductOrOptionData {
        return this.copy(
            existingProductOption = option,
            existingBrandManagedOnHandQuantity = brandManagedOnHandQuantity,
            fulfillmentBarcode = fulfillmentBarcode,
            continueSellingWhenOutOfStock = continueSellingWhenOutOfStock,
            itemWeight = option.measurements?.weight,
            itemWeightUnit = option.measurements?.massUnit,
            itemHeight = option.measurements?.height,
            itemWidth = option.measurements?.width,
            itemLength = option.measurements?.length,
            itemDistanceUnit = option.measurements?.distanceUnit,
            caseWeight = option.caseMeasurements?.weight,
            caseWeightUnit = option.caseMeasurements?.massUnit,
            caseHeight = option.caseMeasurements?.height,
            caseWidth = option.caseMeasurements?.width,
            caseLength = option.caseMeasurements?.length,
            caseDistanceUnit = option.caseMeasurements?.distanceUnit,
            optionStatus = ProductOrOptionStatus.from(option),
            sku = option.brandCode,
            gtinCode = option.gtin,
            option1Name = option.variations.getOrNull(0)?.name,
            option1Value = option.variations.getOrNull(0)?.value_,
            option2Name = option.variations.getOrNull(1)?.name,
            option2Value = option.variations.getOrNull(1)?.value_,
            option3Name = option.variations.getOrNull(2)?.name,
            option3Value = option.variations.getOrNull(2)?.value_,
            wholesalePrice = option.findPrice(USA)?.wholesalePrice,
            retailPrice = option.findPrice(USA)?.retailPrice,
            canadianRetailPrice = option.findPrice(CAN)?.retailPrice,
            canadianWholesalePrice = option.findPrice(CAN)?.wholesalePrice,
            ukRetailPrice = option.findPrice(GBR)?.retailPrice,
            ukWholesalePrice = option.findPrice(GBR)?.wholesalePrice,
            euWholesalePrice = option.findPrice(EUROPEAN_UNION)?.wholesalePrice,
            euRetailPrice = option.findPrice(EUROPEAN_UNION)?.retailPrice,
            australianWholesalePrice = option.findPrice(AUS)?.wholesalePrice,
            australianRetailPrice = option.findPrice(AUS)?.retailPrice,
            mexicanWholesalePrice = option.findPrice(MEX)?.wholesalePrice,
            mexicanRetailPrice = option.findPrice(MEX)?.retailPrice,
            optionImage = option.images.firstOrNull()?.url,
            tariffCode = option.tariffCode,
            heightInInches = option.measurements?.height,
            widthInInches = option.measurements?.width,
            lengthInInches = option.measurements?.length,
            weightInPounds = option.measurements?.weight(MassUnit.POUNDS),
            restockDate = option.backorderedUntilDate?.toDateTime(),
            inventory = brandManagedOnHandQuantity?.asNullableLong?.toInt(),
            inventoryOriginal = brandManagedOnHandQuantity?.asNullableLong?.toInt(),
            faireManagedOnHand = faireManagedOnHandQuantity?.asNullableLong?.toInt(),
        ).fillOptionLevelOrderabilityData(option)
    }

    private fun fillOptionLevelOrderabilityData(option: ProductOption): ProductOrOptionData {
        val shipByStartDate = option.expectedShipDate?.let { DateTimes.fromMillis(it) }
        val preorderable = option.orderabilityType == ProductOption.OrderabilityType.PREORDER
        return this.copy(
            preorderable = preorderable,
            shipByStartDate = shipByStartDate,
            shipByEndDate = option.expectedShipWindowDays?.let { shipByStartDate?.plusDays(it.toInt()) },
            keepActivePastOrderByDate = if (preorderable) option.stopSellingAt == null else null,
            orderByDate = option.stopSellingAt?.let { DateTimes.fromMillis(it) },
        )
    }
}

internal data class MultipleOptionValuesExpander(
    val optionName: String,
    private val optionValue: String,
    val copyFunc: (ProductOrOptionData, ProductOptionData) -> ProductOrOptionData,
) {
    // Handle slightly invalid syntax from users, such as trailing comma
    fun optionValues(): List<String> = optionValue.split(',').filter { it.isNotBlank() }
}

internal data class ProductOptionData(
    val name: String,
    val value: String,
)

internal data class SizeAndQuantity(
    var sizeValue: String,
    var quantity: Long,
)

internal data class PricesForCountry(
    var wholesalePrice: FaireMoney?,
    var retailPrice: FaireMoney?,
) {
    fun hasAnyPrice(): Boolean = wholesalePrice.hasAmount() || retailPrice.hasAmount()

    fun isOneSided(): Boolean = wholesalePrice.isBlankOrMissing() != retailPrice.isBlankOrMissing()

    companion object {
        val BULK_UPLOAD_PRICE_GEO_CONSTRAINTS = listOf(
            USA_PRICE_GEOCONSTRAINT,
            CAN_PRICE_GEOCONSTRAINT,
            GBR_PRICE_GEOCONSTRAINT,
            EU_PRICE_GEOCONSTRAINT,
            AUS_PRICE_GEOCONSTRAINT,
            MEX_PRICE_GEOCONSTRAINT,
        )
    }
}

private fun FaireMoney?.hasAmount(): Boolean = this?.amountCents != null && this != EditablePriceColumn.BLANK

private fun FaireMoney?.isBlankOrMissing(): Boolean = this == null || this == EditablePriceColumn.BLANK

internal data class PrePackSpec(
    var styleName: String?,
    var sizesAndQuantities: List<SizeAndQuantity>,
    var status: ProductOrOptionStatus?,
) {
    // This matches what product editor sends as a pack description today
    override fun toString(): String {
        return sizesAndQuantities.map { it.quantity }.joinToString(EN_DASH)
    }

    fun key(): String {
        val prefix = if (styleName != null) "$styleName " else ""
        return "$prefix$this$SEMICOLON ${sizeKey()}"
    }

    fun sizeKey(): String {
        return sizesAndQuantities.joinToString(EN_DASH) { it.sizeValue }
    }

    private fun sortedSizeKey(): String {
        return sizesAndQuantities.map { it.sizeValue }.sorted().joinToString(EN_DASH)
    }

    fun containsSameSizesInDifferentOrderAs(other: PrePackSpec): Boolean {
        return this.sortedSizeKey() == other.sortedSizeKey() && this.sizeKey() != other.sizeKey()
    }
}

internal fun ProductOption.key(): String {
    return variations.joinToString(VARIATION_SEPARATOR) { it.value_!! }
}

internal fun Product.getFirstOptionWithMatchingKey(key: String): ProductOption? {
    return this.options.firstOrNull { it.key() == key }
}

internal fun Product.modifyAttributesFromProductOrOptionData(
    productOrOptionData: ProductOrOptionData,
    settings: Settings,
    taxonomyLoader: BaseTaxonomyLoader,
    attributeTokenLookupProvider: AttributeColumnIdentifierToAttributeTokenLookupProvider,
): Pair<Product, Boolean> {
    val columnToTokenMapping = attributeTokenLookupProvider.getMapping().mapKeys { (key, _) ->
        /**
         * Map types are not covariant with the key type. This updates the type of the key to be
         * ColumnIdentifier, and prevents the need for unsafe casting
         */
        @Suppress("USELESS_CAST")
        key as ColumnIdentifier
    }

    /**
     * Build a list of attributes that were mutated. Not every attribute is present in the spreadsheet, so only
     * attributes with a null value should be deleted from the product, as they were present in the spreadsheet and
     * deleted by the brand.
     */
    val updatedAttributesMap = mutableMapOf<Token<TAXONOMY_ATTRIBUTE>, ProductTaxonomyAttributeValues?>()
    for ((column, attributeValues) in productOrOptionData.attributes.entries) {
        // Skip any columns that don't have a defined attribute mapping. Silently dropping one column is a
        // better user experience than failing the whole upload.
        val token = columnToTokenMapping[column]
            ?: continue

        updatedAttributesMap.mergeAttributeValues(token, attributeValues)
    }
    val isNoOp = !this.hasAttributeChanges(updatedAttributesMap)
        && !this.hasFabricContentChanges(productOrOptionData)
        && !this.hasIngredientChanges(productOrOptionData)

    if (isNoOp) return this to true

    val existingAttributeValues = this.attributeValues
        .filterNot { it.attribute!!.token!!.toToken() in updatedAttributesMap }

    val productInformationChanges = mutableListOf<ProductInformation>()
    if (productOrOptionData.fabricContent != null) {
        productInformationChanges.add(
            ProductInformation(
                fieldName = APPAREL_FABRIC_CONTENT,
                // ProductInformation uses empty values to clear out previously set values
                // so we don't have any special handling for empty string here
                fieldContent = productOrOptionData.fabricContent,
            ),
        )
    }

    if (productOrOptionData.ingredients != null) {
        productInformationChanges.addAll(
            getUpdatedIngredientsProductInformation(
                taxonomyLoader,
                settings,
                taxonomyType,
                productOrOptionData.ingredients!!,
            ),
        )
    }

    return copy(
        productInformation = productInformationChanges.ifEmpty { productInformation },
        attributeValues = updatedAttributesMap.values.filterNotNull() + existingAttributeValues,
    ) to false
}

private fun getUpdatedIngredientsProductInformation(
    taxonomyLoader: BaseTaxonomyLoader,
    settings: Settings,
    productTaxonomyType: TaxonomyType?,
    newIngredients: String,
): List<ProductInformation> {
    // Without a taxonomy type, there's no way to know which backing product attribute this should be using.
    // Drop the value and make no changes.
    val taxonomyTypeToken = productTaxonomyType?.let { taxonomyLoader.getTaxonomyTypeTokenOrNull(it, localeKey = null) }
        ?: return listOf()

    val beautyCategories = settings.get(PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS)
    val productCategories = taxonomyLoader.getCategoryPathIdentifiers(listOf(taxonomyTypeToken))
        .values.single()

    val productInformation = mutableMapOf(
        BEAUTY_AND_WELLNESS_INGREDIENTS to "",
        FOOD_AND_BEVERAGE_INGREDIENTS to "",
    )

    if (productCategories.any { it in beautyCategories }) {
        productInformation[BEAUTY_AND_WELLNESS_INGREDIENTS] = newIngredients
    } else {
        productInformation[FOOD_AND_BEVERAGE_INGREDIENTS] = newIngredients
    }

    return productInformation.map { info ->
        ProductInformation(
            fieldName = info.key,
            fieldContent = info.value,
        )
    }
}

// Merges attribute values into the same ProductTaxonomyAttributeValues
private fun MutableMap<Token<TAXONOMY_ATTRIBUTE>, ProductTaxonomyAttributeValues?>.mergeAttributeValues(
    token: Token<TAXONOMY_ATTRIBUTE>,
    attributeValues: ProductTaxonomyAttributeValues?,
) {
    val updatedAttributeValues = this.getOrPut(token) { null }

    if (attributeValues == null) return

    if (updatedAttributeValues == null) {
        this[token] = attributeValues
    } else {
        this[token] = updatedAttributeValues.copy(
            values = updatedAttributeValues.values + attributeValues.values,
        )
    }
}

/**
 * Compare Product's ProductTaxonomyAttributeValues against new ones to see if there are any changes.
 * Filters to only the attributes [newAttributeValues].
 */
private fun Product.hasAttributeChanges(
    newAttributeValues: Map<Token<TAXONOMY_ATTRIBUTE>, ProductTaxonomyAttributeValues?>,
): Boolean {
    val currentApparelAttributeValues = attributeValues.asSequence()
        .filter { it.attribute!!.token!!.toToken() in newAttributeValues }
        .flatMap { attributeValues -> attributeValues.values.map { it.token } }
        .toSet()
    val newApparelAttributeValues = newAttributeValues.asSequence()
        .flatMap { attributeValues -> attributeValues.value?.values?.map { it.token } ?: listOf() }
        .toSet()
    return currentApparelAttributeValues != newApparelAttributeValues
}

/**
 * Returns true if [productOrOptionData] contains a changed fabric content field.
 */
private fun Product.hasFabricContentChanges(
    productOrOptionData: ProductOrOptionData,
): Boolean {
    val currentFabricContent = productInformation
        .singleOrNull { it.fieldName == ProductInformation.FieldName.APPAREL_FABRIC_CONTENT }
        ?.fieldContent

    return hasProductInformationChange(currentFabricContent, productOrOptionData.fabricContent)
}

private fun Product.hasIngredientChanges(
    productOrOptionData: ProductOrOptionData,
): Boolean {
    val currentFabricContent = productInformation
        .singleOrNull { it.fieldName in setOf(FOOD_AND_BEVERAGE_INGREDIENTS, BEAUTY_AND_WELLNESS_INGREDIENTS) }
        ?.fieldContent

    return hasProductInformationChange(currentFabricContent, productOrOptionData.ingredients)
}

private fun hasProductInformationChange(oldValue: String?, newValue: String?): Boolean {
    return if (newValue == null) {
        // The column was absent
        false
    } else if (newValue.isEmpty()) {
        // This is only a change if the existing value was non-empty or non-null
        !oldValue.isNullOrBlank()
    } else {
        // There was a value in the spreadsheet - compare it with the old one
        newValue != oldValue
    }
}
