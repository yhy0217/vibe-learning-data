package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.persistence.ProductVariationMapQueries
import com.faire.layout.retailer_assistant.RetailerAssistantProductAttributeFormatter.MaterialFilterConfig
import com.faire.layout.taxonomy.LayoutLocalizedTaxonomyFetcher
import com.faire.layout.taxonomy.LayoutProductMetafieldsFetcher
import com.faire.layout.taxonomy.ProductTaxonomyAttributeValuesWithStringIdentifiers
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringId
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.producers.TaxonomyAttributeVisibilityResolver
import com.faire.persistence.Transactor
import com.faire.product_detail_page.producers.LayoutProductVariationTranslator
import com.faire.product_detail_page.producers.LayoutProductVariationTranslator.VariationStringIds
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RetailerAssistantProduct
import com.faire.proto.data.TaxonomyType
import com.faire.settings.CoreProductListingQualitySettings.GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import com.faire.settings.TaxonomySetting.PRODUCT_LANGUAGE_ATTRIBUTE_230307
import com.faire.taxonomy.ProductMetafield
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantProductTextLoader @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val localizedProductDataProvider: LocalizedProductDataProvider,
    private val localizedTaxonomyFetcher: LayoutLocalizedTaxonomyFetcher,
    private val productMetafieldsFetcher: LayoutProductMetafieldsFetcher,
) {
    fun load(
        productsByToken: Map<Token<PRODUCT>, LayoutProduct>,
        localeKey: LocaleKey,
        loadsVariationText: Boolean,
    ): ProductText {
        if (productsByToken.isEmpty()) {
            return ProductText(
                variationStringIdsByProductToken = mapOf(),
                variationTranslations = mapOf(),
                localizedTaxonomyTypesByToken = mapOf(),
                attributesByProductToken = mapOf(),
            )
        }

        val replicaText = loadReplicaText(productsByToken, localeKey, loadsVariationText)
        val candleAttributeTokens = settings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS).toSet()
        val excludedAttributeTokens = candleAttributeTokens +
            settings.get(PRODUCT_LANGUAGE_ATTRIBUTE_230307).toToken<TAXONOMY_ATTRIBUTE>().id
        val dedicatedSectionAttributes = TaxonomyAttributeVisibilityResolver.dedicatedSectionAttributes(settings)
        val materialFilterConfig = MaterialFilterConfig(
            lqMaterialsSlugs = buildSet {
                settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG).takeIf { it.isNotBlank() }?.let(::add)
                settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG).takeIf { it.isNotBlank() }?.let(::add)
            },
            structuredMaterialsSlugs = buildSet {
                addAll(settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS))
                addAll(settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS))
            },
            excludedStructuredAttributeTokens = candleAttributeTokens,
        )
        val visibleAttributeValuesByProductToken = replicaText.attributeValuesByProductToken
            .mapValues { (_, attributeValues) ->
                attributeValues.filter { attributeValue ->
                    RetailerAssistantProductAttributeFormatter.isIncluded(
                        attributeValues = attributeValue,
                        excludedAttributeTokens = excludedAttributeTokens,
                        dedicatedSectionAttributes = dedicatedSectionAttributes,
                    )
                }
            }
        val strValueStringIdsByProductToken = visibleAttributeValuesByProductToken
            .mapValues { (productToken, attributeValues) ->
                localizedProductDataProvider.getTaxonomyStrValueStringIds(
                    productToken = productToken,
                    stringIdentifiers = attributeValues.flatMap { it.strValueStringIdentifiers.filterNotNull() },
                )
            }
        val translations = localizedProductDataProvider.batchFetchProductStringTranslations(
            stringIdsByProductToken = productsByToken.keys.associateWith { productToken ->
                strValueStringIdsByProductToken[productToken]?.values.orEmpty() +
                    replicaText.variationStringIdsByProductToken[productToken]?.all.orEmpty()
            },
            localeKey = localeKey,
        )

        return ProductText(
            variationStringIdsByProductToken = replicaText.variationStringIdsByProductToken,
            variationTranslations = translations,
            localizedTaxonomyTypesByToken = replicaText.localizedTaxonomyTypesByToken,
            attributesByProductToken = productsByToken
                .mapNotNull { (productToken, product) ->
                    val attributeValues = visibleAttributeValuesByProductToken[productToken].orEmpty()
                    val metafields = replicaText.metafieldsByProductToken[productToken].orEmpty()
                    if (attributeValues.isEmpty() && metafields.isEmpty()) {
                        return@mapNotNull null
                    }
                    val formatted = RetailerAssistantProductAttributeFormatter.format(
                        attributeValues = attributeValues,
                        strValueTranslations = strValueStringIdsByProductToken[productToken].orEmpty()
                            .mapNotNull { (stringIdentifier, stringId) ->
                                translations[stringId]?.let { stringIdentifier to it }
                            }
                            .toMap(),
                        excludedAttributeTokens = excludedAttributeTokens,
                        dedicatedSectionAttributes = dedicatedSectionAttributes,
                        metafields = metafields,
                        optionMeasurements = product.options.map { it.measurements },
                        materialFilterConfig = materialFilterConfig,
                    )
                    productToken to formatted
                }
                .toMap(),
        )
    }

    private fun loadReplicaText(
        productsByToken: Map<Token<PRODUCT>, LayoutProduct>,
        localeKey: LocaleKey,
        loadsVariationText: Boolean,
    ): ReplicaText {
        val taxonomyTypeTokens = if (localeKey.hasSameLanguageAs(LocaleKey.ENGLISH)) {
            setOf()
        } else {
            productsByToken.values.mapNotNullToSet { it.taxonomyType?.token?.toToken<TAXONOMY_TYPE>() }
        }

        return transactor.callReplicaReadOnly { session ->
            ReplicaText(
                attributeValuesByProductToken = localizedTaxonomyFetcher.fetchProductTaxonomyAttributeValues(
                    session = session,
                    productTokens = productsByToken.keys,
                    localeKey = localeKey,
                ),
                metafieldsByProductToken = productMetafieldsFetcher.getMetafieldsForProducts(
                    session = session,
                    productTokens = productsByToken.keys,
                ),
                variationStringIdsByProductToken = if (loadsVariationText) {
                    ProductVariationMapQueries.findByProductTokens(session, productsByToken.keys)
                        .associate { variationMap ->
                            variationMap.productToken to LayoutProductVariationTranslator.collectStringIds(
                                session = session,
                                productToken = variationMap.productToken,
                                variationMap = variationMap,
                            )
                        }
                } else {
                    mapOf()
                },
                localizedTaxonomyTypesByToken = localizedTaxonomyFetcher.fetchTaxonomyTypes(
                    session = session,
                    tokens = taxonomyTypeTokens,
                    localeKey = localeKey,
                ),
            )
        }
    }

    private data class ReplicaText(
        val attributeValuesByProductToken: Map<Token<PRODUCT>, List<ProductTaxonomyAttributeValuesWithStringIdentifiers>>,
        val metafieldsByProductToken: Map<Token<PRODUCT>, List<ProductMetafield>>,
        val variationStringIdsByProductToken: Map<Token<PRODUCT>, VariationStringIds>,
        val localizedTaxonomyTypesByToken: Map<Token<TAXONOMY_TYPE>, TaxonomyType>,
    )

    /**
     * The session-locale text of the candidate products, kept apart from the cached products: the string ids and
     * translations [LayoutProductVariationTranslator] applies to option names, the taxonomy types read in a
     * non-English locale, and the formatted taxonomy attributes and product metafields.
     */
    data class ProductText(
        val variationStringIdsByProductToken: Map<Token<PRODUCT>, VariationStringIds>,
        val variationTranslations: Map<LocalizableStringId, String>,
        val localizedTaxonomyTypesByToken: Map<Token<TAXONOMY_TYPE>, TaxonomyType>,
        val attributesByProductToken: Map<Token<PRODUCT>, List<RetailerAssistantProduct.ProductAttribute>>,
    )

    companion object {
        internal fun localizedTaxonomyType(text: ProductText, product: LayoutProduct): TaxonomyType? {
            val taxonomyType = product.taxonomyType ?: return null

            return text.localizedTaxonomyTypesByToken[taxonomyType.token?.toToken<TAXONOMY_TYPE>()] ?: taxonomyType
        }
    }
}
