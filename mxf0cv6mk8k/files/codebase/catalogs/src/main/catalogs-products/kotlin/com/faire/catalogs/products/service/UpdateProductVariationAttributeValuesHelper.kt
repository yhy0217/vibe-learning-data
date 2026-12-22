package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.persistence.taxonomy.service.CatalogTaxonomyAttributeFetcher
import com.faire.catalogs.products.service.ProductVariationAttributeEditor
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.data.ProductVariationValueTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.SupportedTargets.PRODUCT_ONLY
import com.faire.proto.data.TaxonomyAttributeAndValues
import com.faire.proto.data.TaxonomyAttributeValue
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@TagProductArea(ProductArea.TAXONOMY)
@Singleton
internal class UpdateProductVariationAttributeValuesHelper @Inject constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val productVariantAttributeEditor: ProductVariationAttributeEditor,
    private val taxonomyAttributeFetcher: CatalogTaxonomyAttributeFetcher,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    fun updateProductVariationAttributeValues(
        productToken: Token<PRODUCT>,
        attributeSetVersion: Long,
    ) {
        return transactor.callPrimary { session ->
            val dbProduct = productFetcher.findMutableByToken(session, productToken)

            val lockVersion = productVariantAttributeEditor.getOrCreateOptimisticVersionLock(session, dbProduct)
            if (lockVersion != attributeSetVersion) {
                error("Product variation attribute values have been updated since the job was enqueued")
            }

            val taxonomyTypeToken = dbProduct.taxonomyTypeToken
                ?: throw IllegalStateException("Product has no taxonomy type")

            val variantMap = dbProduct.variationMap.entries.associate { variantMapEntry ->
                VariantName(variantMapEntry.name.normalizedName) to variantMapEntry.values.map { VariantValue(it) }
            }

            val attributesAndValues = loadBrandSourcedAttributesAndValuesForType(session, taxonomyTypeToken)

            // This validates current saved ProductVariationAttributes and remove stale data, like deleted attributes
            val existingEntries = productVariantAttributeEditor.validateVariationAttributes(
                session,
                productVariantAttributeEditor.getProductVariationAttributes(session, dbProduct.token),
            )

            // Match attributes to variant values based on the name
            val variantToAttributeMapping =
                mapVariantsToAttributes(session, existingEntries, attributesAndValues, variantMap)

            mergeWithExistingTags(existingEntries, variantToAttributeMapping)

            saveVariantAttributeMapping(session, productToken, variantToAttributeMapping, attributeSetVersion)

            JobRun.done()
        }
    }

    // Returns a mutable map to prevent needing to copy the map
    private fun mapVariantsToAttributes(
        session: ReadSession,
        existingEntries: List<ProductVariationMapTaxonomyAttributes>,
        attributes: List<TaxonomyAttributeAndValues>,
        variantNamesAndValues: Map<VariantName, List<VariantValue>>,
    ): MutableMap<VariantName, VariationEntryAttributes> {
        val attributeTokens = existingEntries.map {
            it.taxonomyAttribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()
        }
        val fetchedAttributes = if (attributeTokens.isEmpty()) {
            mapOf()
        } else {
            taxonomyAttributeFetcher
                .getAttributesByToken(session, attributeTokens, eagerLoadAttributeValues = true)
                .associateBy { it.token }
        }

        val valueTexts = taxonomyAttributeFetcher.getLocalizedValueTexts(
            session = session,
            values = fetchedAttributes.values.flatMap { it.taxonomyAttributeValues },
            localeKey = localeKeyProvider.get(),
        )

        val existingAttributeMappings = existingEntries.associate { existingEntry ->
            val token = existingEntry.taxonomyAttribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()
            val attribute = requireNotNull(fetchedAttributes[token]) {
                "Expected taxonomy attribute $token after validateVariationAttributes"
            }

            existingEntry.productVariationName!!.lowercase() to TaxonomyAttributeAndValues(
                attribute = TaxonomyAttribute(token = attribute.token.id),
                values = attribute.taxonomyAttributeValues.map { attrValue ->
                    TaxonomyAttributeValue(
                        token = attrValue.token.id,
                        value_ = valueTexts.getValue(attrValue.token),
                    )
                },
            )
        }

        val attributeMap = attributes.associateBy { it.attribute!!.name!!.lowercase() }

        val productVariantAttributes = mutableMapOf<VariantName, VariationEntryAttributes>()

        for ((variantName, variantValues) in variantNamesAndValues) {
            val attributeAndValues = existingAttributeMappings[variantName.name.lowercase()]
                ?: attributeMap[variantName.name.lowercase()]

            val variantEntry = productVariantAttributes.getOrPut(variantName) {
                VariationEntryAttributes(
                    attributeAndValues?.attribute?.token?.toToken(),
                    mutableMapOf(),
                )
            }.variantValuesToAttributeValues

            val attributeValues = attributeAndValues?.values ?: listOf()
            for (variantValue in variantValues) {
                val filteredAttributeValues = attributeValues.asSequence()
                    .filter { attributeValue ->
                        variantValue.value.equals(attributeValue.value_, ignoreCase = true)
                    }
                    .map { it.token!!.toToken<TAXONOMY_ATTRIBUTE_VALUE>() }
                    .toList()

                variantEntry[variantValue] = filteredAttributeValues
            }
        }

        return productVariantAttributes
    }

    private fun loadBrandSourcedAttributesAndValuesForType(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): List<TaxonomyAttributeAndValues> {
        val typeAttributeValues = taxonomyAttributeFetcher
            .getBrandSourcedTypeAttributeValues(session, taxonomyTypeToken)
            .filter { it.taxonomyAttribute != null && it.taxonomyAttribute!!.supportedTargets != PRODUCT_ONLY }

        val (dbFreeForm, dbConstrained) = typeAttributeValues.partition {
            it.taxonomyAttribute!!.isFreeFormAttribute()
        }

        val localeKey = localeKeyProvider.get()
        val attributeNames = taxonomyAttributeFetcher.getLocalizedAttributeNames(
            session = session,
            attributes = typeAttributeValues.mapNotNull { it.taxonomyAttribute }.distinctBy { it.token },
            localeKey = localeKey,
        )
        val valueTexts = taxonomyAttributeFetcher.getLocalizedValueTexts(
            session = session,
            values = dbConstrained.mapNotNull { it.taxonomyAttributeValue },
            localeKey = localeKey,
        )

        val freeFormProtos = dbFreeForm
            .distinctBy { it.taxonomyAttribute!!.token }
            .map { tav ->
                val attr = tav.taxonomyAttribute!!
                TaxonomyAttributeAndValues(
                    attribute = TaxonomyAttribute(
                        token = attr.token.id,
                        name = attributeNames.getValue(attr.token),
                    ),
                    values = listOf(),
                )
            }

        val constrainedProtos = dbConstrained
            .groupBy { it.taxonomyAttribute!! }
            .map { (attr, rows) ->
                // Sort by `sequence` to match the other matching branch's @OrderBy("sequence ASC").
                val values = rows.mapNotNull { it.taxonomyAttributeValue }.sortedBy { it.sequence }
                TaxonomyAttributeAndValues(
                    attribute = TaxonomyAttribute(
                        token = attr.token.id,
                        name = attributeNames.getValue(attr.token),
                    ),
                    values = values.map { v ->
                        TaxonomyAttributeValue(
                            token = v.token.id,
                            value_ = valueTexts.getValue(v.token),
                        )
                    },
                )
            }

        return freeFormProtos + constrainedProtos
    }

    /**
     * Updates [mapping] with any existing tags for the product, as long as the variants still exist. This function
     * expects that [mapping] contains all of the variant names and values for the product, even if there is no
     * corresponding attribute or value.
     *
     * Accepts/returns a mutable map to prevent needing to copy the map
     */
    private fun mergeWithExistingTags(
        existingEntries: List<ProductVariationMapTaxonomyAttributes>,
        mapping: MutableMap<VariantName, VariationEntryAttributes>,
    ) {
        for (existingEntry in existingEntries) {
            val variantName = VariantName(existingEntry.productVariationName!!)
            // If the existing mapping is out of date for the current variant map or is missing, ignore it
            if (variantName !in mapping.keys || existingEntry.variationValuesAndAttributeValues.isEmpty()) {
                continue
            }

            // Overwrite the mapping in [mapping] with the existing one
            val valueAttributeMap = mapping.getValue(variantName).variantValuesToAttributeValues
            for (existingValue in existingEntry.variationValuesAndAttributeValues) {
                val variantValue = VariantValue(existingValue.productVariationValue!!)
                // If the existing mapping is out of date for the current variant map or is missing, ignore it
                if (variantValue !in valueAttributeMap.keys || existingValue.taxonomyAttributeValues.isEmpty()) {
                    continue
                }

                val existingAttributeValues = existingValue.taxonomyAttributeValues.map {
                    it.token!!.toToken<TAXONOMY_ATTRIBUTE_VALUE>()
                }
                // Existing tags take precedence over the generated mapping
                valueAttributeMap[variantValue] = existingAttributeValues
            }
        }
    }

    private fun saveVariantAttributeMapping(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        attributes: Map<VariantName, VariationEntryAttributes>,
        expectedOptimisticLockVersion: Long,
    ) {
        val updateRequest = attributes.mapNotNull { (variantName, entry) ->
            val attributeToken = entry.attributeToken?.id
            val variantValueToAttributeValues = entry.variantValuesToAttributeValues

            // If this variant has no attribute or attribute values associated with it,
            // remove it from the update request
            if (attributeToken == null) return@mapNotNull null

            ProductVariationMapTaxonomyAttributes(
                productVariationName = variantName.name,
                taxonomyAttribute = ProductTaxonomyAttribute(
                    token = attributeToken,
                ),
                variationValuesAndAttributeValues = variantValueToAttributeValues
                    .map { (variantValue, attributeValues) ->
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = variantValue.value,
                            taxonomyAttributeValues = attributeValues.map {
                                ProductTaxonomyAttributeValue(token = it.id)
                            },
                        )
                    },
            )
        }

        productVariantAttributeEditor.updateProductVariationAttributes(
            session,
            productToken,
            updateRequest,
            expectedOptimisticLockVersion = expectedOptimisticLockVersion,
        )
    }

    @JvmInline
    private value class VariantName(
        // TODO(FD-181290): update name type to EntryValue
        val name: String,
    )

    @JvmInline
    private value class VariantValue(val value: String)

    private data class VariationEntryAttributes(
        val attributeToken: Token<TAXONOMY_ATTRIBUTE>?,
        val variantValuesToAttributeValues: MutableMap<VariantValue, List<Token<TAXONOMY_ATTRIBUTE_VALUE>>>,
    )
}
