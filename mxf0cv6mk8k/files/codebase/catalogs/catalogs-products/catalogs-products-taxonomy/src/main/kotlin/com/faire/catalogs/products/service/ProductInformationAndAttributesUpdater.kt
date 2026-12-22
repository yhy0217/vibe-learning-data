package com.faire.catalogs.products.service

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation
import com.faire.catalogs.persistence.taxonomy.service.CatalogTaxonomyAttributeFetcher
import com.faire.catalogs.taxonomy.service.ProductTaxonomyConstrainedAttributesLinker
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.isValidTokenOf
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.BLANK_STRING_ATTRIBUTE_VALUE
import com.faire.product.exceptions.ProductValidationException.Type.NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE
import com.faire.product.exceptions.ProductValidationException.Type.PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE
import com.faire.product.exceptions.ProductValidationException.Type.STRING_ATTRIBUTE_VALUE_TOO_LONG
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.BEAUTY_AND_WELLNESS_INGREDIENTS
import com.faire.proto.data.ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttributeType.DECIMAL
import com.faire.proto.data.TaxonomyAttributeType.INTEGER
import com.faire.proto.data.TaxonomyAttributeType.PERCENTAGE
import com.faire.proto.data.TaxonomyAttributeType.SELECT_CONSTRAINED_STRING
import com.faire.proto.data.TaxonomyAttributeType.TEXT
import com.faire.service.LocalizedMessage
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.taxonomy.DbTaxonomyAttribute
import com.faire.taxonomy.TaxonomyCoreSettings
import com.faire.taxonomy.TaxonomyCoreSettings.FOOD_AND_BEVERAGE_PATH_IDENTIFIERS
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEPRECATED_FIELD_NAMES = setOf(
    ProductInformation.FieldName.APPAREL_CARE_INSTRUCTIONS,
    ProductInformation.FieldName.APPAREL_SEASON,
    ProductInformation.FieldName.UNSPECIFIED,
)

private val BPS_VALID_RANGE = 0L until 100_01L

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

