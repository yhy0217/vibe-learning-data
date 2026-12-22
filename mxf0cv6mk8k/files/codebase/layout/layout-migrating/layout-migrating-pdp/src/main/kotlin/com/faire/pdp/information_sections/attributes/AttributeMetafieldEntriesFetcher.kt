package com.faire.pdp.information_sections.attributes

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.UserTranslateStringUtils
import com.faire.common.toToken
import com.faire.localization.DoubleFormatter
import com.faire.localization.StringTranslator
import com.faire.pdp.information_sections.ProductInformationSectionsProvider.AttributeEntry
import com.faire.pdp.producers.TaxonomyAttributeVisibilityResolver
import com.faire.product.translation.MadeInUserTranslationFetcher
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.UserTranslatedAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeType.CONSTRAINED_STRING_MULTI
import com.faire.proto.data.TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE
import com.faire.proto.data.TaxonomyAttributeType.DECIMAL
import com.faire.proto.data.TaxonomyAttributeType.INTEGER
import com.faire.proto.data.TaxonomyAttributeType.LONG_STRING
import com.faire.proto.data.TaxonomyAttributeType.PERCENTAGE
import com.faire.proto.data.TaxonomyAttributeType.SELECT_CONSTRAINED_STRING
import com.faire.proto.data.TaxonomyAttributeType.SHORT_STRING
import com.faire.proto.data.TaxonomyAttributeType.TAXONOMY_ATTRIBUTE_TYPE_UNKNOWN
import com.faire.proto.data.TaxonomyAttributeType.TEXT
import com.faire.proto.data.UserTranslatedString
import com.faire.settings.CoreProductListingQualitySettings.GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import com.faire.settings.TaxonomySetting.PRODUCT_LANGUAGE_ATTRIBUTE_230307
import com.faire.taxonomy.EcoFriendlyTaxonomyUtils
import com.faire.taxonomy.TaxonomyAttributeAndValuesLoader
import com.faire.taxonomy.TaxonomyCoreSettings.FOOD_AND_BEVERAGE_CONTAINS_ATTRIBUTE_TOKEN
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import kotlin.math.pow

private const val LENGTH_THRESHOLD = 125
private val FOOD_AND_BEV_ATTRIBUTE_SLUGS = setOf("ta-diet", "ta-production")

/**
 * This provider is responsible for generating a list of AttributeEntry
 * for the Details subsection of a product.
 */
