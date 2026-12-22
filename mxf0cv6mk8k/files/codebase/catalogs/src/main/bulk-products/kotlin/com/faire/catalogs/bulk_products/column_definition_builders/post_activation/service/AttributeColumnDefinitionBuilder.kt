package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ALCOHOL_BY_VOLUME_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ALLERGENS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.BEAUTY_CONCERNS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.COLOR
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.DIET_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FACE_MASK_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FORMULATION_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FRAGRANCE_FAMILY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FRAGRANCE_NOTES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.INGREDIENTS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.INGREDIENT_PREFERENCES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.IS_SET
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MAKEUP_FINISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MATERIAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCTION_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_LANGUAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_MATERIALS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_PACKAGING
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_PRODUCTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHELF_LIFE_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SIZE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STONE_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STORAGE_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STYLE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.THEME
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.ATTRIBUTE_GROUP_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.FilterableColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.EditableIngredientsColumn
import com.faire.catalogs.bulk_products.service.EditableProductAttributeColumn
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeAndValues
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.AlcoholByVolume
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableAlcoholByVolumeColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class AttributeColumnDefinitionBuilder @Inject constructor(
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val attributeTokenLookupProvider: AttributeColumnIdentifierToAttributeTokenLookupProvider,
) : FilterableColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<ProductOrOptionData>? {
        return when (identifier) {
            ALCOHOL_BY_VOLUME_V2 -> createAlcoholByVolumeColumn(columnIndex, identifier)

            INGREDIENTS_V2 -> EditableIngredientsColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.ingredients_header"),
                identifier = identifier,
                overrideHeaderColor = getAttributeHeaderColor(),
                overrideMandatoryOptionalTextColor = getAttributeHeaderTextColor(),
                width = getAttributeColumnWidth(),
                stringTranslator = stringTranslator,
            )

            else -> {
                /**
                 * All the attribute columns the user can see are single value columns.
                 */
                getAttributeColumnDefinition(
                    identifier,
                    columnIndex,
                    stringTranslator = stringTranslator,
                    taxonomyLoader = taxonomyLoader,
                    attributeTokenLookupProvider = attributeTokenLookupProvider,
                    overrideHeaderColor = getAttributeHeaderColor(),
                    overrideHeaderTextColor = getAttributeHeaderTextColor(),
                    widthOverride = getAttributeColumnWidth(),
                    columnFilters = exportColumnFilters,
                )
            }
        }
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        /**
         * Lazy load the attribute - not every column needs it, as not every column is mapped to an attribute.
         */
        val attribute by lazy {
            val attributeToken = attributeTokenLookupProvider.getMapping()[identifier]
                ?: error("Cannot render $identifier column because it is not mapped to an identifier")
            taxonomyLoader.getAttributeAndValues(attributeToken)
        }

        return when (identifier) {
            CARE_INSTRUCTIONS -> {
                getGenericDescription(attribute.attribute)
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get("xlsx_bulk_uploader.care_instructions_description"),
                    validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_apparel_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = maybeGetExample(attribute),
                )
            }

            INGREDIENTS_V2 -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.ingredients_description_v2"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.ingredients_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = bulkUploaderLocalizedStrings.getExampleWithText(
                    stringTranslator.get("xlsx_bulk_uploader.ingredients_example_v2"),
                ),
            )

            ALCOHOL_BY_VOLUME_V2 -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.alcohol_by_volume_description"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.alcohol_by_volume_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = bulkUploaderLocalizedStrings.getExampleWithText(
                    stringTranslator.get("xlsx_bulk_uploader.alcohol_by_volume_example"),
                ),
            )

            PRIMARY_OCCASION -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.occassion_description"),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            PRIMARY_AESTHETIC -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.aesthetic_description"),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            PRIMARY_FIT -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.fit_description"),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            SECONDARY_OCCASION -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.secondary_occasion_description"),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            SECONDARY_AESTHETIC -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.secondary_aesthetic_description"),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            SECONDARY_FIT -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.secondary_fit_description"),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            SEASON -> {
                getGenericDescription(attribute.attribute)
                maybeGetExample(attribute)
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get("xlsx_bulk_uploader.season_description"),
                    validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_apparel_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            ALLERGENS_V2,
            SHELF_LIFE_V2,
            STORAGE_V2,
            DIET_V2,
            PRODUCTION_V2,
            COLOR,
            THEME,
            OCCASION,
            AESTHETIC,
            FIT,
            MATERIAL,
            STONE_TYPE,
            STYLE,
            IS_SET,
            BEAUTY_CONCERNS,
            SIZE,
            INGREDIENT_PREFERENCES,
            FORMULATION_TYPE,
            FACE_MASK_TYPE,
            FRAGRANCE_NOTES,
            FRAGRANCE_FAMILY,
            MAKEUP_FINISH,
            PRODUCT_MATERIALS,
            PRODUCT_PACKAGING,
            PRODUCT_PRODUCTION,
            PRODUCT_LANGUAGE,
            -> ColumnDefinitionSheetValues(
                descriptionText = getGenericDescription(attribute.attribute),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = maybeGetExample(attribute),
            )

            else -> throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
        }
    }

    private fun getGenericDescription(attribute: TaxonomyAttribute?): String {
        checkNotNull(attribute) {
            "Could not render column"
        }

        return when (val maxValues = attribute.maxNumberOfValues) {
            1L -> stringTranslator.get("xlsx_bulk_uploader.attribute.single_value_description")
            null -> stringTranslator.get("xlsx_bulk_uploader.attribute.unlimited_value_description")
            else -> stringTranslator.get(
                "xlsx_bulk_uploader.attribute.multiple_value_description",
                maxValues,
            )
        }
    }

    private fun maybeGetExample(taxonomyAttribute: TaxonomyAttributeAndValues): String? {
        val numberOfItems = listOfNotNull(taxonomyAttribute.attribute?.maxNumberOfValues, 2).min().toInt()
        val exampleValues = taxonomyAttribute.values.take(numberOfItems)
        if (exampleValues.isEmpty()) {
            return null
        }

        return bulkUploaderLocalizedStrings.getExampleWithText(exampleValues.map { it.value_ }.joinToString(", "))
    }

    data class AttributeDisplayNameAndValues(
        val displayName: String,
        val attributeAndValues: ProductTaxonomyAttributeValues,
    )

    private fun createAlcoholByVolumeColumn(
        columnIndex: Int,
        columnIdentifier: ColumnIdentifier,
    ): EditableAlcoholByVolumeColumn<ProductOrOptionData> {
        val attributeToken = attributeTokenLookupProvider.getMapping()[columnIdentifier]
        val attributeAndValues = attributeToken?.let { taxonomyLoader.getProductAttributeValues(it) }
            ?: error("Cannot render $columnIdentifier column")

        return EditableAlcoholByVolumeColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.alcohol_by_volume_header"),
            identifier = columnIdentifier,
            width = getAttributeColumnWidth(),
            overrideHeaderColor = getAttributeHeaderColor(),
            overrideMandatoryOptionalTextColor = getAttributeHeaderTextColor(),
            decorator = { alcoholByVolume ->
                this.attributes[columnIdentifier] = ProductTaxonomyAttributeValues(
                    attribute = attributeAndValues.attribute,
                    values = listOf(
                        ProductTaxonomyAttributeValue(
                            intValue = alcoholByVolume?.basisPoints?.toLong(),
                        ),
                    ),
                )
            },
            writeFunction = { productOrOptionData ->
                productOrOptionData.attributes[columnIdentifier]
                    ?.values
                    ?.singleOrNull()
                    ?.intValue
                    ?.toInt()
                    ?.let { AlcoholByVolume(it) }
            },
            stringTranslator = stringTranslator,
            maxValueExclusive = MAX_ALCOHOL_BY_VOLUME_EXCLUSIVE,
        )
    }

    companion object {
        /**
         * These must be generated as single-value columns
         */
        val LEGACY_SINGLE_VALUE_APPAREL_COLUMNS = setOf(
            PRIMARY_FIT,
            SECONDARY_FIT,
            PRIMARY_OCCASION,
            SECONDARY_OCCASION,
            PRIMARY_AESTHETIC,
            SECONDARY_AESTHETIC,
        )

        private val MAX_ALCOHOL_BY_VOLUME_EXCLUSIVE = AlcoholByVolume(100_01)

        private val AESTHETIC_COLUMNS = setOf(PRIMARY_AESTHETIC, SECONDARY_AESTHETIC)

        private fun getAttributeNameAndValues(
            columnIdentifier: ColumnIdentifier,
            stringTranslator: StringTranslator,
            taxonomyLoader: BaseTaxonomyLoader,
            attributeTokenLookupProvider: AttributeColumnIdentifierToAttributeTokenLookupProvider,
            columnFilters: ExportColumnFilters?,
        ): AttributeDisplayNameAndValues? {
            val filterTaxonomyTypes = columnFilters?.taxonomyTypes
            val attributeLookup = attributeTokenLookupProvider.getMapping()
            val attributeToken = attributeLookup[columnIdentifier]

            if (attributeToken == null) {
                logger.error("Could not find taxonomy attribute token for $columnIdentifier attribute column, skipping")
                return null
            }

            var attributeAndValues = taxonomyLoader.getProductAttributeValues(attributeToken)

            // Create a list of attribute values as union of values for specific taxonomy types
            // That means: existent exclusions are removed from list of values except when another type includes it as valid
            if (!filterTaxonomyTypes.isNullOrEmpty()) {
                attributeAndValues = filterAttributeForTaxonomyTypes(
                    taxonomyLoader,
                    attributeAndValues,
                    filterTaxonomyTypes,
                )
            }

            val displayName = when (columnIdentifier) {
                OCCASION -> stringTranslator.get("xlsx_bulk_uploader.occasion_header")
                PRIMARY_OCCASION -> stringTranslator.get("xlsx_bulk_uploader.occasion_header")
                SECONDARY_OCCASION -> stringTranslator.get("xlsx_bulk_uploader.secondary_occasion_header")
                PRIMARY_FIT -> stringTranslator.get("xlsx_bulk_uploader.fit_header")
                SECONDARY_FIT -> stringTranslator.get("xlsx_bulk_uploader.secondary_fit_header")
                PRIMARY_AESTHETIC -> stringTranslator.get("xlsx_bulk_uploader.aesthetic_header")
                SECONDARY_AESTHETIC -> stringTranslator.get("xlsx_bulk_uploader.secondary_aesthetic_header")
                CARE_INSTRUCTIONS -> stringTranslator.get("xlsx_bulk_uploader.care_instructions_header")
                SEASON -> stringTranslator.get("xlsx_bulk_uploader.season_header")
                PRODUCT_MATERIALS -> stringTranslator.get("xlsx_bulk_uploader.eco_friendly_product_materials_header")
                PRODUCT_PACKAGING -> stringTranslator.get("xlsx_bulk_uploader.eco_friendly_product_packaging_header")
                PRODUCT_PRODUCTION -> stringTranslator.get("xlsx_bulk_uploader.eco_friendly_product_production_header")

                else -> attributeAndValues.attribute!!.name
            }

            if (displayName == null) {
                logger.error("Could not find display name for $columnIdentifier attribute column, skipping")

                return null // Cannot render the column without a name
            }

            return AttributeDisplayNameAndValues(
                displayName = displayName,
                attributeAndValues = attributeAndValues,
            )
        }

        private fun filterAttributeForTaxonomyTypes(
            taxonomyLoader: BaseTaxonomyLoader,
            attributeAndValues: ProductTaxonomyAttributeValues,
            filterTaxonomyTypes: Set<Token<TAXONOMY_TYPE>>,
        ): ProductTaxonomyAttributeValues {
            val attributeInfoForTaxonomyTypes = taxonomyLoader.getAllBrandSourcedAttributesAndValuesForTypes(
                filterTaxonomyTypes,
            )

            val relevantAttributeValues = mutableSetOf<Token<TAXONOMY_ATTRIBUTE_VALUE>>()

            for ((_, taxonomyAttributeAndValuesList) in attributeInfoForTaxonomyTypes) {
                for (taxonomyAttributeAndValues in taxonomyAttributeAndValuesList) {
                    // Filter out irrelevant taxonomy attributes
                    if (taxonomyAttributeAndValues.attribute?.token == attributeAndValues.attribute?.token) {
                        relevantAttributeValues.addAll(taxonomyAttributeAndValues.values.mapNotNull { it.token?.toToken() })
                    }
                }
            }

            return ProductTaxonomyAttributeValues(
                attribute = attributeAndValues.attribute,
                values = attributeAndValues.values.filter { it.token?.toToken() in relevantAttributeValues },
            )
        }

        fun getAttributeColumnDefinition(
            columnIdentifier: ColumnIdentifier,
            columnIndex: Int,
            widthOverride: Int? = null,
            overrideHeaderColor: ColumnHeaderColor? = null,
            overrideHeaderTextColor: XlsxColorType? = null,
            stringTranslator: StringTranslator,
            taxonomyLoader: BaseTaxonomyLoader,
            attributeTokenLookupProvider: AttributeColumnIdentifierToAttributeTokenLookupProvider,
            columnFilters: ExportColumnFilters?,
        ): EditableProductAttributeColumn? {
            val attributeDisplayNameAndValues = getAttributeNameAndValues(
                columnIdentifier,
                stringTranslator,
                taxonomyLoader,
                attributeTokenLookupProvider,
                columnFilters,
            ) ?: return null

            val isAestheticColumn = columnIdentifier in AESTHETIC_COLUMNS
            return EditableProductAttributeColumn(
                columnIndex = columnIndex,
                displayName = attributeDisplayNameAndValues.displayName,
                identifier = columnIdentifier,
                productTaxonomyAttributeValues = attributeDisplayNameAndValues.attributeAndValues,
                // Long enough for the longest value to fit on one line
                width = when {
                    widthOverride != null -> widthOverride
                    isAestheticColumn -> 25
                    else -> 20
                },
                overrideHeaderColor = overrideHeaderColor ?: ATTRIBUTE_GROUP_COLOR,
                overrideMandatoryOptionalTextColor = overrideHeaderTextColor,
                stringTranslator = stringTranslator,
                // Trust & Safety removes F&B products with no shelf life, so a blank cell must not clear one
                keepValueWhenBlank = columnIdentifier == SHELF_LIFE_V2,
            )
        }
    }
}

private fun getAttributeHeaderColor(): ColumnHeaderColor {
    return ATTRIBUTE_GROUP_COLOR
}

private fun getAttributeHeaderTextColor(): XlsxColorType? {
    return null
}

private fun getAttributeColumnWidth(): Int? {
    return null
}