@Singleton
class ProductInformationAndAttributesUpdater @Inject internal constructor(
    private val productInformationFactory: DbCatalogProductInformation.Factory,
    private val productTaxonomyConstrainedAttributesLinker: ProductTaxonomyConstrainedAttributesLinker,
    private val productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val taxonomyAttributeFetcher: CatalogTaxonomyAttributeFetcher,
) {

    fun updateProductInformation(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        productInformation: List<ProductInformation>,
        localeKey: LocaleKey,
    ) {
        val existingProductInformation = dbProduct.getProductInformation()

        // See FD-30302. At least one brand is using a hacky integration that provides outdated ProductInformation
        // with fieldNames that were migrated to product attributes already
        // so we are ignoring for now but may want to throw 400 errors here later
        productInformation.filterNot { it.fieldName in DEPRECATED_FIELD_NAMES }
            .forEach { updatedProductInformation ->
                if (updatedProductInformation.fieldName == null || updatedProductInformation.fieldContent == null) {
                    throw badRequest("Missing fieldName or fieldContent on ProductInformation")
                }

                val existingPieceOfProductInformation = existingProductInformation.firstOrNull {
                    updatedProductInformation.fieldName == it.fieldName
                }

                if (existingPieceOfProductInformation != null) {
                    existingPieceOfProductInformation.setFieldContent(
                        session,
                        updatedProductInformation.fieldContent!!,
                        localeKey,
                    )
                } else {
                    productInformationFactory.create(session, dbProduct, updatedProductInformation, localeKey)
                }
            }

        // For products that are both Food & Beverage and Beauty & Wellness, we need to update both ingredients
        //  product information once either one is updated
        if (productInformation.any { information ->
                information.fieldName == BEAUTY_AND_WELLNESS_INGREDIENTS ||
                    information.fieldName == FOOD_AND_BEVERAGE_INGREDIENTS
            }
        ) {
            val productCategories = taxonomyLoader.getCategoryPathIdentifiers(listOf(dbProduct.taxonomyTypeToken!!))
            val foodAndBeveragePaths = settings.get(FOOD_AND_BEVERAGE_PATH_IDENTIFIERS)
                .toSet()
            val isFoodAndBevProduct = productCategories.isNotEmpty() && productCategories.values.single()
                .any { it in foodAndBeveragePaths }

            val beautyPaths = settings.get(
                TaxonomyCoreSettings.PRODUCT_INFORMATION_BEAUTY_AND_WELLNESS_WITH_INGREDIENTS_PATH_IDENTIFIERS,
            ).toSet()
            val isBeautyProduct = productCategories.isNotEmpty() && productCategories.values.single()
                .any { it in beautyPaths }

            val fieldContent = if (isBeautyProduct && productInformation
                    .any { it.fieldName == BEAUTY_AND_WELLNESS_INGREDIENTS }
            ) {
                productInformation.firstOrNull { it.fieldName == BEAUTY_AND_WELLNESS_INGREDIENTS }?.fieldContent
            } else if (isFoodAndBevProduct &&
                productInformation.any { it.fieldName == FOOD_AND_BEVERAGE_INGREDIENTS }
            ) {
                productInformation.firstOrNull { it.fieldName == FOOD_AND_BEVERAGE_INGREDIENTS }?.fieldContent
            } else {
                ""
            }

            val foodAndBeverageIngredients =
                existingProductInformation.firstOrNull { it.fieldName == FOOD_AND_BEVERAGE_INGREDIENTS }
            val beautyAndWellnessIngredients = existingProductInformation.firstOrNull {
                it.fieldName == BEAUTY_AND_WELLNESS_INGREDIENTS
            }

            if (isBeautyProduct) {
                beautyAndWellnessIngredients?.setFieldContent(session, fieldContent ?: "", localeKey)
            } else {
                beautyAndWellnessIngredients?.setFieldContent(session, "", localeKey)
            }

            if (isFoodAndBevProduct) {
                foodAndBeverageIngredients?.setFieldContent(session, fieldContent ?: "", localeKey)
            } else {
                foodAndBeverageIngredients?.setFieldContent(session, "", localeKey)
            }
        }

        session.update(dbProduct)
    }

    fun updateProductAttributes(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        attributesAndValues: List<ProductTaxonomyAttributeValues>,
        source: ProductAttributeValueSource,
        localeKey: LocaleKey,
    ) {
        val attributeTokens = attributesAndValues.mapNotNullToSet { it.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() }

        // Null values were already checked in ProductValidator#validateProductAttributeValues
        val dbTaxonomyAttributesByToken = taxonomyAttributeFetcher.getAttributesByToken(
            session = session,
            tokens = attributeTokens,
            eagerLoadAttributeValues = true,
        ).associateBy { it.token }

        val unknownTokens = attributeTokens.filterNot { it in dbTaxonomyAttributesByToken }
        if (unknownTokens.isNotEmpty()) {
            throw ApiException.notFound(entityTokens = unknownTokens)
        }

        val attributeValuesByType = attributesAndValues.groupBy { attributeValue ->
            dbTaxonomyAttributesByToken.getValue(attributeValue.attribute!!.token!!.toToken()).type
        }

        // Collect all the SELECT_CONSTRAINED_STRING attribute values that we'll link to the product
        val constrainedAttributesAndValues = attributeValuesByType[SELECT_CONSTRAINED_STRING]
            ?: listOf()
        updateConstrainedAttributeValues(
            session,
            dbProduct,
            dbTaxonomyAttributesByToken,
            constrainedAttributesAndValues,
            source,
        )

        val integerAttributeValuesToUpdate = attributeValuesByType
            .filter { (key, _) -> key in listOf(PERCENTAGE, INTEGER, DECIMAL) }
            .flatMap { it.value }

        updateNumericAttributeValues(
            session = session,
            dbProduct = dbProduct,
            attributeValues = integerAttributeValuesToUpdate,
            source = source,
        )

        val stringAttributeValuesToUpdate = attributeValuesByType
            .filter { (key, _) -> key in listOf(TEXT) }
            .flatMap { it.value }

        updateStringAttributeValues(
            session = session,
            dbProduct = dbProduct,
            attributeValues = stringAttributeValuesToUpdate,
            source = source,
            localeKey = localeKey,
        )
    }

    private fun updateConstrainedAttributeValues(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        dbBackendTaxonomyAttributesByToken: Map<Token<TAXONOMY_ATTRIBUTE>, DbTaxonomyAttribute>,
        attributesAndValues: List<ProductTaxonomyAttributeValues>,
        source: ProductAttributeValueSource,
    ) {
        // all possible attribute values for each attribute
        val dbTaxonomyAttributeValuesByAttributeToken = dbBackendTaxonomyAttributesByToken.values
            .associate { it.token to it.taxonomyAttributeValues }
        val validAttributeValueTokensByAttributeToken = dbTaxonomyAttributeValuesByAttributeToken
            .mapValues { (_, dbAttributeValues) -> dbAttributeValues.mapToSet { it.token } }

        // all possible attribute value tokens for each attribute
        val validAttributeValueTokens = validAttributeValueTokensByAttributeToken.values.asSequence().flatten().toSet()

        // Check if all attribute values are valid
        val attributeValuesHaveMissingOrInvalidToken = attributesAndValues.any { attributeAndValues ->
            attributeAndValues.values.any { !it.token.isValidTokenOf(TokenType.TAXONOMY_ATTRIBUTE_VALUE) }
        }
        if (attributeValuesHaveMissingOrInvalidToken) {
            throw badRequest("Constrained attribute values must have attribute value tokens")
        }

        // create a map of attribute tokens to the set of attribute value tokens
        val requestedAttributeValueTokensByAttributeToken = attributesAndValues.associate { attributeAndValues ->
            Pair(
                attributeAndValues.attribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>(),
                attributeAndValues.values.map { it.token!!.toToken<TAXONOMY_ATTRIBUTE_VALUE>() },
            )
        }
        val requestedAttributeValueTokens = requestedAttributeValueTokensByAttributeToken.values
            .asSequence()
            .flatten()
            .toSet()

        val unknownValueTokens = requestedAttributeValueTokens - validAttributeValueTokens
        if (unknownValueTokens.isNotEmpty()) {
            logger.error("Request to update product with unknown attribute values ${unknownValueTokens.map { it.id }}")
        }

        val doesContainMismatchedAttributeAndValueTokens = requestedAttributeValueTokensByAttributeToken
            .filterNot { (attributeToken, valueTokens) ->
                val existentRequestedValueTokens = valueTokens.filter { it !in unknownValueTokens }
                validAttributeValueTokensByAttributeToken.getValue(attributeToken)
                    .containsAll(existentRequestedValueTokens)
            }
            .isNotEmpty()

        if (doesContainMismatchedAttributeAndValueTokens) {
            throw badRequest("Some attribute value tokens do not match the provided attribute token.")
        }

        // FD-265876: This is safe as we only utilize this within the source of truth.
        productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
            session = session,
            productToken = dbProduct.token,
            attributeValueTokens = requestedAttributeValueTokens - unknownValueTokens,
            source = source,
        )
    }

    private fun updateNumericAttributeValues(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        source: ProductAttributeValueSource,
    ) {
        val attributeTokens = attributeValues.mapNotNullToSet { it.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() }

        val dbTaxonomyAttributesByToken = taxonomyAttributeFetcher.getAttributesByToken(
            session = session,
            tokens = attributeTokens,
            eagerLoadAttributeValues = true,
        ).associateBy { it.token }

        val integerAttributeBpsValueByAttributeToken = attributeValues.associate { attributeValue ->
            val singleValue = attributeValue.values.singleOrNull()
                ?: throw badRequest("Integer attributes must have a single value.")

            requireRequest(singleValue.token == null) {
                "Integer attributes can't link to a taxonomy attribute value."
            }

            // Null values were already checked in ProductValidator#validateProductAttributeValues
            val integerValue = singleValue.intValue!!
            val type = attributeValue.attribute?.type

            if (type in listOf(INTEGER, DECIMAL)) {
                val dbTaxonomyAttribute =
                    dbTaxonomyAttributesByToken.getValue(attributeValue.attribute!!.token!!.toToken())
                val valueUpperLimit = dbTaxonomyAttribute.valueUpperLimit
                val valueLowerLimit = dbTaxonomyAttribute.valueLowerLimit
                validateNumericalAttribute(
                    integerValue = integerValue,
                    valueUpperLimit = valueUpperLimit,
                    valueLowerLimit = valueLowerLimit,
                )
            }
            if (type == PERCENTAGE && integerValue !in BPS_VALID_RANGE) {
                throw ProductValidationException(
                    type = PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE.localizationKey,
                    ),
                )
            }

            attributeValue.attribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>() to integerValue
        }

        // Get all numerical attribute by source that are currently or ever were linked to the product
        val existingIntegerDbProductTaxonomyAttributeByToken =
            dbProduct.getTaxonomyAttributeValues(includeDeleted = true)
                .asSequence().filter {
                    it.taxonomyAttribute.type in listOf(PERCENTAGE, INTEGER, DECIMAL) && it.source == source
                }.associateBy { it.taxonomyAttribute.token }

        for ((attributeToken, integerValue) in integerAttributeBpsValueByAttributeToken) {
            val existingDbProductTaxonomyAttribute = existingIntegerDbProductTaxonomyAttributeByToken[attributeToken]

            if (existingDbProductTaxonomyAttribute != null) {
                // Re-link numerical attributes and update value if it was linked to the product before at some point
                existingDbProductTaxonomyAttribute.deleted = false
                existingDbProductTaxonomyAttribute.intValue = integerValue
                session.update(existingDbProductTaxonomyAttribute)
            } else {
                // Create new link to numerical attribute if the product was never linked to theis attribute before
                val newDbProductTaxonomyAttributeValue = productTaxonomyAttributeValueFactory
                    .createNumericProductTaxonomyAttributeValue(
                        session = session,
                        dbTaxonomyAttribute = dbTaxonomyAttributesByToken.getValue(attributeToken),
                        dbProduct = dbProduct,
                        integerValue = integerValue,
                        source = source,
                    )
                dbProduct.addTaxonomyAttributeValue(newDbProductTaxonomyAttributeValue)
            }
        }

        // Un-link any existing numerical attributes that were not specified in attributeValues
        val percentageAttributesTokensToRemove =
            (existingIntegerDbProductTaxonomyAttributeByToken.keys - integerAttributeBpsValueByAttributeToken.keys)
        for (attributeToken in percentageAttributesTokensToRemove) {
            val dbProductTaxonomyAttributeValue =
                existingIntegerDbProductTaxonomyAttributeByToken.getValue(attributeToken)
            dbProductTaxonomyAttributeValue.deleted = true
            session.update(dbProductTaxonomyAttributeValue)
        }
    }

    private fun updateStringAttributeValues(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        source: ProductAttributeValueSource,
        localeKey: LocaleKey,
    ) {
        val attributeTokens = attributeValues.mapNotNullToSet { it.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() }

        val dbTaxonomyAttributesByToken = taxonomyAttributeFetcher.getAttributesByToken(
            session = session,
            tokens = attributeTokens,
            eagerLoadAttributeValues = true,
        ).associateBy { it.token }

        val stringAttributeValueByAttributeToken = validateAndGetStringAttributeValueByAttributeToken(
            session = session,
            dbProduct = dbProduct,
            dbTaxonomyAttributesByToken = dbTaxonomyAttributesByToken,
            attributeValues = attributeValues,
        )

        // Get all string attribute by source that are currently or ever were linked to the product
        val existingStringDbProductTaxonomyAttributeByToken =
            dbProduct.getTaxonomyAttributeValues(includeDeleted = true)
                .asSequence()
                .filter {
                    it.taxonomyAttribute.type in listOf(TEXT) && it.source == source
                }.associateBy { it.taxonomyAttribute.token }

        for ((attributeToken, stringValue) in stringAttributeValueByAttributeToken) {
            val existingDbProductTaxonomyAttribute = existingStringDbProductTaxonomyAttributeByToken[attributeToken]

            if (existingDbProductTaxonomyAttribute != null) {
                // Re-link percentage attributes and update value if it was linked to the product before at some point
                existingDbProductTaxonomyAttribute.deleted = false
                existingDbProductTaxonomyAttribute.setStrValue(session, stringValue, localeKey)
                session.update(existingDbProductTaxonomyAttribute)
            } else {
                // Create new link to percentage attribute if the product was never linked to theis attribute before
                val newDbProductTaxonomyAttributeValue = productTaxonomyAttributeValueFactory
                    .createStringProductTaxonomyAttributeValue(
                        session = session,
                        dbTaxonomyAttribute = dbTaxonomyAttributesByToken.getValue(attributeToken),
                        dbProduct = dbProduct,
                        stringValue = stringValue,
                        source = source,
                        localeKey = localeKey,
                    )
                dbProduct.addTaxonomyAttributeValue(newDbProductTaxonomyAttributeValue)
            }
        }

        // Un-link any existing string attributes that were not specified in attributeValues
        val stringAttributesTokensToRemove =
            (existingStringDbProductTaxonomyAttributeByToken.keys - stringAttributeValueByAttributeToken.keys)
        for (attributeToken in stringAttributesTokensToRemove) {
            val dbProductTaxonomyAttributeValue =
                existingStringDbProductTaxonomyAttributeByToken.getValue(attributeToken)
            dbProductTaxonomyAttributeValue.deleted = true
            session.update(dbProductTaxonomyAttributeValue)
        }
    }

    // We need to validate a new string attribute value before linking it to the product
    private fun validateAndGetStringAttributeValueByAttributeToken(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        dbTaxonomyAttributesByToken: Map<Token<TAXONOMY_ATTRIBUTE>, DbTaxonomyAttribute>,
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): Map<Token<TAXONOMY_ATTRIBUTE>, String> {
        // Ideally, we should perform these validations in the ProductValidator. But before moving all this there, we
        // should understand if the request is missing fields like ProductTaxonomyType and valueUpperLimit in the
        // ProductTaxonomyAttribute proto. If not, we should move these validations to the ProductValidator.
        return attributeValues.associate { attributeValue ->
            val singleValue = attributeValue.values.singleOrNull()
                ?: throw badRequest(
                    "String attributes must have a single value. " +
                        "AttributeValue: $attributeValue for  Product: ${dbProduct.token}",
                )

            requireRequest(singleValue.token == null) {
                "String attributes can't link to a taxonomy attribute value."
            }

            if (singleValue.strValue.isNullOrBlank()) {
                throw ProductValidationException(
                    type = BLANK_STRING_ATTRIBUTE_VALUE,
                    localizedMessage = LocalizedMessage(
                        BLANK_STRING_ATTRIBUTE_VALUE.localizationKey,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        BLANK_STRING_ATTRIBUTE_VALUE.localizationKey,
                    ),
                )
            }

            val stringValue = singleValue.strValue!!
            val dbTaxonomyAttribute = dbTaxonomyAttributesByToken.getValue(attributeValue.attribute!!.token!!.toToken())
            val valueUpperLimit = dbTaxonomyAttribute.valueUpperLimit

            if (valueUpperLimit != null && stringValue.length > valueUpperLimit) {
                throw ProductValidationException(
                    type = STRING_ATTRIBUTE_VALUE_TOO_LONG,
                    localizedMessage = LocalizedMessage(
                        STRING_ATTRIBUTE_VALUE_TOO_LONG.localizationKey,
                        valueUpperLimit,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        STRING_ATTRIBUTE_VALUE_TOO_LONG.localizationKey,
                        valueUpperLimit,
                    ),
                )
            }

            attributeValue.attribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>() to stringValue
        }
    }

    private fun validateNumericalAttribute(integerValue: Long, valueUpperLimit: Long?, valueLowerLimit: Long?) {
        val isOutOfRange = (valueLowerLimit != null && integerValue < valueLowerLimit)
            || (valueUpperLimit != null && integerValue > valueUpperLimit)

        if (isOutOfRange) {
            throw ProductValidationException(
                type = NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE,
                localizedMessage = LocalizedMessage(
                    NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE.localizationKey,
                    valueLowerLimit ?: "INT_MIN",
                    valueUpperLimit ?: "INT_MAX",
                ),
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    "product.validation.numeric_attribute_value_out_of_range",
                    valueLowerLimit ?: "INT_MIN",
                    valueUpperLimit ?: "INT_MAX",
                ),
            )
        }
    }
}
