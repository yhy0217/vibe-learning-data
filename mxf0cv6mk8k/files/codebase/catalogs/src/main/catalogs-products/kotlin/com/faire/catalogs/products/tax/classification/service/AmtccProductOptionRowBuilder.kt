@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.catalogs.products.tax.classification.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

private const val LOAD_BY_TOKEN_CHUNK_SIZE = 100
private const val ATTRIBUTE_LANGUAGE = "ENG"

/**
 * Maps product options to [AmtccProductOptionRow] for CSV generation. Loads options by token only
 * (tokens were already produced by [AmtccProductOptionTokenFetcher] with risky + unmapped criteria).
 *
 * Manual CSV uses fixed columns A–K, then 30 × 4 attribute columns for product taxonomy attributes
 * (see [AmtccFileSchema.ProductOptions]). Multi-variation options use the same joined-value rules as
 * [com.faire.catalogs.persistence.entities.DbCatalogProductOption] for [AmtccProductOptionRow.productOptionName].
 */
@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccProductOptionRowBuilder @Inject constructor(
    private val transactor: Transactor,
) {

    fun buildProductOptionRows(productOptionTokens: List<Token<PRODUCT_OPTION>>): List<AmtccProductOptionRow> {
        if (productOptionTokens.isEmpty()) return listOf()
        return productOptionTokens
            .chunked(LOAD_BY_TOKEN_CHUNK_SIZE)
            .flatMap { tokenChunk ->
                transactor.callReplicaReadOnly { session ->
                    val optionsByToken = ProductOptionQueries.findByTokens(session, tokenChunk)
                        .associateBy { it.token }
                    val orderedOptions = tokenChunk.mapNotNull { token ->
                        optionsByToken[token] ?: run {
                            logger.warn(
                                "Product option not found for token; skipping row",
                                mapOf("productOptionToken" to token.id),
                            )
                            null
                        }
                    }
                    buildRows(orderedOptions)
                }
            }
    }

    private fun buildRows(options: List<DbCatalogProductOption>): List<AmtccProductOptionRow> {
        val rows = mutableListOf<AmtccProductOptionRow>()
        for (dbOption in options) {
            val product = dbOption.product
            if (product == null) {
                logger.warn(
                    "Product option has no product, skipping",
                    mapOf("productOptionToken" to dbOption.token.id),
                )
                continue
            }
            val taxonomyTypeName = product.taxonomyType?.name
            if (taxonomyTypeName == null) {
                logger.warn(
                    "Product has no taxonomy type, skipping",
                    mapOf("productToken" to product.token.id),
                )
                continue
            }
            val productOptionName = dbOption.getNameForLocale(LocaleKey.ENGLISH)?.takeUnless { it.isBlank() }
                ?: dbOption.getUntranslatedName().ifBlank { "default" }
            val productName = product.getNameForLocale(LocaleKey.ENGLISH)
            val productDescription = product.getDescriptionForLocale(LocaleKey.ENGLISH).orEmpty()
            val shortDescriptionEnglish = product.getDataForLocale(LocaleKey.ENGLISH)?.shortDescriptionTranslation?.text
                ?: product.shortDescription.orEmpty()

            val attributes = product.getTaxonomyAttributeValues(includeDeleted = false).map { attrValue ->
                AmtccAttributeEntry(
                    slug = attrValue.taxonomyAttribute.slug.id,
                    name = attrValue.taxonomyAttribute.name,
                    language = ATTRIBUTE_LANGUAGE,
                    value = attrValue.strValue
                        ?: attrValue.taxonomyAttributeValue?.value.orEmpty(),
                )
            }

            rows.add(
                AmtccProductOptionRow(
                    taxonomyTypeName = taxonomyTypeName,
                    productToken = product.token.id,
                    brandToken = dbOption.brandToken.id,
                    productOptionToken = dbOption.token.id,
                    productOptionName = productOptionName,
                    globalTradeItemNumber = dbOption.globalTradeItemNumber?.code.orEmpty(),
                    tariffCode = dbOption.bestTariffCode.orEmpty(),
                    sku = dbOption.brandCode.orEmpty(),
                    productName = productName,
                    productDescription = productDescription,
                    shortDescriptionEnglish = shortDescriptionEnglish,
                    attributes = attributes,
                ),
            )
        }
        return rows
    }
}