@Singleton
internal class AttributeMetafieldEntriesFetcher @Inject constructor(
    private val madeInUserTranslationFetcher: MadeInUserTranslationFetcher,
    private val stringTranslator: StringTranslator,
    private val ecoFriendlyTaxonomyUtils: EcoFriendlyTaxonomyUtils,
    private val settings: Settings,
    private val taxonomyAttributeAndValuesLoader: TaxonomyAttributeAndValuesLoader,
    private val doubleFormatter: DoubleFormatter,
) {
    fun generateEntries(
        product: Product,
        madeInCountry: Country?,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>,
    ): List<AttributeEntry> {
        val userTranslatedProductMadeIn = madeInCountry?.let {
            madeInUserTranslationFetcher.getUserTranslatedMadeIn(
                madeInCountry = madeInCountry,
                originalLocaleKey = null,
                userLocaleKey = null,
            )
        }
        val localizedMadeInCountry = madeInCountry?.let { stringTranslator.getCountryName(it) }
        val madeInAttributeEntry = when {
            userTranslatedProductMadeIn == null -> null
            localizedMadeInCountry == null -> AttributeEntry(
                text = userTranslatedProductMadeIn,
                attribute = null,
            )
            else -> AttributeEntry(
                text = userTranslatedProductMadeIn,
                attribute = UserTranslatedAttribute(
                    name = UserTranslateStringUtils.createForLocale(
                        stringTranslator.get("search_filters.filter_section.made_in"),
                    ),
                    value_ = UserTranslateStringUtils.createForLocale(
                        localizedMadeInCountry,
                    ),
                ),
            )
        }

        return listOfNotNull(madeInAttributeEntry) +
            generateDetailsAttributeEntries(
                product = product,
                taxonomyAttributes = taxonomyAttributes,
            )
    }

    fun generateDetailsAttributeEntries(
        product: Product,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> = mapOf(),
    ): List<AttributeEntry> {
        val productLanguageToken = settings.get(PRODUCT_LANGUAGE_ATTRIBUTE_230307).toToken<TAXONOMY_ATTRIBUTE>()

        val attributeEntries = filterAndConvertProductAttributeValuesToAttributeEntries(
            product = product,
            productLanguageToken = productLanguageToken,
            taxonomyAttributes = taxonomyAttributes,
        )

        val sortedEntries = sortAttributeEntries(attributeEntries)

        val productLanguageAttribute = product.attributeValues
            .firstOrNull { it.attribute?.token == productLanguageToken.id }
            ?.let { attributeValue ->
                generateAttributeEntryFromProductTaxonomyAttributeValue(
                    attributeValues = attributeValue,
                    taxonomyAttributes = taxonomyAttributes,
                )
            }

        return sortedEntries.noLineBreaks + listOfNotNull(productLanguageAttribute) + sortedEntries.withLineBreaks
    }

    fun generateAttributeEntryFromProductTaxonomyAttributeValue(
        attributeValues: ProductTaxonomyAttributeValues,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> = mapOf(),
    ): AttributeEntry {
        val taxonomyAttribute = attributeValues.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>()
            ?.let { taxonomyAttributes[it] }
        return AttributeEntry(
            text = formatEntry(attributeValues, taxonomyAttribute = taxonomyAttribute),
            attribute = formatAttributePairEntry(attributeValues, taxonomyAttribute = taxonomyAttribute),
        )
    }

    private fun filterAndConvertProductAttributeValuesToAttributeEntries(
        product: Product,
        productLanguageToken: Token<TAXONOMY_ATTRIBUTE>,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>,
    ): List<AttributeEntry> {
        val filteredAttributes = filterProductAttributeValues(
            attributeValues = product.attributeValues,
            productLanguageToken = productLanguageToken,
            taxonomyAttributes = taxonomyAttributes,
        )

        return filteredAttributes
            .sortedBy { attributeValue ->
                val token = attributeValue.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>()
                token?.let { taxonomyAttributes[it]?.name } ?: attributeValue.attribute?.name
            }
            .map { attributeValue ->
                generateAttributeEntryFromProductTaxonomyAttributeValue(
                    attributeValues = attributeValue,
                    taxonomyAttributes = taxonomyAttributes,
                )
            }
    }

    @VisibleForTesting
    internal fun filterProductAttributeValues(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        productLanguageToken: Token<TAXONOMY_ATTRIBUTE>,
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> = mapOf(),
    ): List<ProductTaxonomyAttributeValues> {
        val ecoFriendlyAttributeTokens = ecoFriendlyTaxonomyUtils.ecoFriendlyTaxonomyAttributeTokens()

        val gptGeneratedAttributeTokens by lazy {
            settings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS).toSet()
        }

        return attributeValues.asSequence()
            .filter { attributeValue ->
                TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(attributeValue, taxonomyAttributes)
            }
            .filter { it.attribute?.token?.toToken() !in ecoFriendlyAttributeTokens }
            .filter { attributeValue ->
                shouldIncludeAttribute(
                    attributeValue,
                    gptGeneratedAttributeTokens,
                )
            }
            .filter { it.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() != productLanguageToken }
            .toList()
    }

    private fun shouldIncludeAttribute(
        attributeValues: ProductTaxonomyAttributeValues,
        gptGeneratedAttributeTokens: Set<String>,
    ): Boolean {
        val attributeSlug = attributeValues.attribute?.slug
        val attributeToken = attributeValues.attribute?.token

        val isFoodAndBevAttribute = attributeSlug in FOOD_AND_BEV_ATTRIBUTE_SLUGS
        val isGptGeneratedAttribute = attributeToken in gptGeneratedAttributeTokens

        return !isFoodAndBevAttribute && !isGptGeneratedAttribute
    }

    private fun sortAttributeEntries(
        attributeEntries: List<AttributeEntry>,
    ): SortedAttributeEntries {
        val (noLineBreaks, withLineBreaks) = attributeEntries.partition {
            !(it.text.translated!!.contains("\n"))
        }

        val sortedNoBreaks = sortAttributeEntriesAlphabetically(noLineBreaks)
        val sortedWithBreaks = withLineBreaks.sortedBy { it.text.translated!! }

        return SortedAttributeEntries(sortedNoBreaks, sortedWithBreaks)
    }

    /**
     * Sorts attribute entries:
     * 1) Short entries (<=LENGTH_THRESHOLD) come before long entries
     * 2) Within short entries: alphabetically
     * 3) Within long entries: by ascending length, then alphabetically
     */
    private fun sortAttributeEntriesAlphabetically(
        attributeEntries: List<AttributeEntry>,
    ): List<AttributeEntry> {
        return attributeEntries.sortedWith(
            // Short entries (0) come before long entries (1)
            compareBy<AttributeEntry> { entry ->
                if (entry.text.translated!!.length > LENGTH_THRESHOLD) 1 else 0
            }
                // For long entries, sort by length ascending
                .thenBy { entry ->
                    val length = entry.text.translated!!.length
                    if (length > LENGTH_THRESHOLD) length else 0
                }
                // Then sort alphabetically
                .thenBy { it.text.translated!! },
        )
    }

    fun formatEntry(
        attributeValues: ProductTaxonomyAttributeValues,
        boldAttributeName: Boolean = false,
        taxonomyAttribute: TaxonomyAttribute? = null,
    ): UserTranslatedString {
        return UserTranslateStringUtils.createForLocale(
            translatedString = formatAttribute(
                attributeValues = attributeValues,
                boldAttributeName = boldAttributeName,
                taxonomyAttribute = taxonomyAttribute,
            ),
        )
    }

    fun formatAttributePairEntry(
        attributeValues: ProductTaxonomyAttributeValues,
        taxonomyAttribute: TaxonomyAttribute? = null,
    ): UserTranslatedAttribute {
        val attributePair = formatAttributePair(
            attributeValues = attributeValues,
            taxonomyAttribute = taxonomyAttribute,
        )
        return UserTranslatedAttribute(
            name = UserTranslateStringUtils.createForLocale(
                attributePair.name,
            ),
            value_ = UserTranslateStringUtils.createForLocale(
                attributePair.value,
            ),
        )
    }

    // keep in sync with formatAttributePair()
    private fun formatAttribute(
        attributeValues: ProductTaxonomyAttributeValues,
        boldAttributeName: Boolean = false,
        taxonomyAttribute: TaxonomyAttribute? = null,
    ): String {
        val type = taxonomyAttribute?.type ?: attributeValues.attribute?.type
        val name = taxonomyAttribute?.name ?: attributeValues.attribute?.name

        val containsAttributeToken = settings.get(FOOD_AND_BEVERAGE_CONTAINS_ATTRIBUTE_TOKEN)

        val values = formatAttributeValues(
            type = type,
            attributeValues = attributeValues,
            taxonomyAttribute = taxonomyAttribute,
        )

        return when {
            attributeValues.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() == containsAttributeToken -> {
                stringTranslator.get("product_information.contains", values)
            }
            name == null -> values
            boldAttributeName -> stringTranslator.get(
                "product_information.product_attribute",
                "<b>$name</b>",
                values,
            )
            else -> stringTranslator.get(
                "product_information.product_attribute",
                name,
                values,
            )
        }
    }

    // keep in sync with formatAttribute()
    private fun formatAttributePair(
        attributeValues: ProductTaxonomyAttributeValues,
        taxonomyAttribute: TaxonomyAttribute? = null,
    ): AttributePair {
        val type = taxonomyAttribute?.type ?: attributeValues.attribute?.type
        val name = taxonomyAttribute?.name ?: attributeValues.attribute?.name

        val containsAttributeToken = settings.get(FOOD_AND_BEVERAGE_CONTAINS_ATTRIBUTE_TOKEN)

        val values = formatAttributeValues(
            type = type,
            attributeValues = attributeValues,
            taxonomyAttribute = taxonomyAttribute,
        )

        return when {
            attributeValues.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() == containsAttributeToken -> {
                AttributePair(stringTranslator.get("product_information.contains_label"), values)
            }
            name == null -> AttributePair("", values)
            else -> AttributePair(name, values)
        }
    }

    private fun formatAttributeValues(
        type: TaxonomyAttributeType?,
        attributeValues: ProductTaxonomyAttributeValues,
        taxonomyAttribute: TaxonomyAttribute? = null,
    ): String {
        return when (type) {
            INTEGER -> attributeValues.values.first().intValue!!.toString()
            DECIMAL -> {
                val intValue = attributeValues.values.first().intValue!!
                val numberOfFractionalDigits = taxonomyAttribute?.numberOfFractionalDigits
                    ?: taxonomyAttributeAndValuesLoader.getAttributeAndValues(
                        attributeValues.attribute!!.token!!.toToken(),
                    ).attribute!!.numberOfFractionalDigits!!

                (intValue / 10.toDouble().pow(numberOfFractionalDigits.toDouble())).toString()
            }
            TEXT -> attributeValues.values.first().strValue!!
            PERCENTAGE -> {
                // Percentage values are stored in basis points
                doubleFormatter.formatPercent(attributeValues.values.first().intValue!! / 100.0)
            }
            TAXONOMY_ATTRIBUTE_TYPE_UNKNOWN,
            CONSTRAINED_STRING_SINGLE,
            CONSTRAINED_STRING_MULTI,
            SELECT_CONSTRAINED_STRING,
            SHORT_STRING,
            LONG_STRING,
            null,
            -> stringTranslator.concatenateListWithAnd(attributeValues.values.mapNotNull { it.value_ }.sorted())
        }
    }

    private data class AttributePair(
        val name: String,
        val value: String,
    )

    private data class SortedAttributeEntries(
        val noLineBreaks: List<AttributeEntry>,
        val withLineBreaks: List<AttributeEntry>,
    )
}
