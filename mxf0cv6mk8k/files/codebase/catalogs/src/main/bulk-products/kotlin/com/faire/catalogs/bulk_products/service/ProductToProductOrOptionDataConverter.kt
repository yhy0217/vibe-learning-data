package com.faire.catalogs.bulk_products.service

import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRIMARY_OCCASION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_AESTHETIC
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_FIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SECONDARY_OCCASION
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType.CASE_PACK
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType.OPEN_PACK
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.protos.activeCustomizationsV2
import com.faire.core.protos.findCharge
import com.faire.core.protos.findTesterPrice
import com.faire.localization.LocaleKey
import com.faire.product.ProductTaxProfileReader
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Product
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductInformation.FieldName.BEAUTY_AND_WELLNESS_INGREDIENTS
import com.faire.proto.data.ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.columns.ColumnIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductToProductOrOptionDataConverter @Inject constructor(
    private val productTaxProfileReader: ProductTaxProfileReader,
    private val internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    private val attributeTokenLookupProvider:
    AttributeColumnIdentifierToAttributeTokenLookupProvider,
    private val taxonomyLoader: BaseTaxonomyLoader,
) {

    /** Converts only the product, so product-option-specific fields will be null */
    fun convertProduct(
        product: Product,
        customLeadTime: CustomLeadTimeBounds? = null,
    ): ProductOrOptionData {
        val attributes = attributeTokenLookupProvider.getMapping()

        val firstOption = product.options.firstOrNull()
        val reducedTaxRate = firstOption?.token?.let { optionToken ->
            val rates = productTaxProfileReader.getReducedRatesForOptions(setOf(optionToken.toToken()))
                .getValue(optionToken.toToken())
            val pickerCountry = if (rates.size > 1) {
                product.brandToken?.toToken<BRAND>()?.let { brandToken ->
                    internalBrandTaxRatesClient.getApplicableTaxCountryForBrand(brandToken)
                }
            } else {
                null
            }
            ProductSheetReducedTaxRateResolver.sheetRateForExport(rates, pickerCountry)
        }
        return product.run {
            val shipByStartDate = expectedShipDate?.let { DateTimes.fromMillis(it) }
            val moqType = calculateMoqType()
            val minOrderQuantity = if (moqType == OPEN_PACK) {
                perStyleMinOrderQuantity?.toInt()
            } else {
                minOrderQuantity?.toInt()
            }

            val customizationsV2 = activeCustomizationsV2()
            val activeCustomizations = customizationsV2?.customizations.orEmpty()
            val existingCustomLeadTimeRange = customLeadTime
                ?.takeIf { customizationsV2 != null }
                ?.let { CustomLeadTimeRange.fromBounds(it) }
            val productOrOptionAttributes = mutableMapOf<ColumnIdentifier, ProductTaxonomyAttributeValues?>()
            for ((key, value) in attributes) {
                productOrOptionAttributes[key] = findAttributeAndValues(
                    attributeToken = value,
                    productColumnIdentifier = key,
                    candidates = attributeValues,
                )
            }
            ProductOrOptionData(
                existingProduct = this,
                token = token,
                brandToken = brandToken?.toToken(),
                status = ProductOrOptionStatus.from(this),
                productType = getTaxonomyTypeName(this.taxonomyType?.token),
                cleanProductType = this.taxonomyType?.cleanName,
                targetCustomer = this.taxonomyType?.targetCustomerDisplayName,
                name = name,
                description = description,
                caseQuantity = unitMultiplier?.toInt(),
                minOrderQuantityType = moqType,
                minOrderQuantity = minOrderQuantity,
                fabricContent = productInformation.singleOrNull { it.fieldName == APPAREL_FABRIC_CONTENT }?.fieldContent,
                ingredients = productInformation.singleOrNull {
                    it.fieldName in setOf(FOOD_AND_BEVERAGE_INGREDIENTS, BEAUTY_AND_WELLNESS_INGREDIENTS)
                }?.fieldContent,
                attributes = productOrOptionAttributes,
                madeInCountry = Country.fromIsoCode(madeInCountry),
                productImages = images.mapNotNull { it.url },
                preorderable = preorderable,
                shipByStartDate = shipByStartDate,
                shipByEndDate = expectedShipWindowDays?.let { shipByStartDate?.plusDays(it.toInt()) },
                orderByDate = orderByDate?.let { DateTimes.fromMillis(it) },
                keepActivePastOrderByDate = keepActivePastOrderByDate,
                createdAt = createdAt?.let { DateTimes.fromMillis(it) },
                testerPrice = findTesterPrice(Country.USA),
                canadianTesterPrice = findTesterPrice(Country.CAN),
                ukTesterPrice = findTesterPrice(Country.GBR),
                euTesterPrice = findTesterPrice(CountryGroup.EUROPEAN_UNION),
                australianTesterPrice = findTesterPrice(Country.AUS),
                mexicanTesterPrice = findTesterPrice(Country.MEX),
                hasCustomization = customizationsV2 != null,
                customizationCharge = customizationsV2?.findCharge(Country.USA),
                canadianCustomizationCharge = customizationsV2?.findCharge(Country.CAN),
                ukCustomizationCharge = customizationsV2?.findCharge(Country.GBR),
                euCustomizationCharge = customizationsV2?.findCharge(CountryGroup.EUROPEAN_UNION),
                australianCustomizationCharge = customizationsV2?.findCharge(Country.AUS),
                mexicanCustomizationCharge = customizationsV2?.findCharge(Country.MEX),
                customizationInputRequired = customizationsV2?.required,
                customizationInputLimit = activeCustomizations.firstOrNull()?.retailerInputMaxChars?.toInt(),
                customizationInstructions = customizationsV2?.instructions,
                customizationGroups = CustomizationGroupData.groupsFor(activeCustomizations),
                customLeadTimeRange = existingCustomLeadTimeRange,
                existingCustomLeadTimeRange = existingCustomLeadTimeRange,
                customizationMOQ = customizationsV2?.minOrderQuantity?.toInt(),
                continueSellingWhenOutOfStock = allowSalesWhenOutOfStock,
                bestSeller = makerBestSeller,
                reducedTaxRate = reducedTaxRate,
                productTranslationOverrides = translationOverrides.map { translationOverride ->
                    InternalTranslationOverride(
                        fieldName = translationOverride.fieldName!!,
                        localeKey = LocaleKey.fromProto(translationOverride.locale!!),
                        value = translationOverride.fieldValue,
                    )
                }.toMutableList(),
            )
        }
    }

    /** Converts the product with product-option-specific fields populated */

    fun convertProductWithOptions(
        product: Product,
        option: ProductOption,
        brandManagedOnHandQuantity: InventoryQuantity?,
        faireManagedOnHandQuantity: InventoryQuantity? = null,
        fulfillmentBarcode: String? = null,
        continueSellingWhenOutOfStock: Boolean? = product.allowSalesWhenOutOfStock,
        customLeadTime: CustomLeadTimeBounds? = null,
    ): ProductOrOptionData {
        check(product.options.contains(option)) { "The option does not belong to that product." }

        return convertProduct(product, customLeadTime).fillOptionLevelData(
            option = option,
            brandManagedOnHandQuantity = brandManagedOnHandQuantity,
            faireManagedOnHandQuantity = faireManagedOnHandQuantity,
            fulfillmentBarcode = fulfillmentBarcode,
            continueSellingWhenOutOfStock = continueSellingWhenOutOfStock,
        )
    }

    private fun findAttributeAndValues(
        attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        productColumnIdentifier: ProductColumnIdentifier,
        candidates: List<ProductTaxonomyAttributeValues>,
    ): ProductTaxonomyAttributeValues? {
        val matchedAttribute = candidates.singleOrNull { attributeAndValues ->
            attributeAndValues.attribute?.token == attributeToken.id
        } ?: return null

        if (matchedAttribute.values.isEmpty()) {
            return null
        }

        val attributeValues = when (productColumnIdentifier) {
            PRIMARY_FIT, PRIMARY_OCCASION, PRIMARY_AESTHETIC -> listOfNotNull(
                matchedAttribute.values.getOrNull(0),
            )
            SECONDARY_FIT, SECONDARY_OCCASION, SECONDARY_AESTHETIC -> listOfNotNull(
                matchedAttribute.values.getOrNull(1),
            )
            else -> {
                /**
                 * If a user is NOT using the redesigned spreadsheet, then
                 * - apparel attributes            must be single-value
                 * - food and beverage attributes  can be multi-value
                 *
                 * If a user IS using the redesigned spreadsheet, then
                 * - apparel attributes            can be multi-value
                 * - food and beverage attributes  can be multi-value
                 */
                val maxValues = if (productColumnIdentifier in listOf(CARE_INSTRUCTIONS, SEASON)) {
                    1
                } else {
                    matchedAttribute.attribute?.maxNumberOfValues?.toInt()
                }

                if (maxValues == null) {
                    matchedAttribute.values
                } else {
                    matchedAttribute.values.take(maxValues)
                }
            }
        }

        if (attributeValues.isEmpty()) {
            return null
        }

        return ProductTaxonomyAttributeValues(
            attribute = matchedAttribute.attribute,
            values = attributeValues,
        )
    }

    private fun getTaxonomyTypeName(token: String?): String? {
        if (token == null) {
            return null
        }
        return (taxonomyLoader.getTaxonomyTypeByTokenOrNull(token.toToken()) ?: throw ApiException.notFound(token)).name
    }
}

private fun Product.calculateMoqType(): MinOrderQuantityType {
    val perStyleMoq = perStyleMinOrderQuantity ?: return CASE_PACK

    return if (perStyleMoq > 0L) OPEN_PACK else CASE_PACK
}
