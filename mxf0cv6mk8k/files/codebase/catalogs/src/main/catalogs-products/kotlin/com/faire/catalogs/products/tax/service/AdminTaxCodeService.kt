package com.faire.catalogs.products.tax.service

import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.ProductOptionAvalaraTaxCodeQueries
import com.faire.catalogs.persistence.tax.queries.TaxonomyTypeAvalaraTaxCodeQueries
import com.faire.catalogs.proto.ProductOptionAvalaraTaxCodeMapping
import com.faire.catalogs.proto.TaxonomyTypeAvalaraTaxCodeMapping
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

@Singleton
internal class AdminTaxCodeService @Inject constructor(
    private val taxonomyTypeAvalaraTaxCodeFactory: DbTaxonomyTypeAvalaraTaxCode.Factory,
    private val productOptionAvalaraTaxCodeFactory: DbProductOptionAvalaraTaxCode.Factory,
    private val transactor: Transactor,
) {
    fun getTaxonomyTypeTaxCodeMappings(): List<TaxonomyTypeAvalaraTaxCodeMapping> {
        return transactor.callReplicaReadOnly { session ->
            TaxonomyTypeAvalaraTaxCodeQueries.findAll(session).map { taxCode ->
                TaxonomyTypeAvalaraTaxCodeMapping(
                    taxonomyTypeToken = taxCode.taxonomyTypeToken.id,
                    taxonomyTypeName = taxCode.taxonomyType?.name,
                    avalaraTaxCode = taxCode.avalaraTaxCode,
                    isRisky = taxCode.isRisky,
                )
            }
        }
    }

    fun upsertTaxonomyTypeTaxCodeMapping(
        taxonomyTypeToken: Token<TokenType.TAXONOMY_TYPE>,
        avalaraTaxCode: String,
        isRisky: Boolean,
    ): TaxonomyTypeAvalaraTaxCodeMapping {
        return transactor.callPrimary { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, taxonomyTypeToken)
            // ToDo: (yianWu) Catch this exception upstream in the WebAction
            requireNotNull(dbTaxonomyType) { "Taxonomy type with token ${taxonomyTypeToken.id} does not exist" }
            val existingMapping = TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(session, taxonomyTypeToken)
            val upsertedMapping = if (existingMapping != null) {
                existingMapping.updateAvalaraTaxCode(avalaraTaxCode)
                existingMapping.setIsRisky(isRisky)
                session.update(existingMapping)
            } else {
                taxonomyTypeAvalaraTaxCodeFactory.create(
                    session = session,
                    taxonomyTypeToken = dbTaxonomyType.token,
                    avalaraTaxCode = avalaraTaxCode,
                    isRisky = isRisky,
                )
            }
            TaxonomyTypeAvalaraTaxCodeMapping(
                taxonomyTypeToken = upsertedMapping.taxonomyTypeToken.id,
                taxonomyTypeName = upsertedMapping.taxonomyType?.name,
                avalaraTaxCode = upsertedMapping.avalaraTaxCode,
                isRisky = upsertedMapping.isRisky,
            )
        }
    }

    fun getProductOptionTaxCodeMappingsByProductOptionToken(
        productOptionToken: Token<TokenType.PRODUCT_OPTION>,
    ): List<ProductOptionAvalaraTaxCodeMapping> {
        return getProductOptionTaxCodeMappingsByTokens(listOf(productOptionToken))
    }

    fun getProductOptionTaxCodeMappingsByProductToken(
        productToken: Token<TokenType.PRODUCT>,
    ): List<ProductOptionAvalaraTaxCodeMapping> {
        val productOptionTokens = transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.findOptionTokensForProducts(session, listOf(productToken))
        }[productToken]?.toList() ?: listOf()
        return getProductOptionTaxCodeMappingsByTokens(productOptionTokens)
    }

    fun upsertProductOptionTaxCodeMappingByProductOptionToken(
        productOptionToken: Token<TokenType.PRODUCT_OPTION>,
        avalaraTaxCode: String,
    ): List<ProductOptionAvalaraTaxCodeMapping> {
        return upsertProductOptionTaxCodeMappingsByTokens(listOf(productOptionToken), avalaraTaxCode)
    }

    fun upsertProductOptionTaxCodeMappingByProductToken(
        productToken: Token<TokenType.PRODUCT>,
        avalaraTaxCode: String,
    ): List<ProductOptionAvalaraTaxCodeMapping> {
        val productOptionTokens = transactor.callReplicaReadOnly { session ->
            ProductOptionQueries.findOptionTokensForProducts(session, listOf(productToken))
        }[productToken]?.toList() ?: listOf()
        return upsertProductOptionTaxCodeMappingsByTokens(productOptionTokens, avalaraTaxCode)
    }

    private fun getProductOptionTaxCodeMappingsByTokens(
        productOptionTokens: List<Token<TokenType.PRODUCT_OPTION>>,
    ): List<ProductOptionAvalaraTaxCodeMapping> {
        return transactor.callReplicaReadOnly { session ->
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokens(session, productOptionTokens).map { taxCode ->
                ProductOptionAvalaraTaxCodeMapping(
                    productOptionToken = taxCode.productOptionToken.id,
                    avalaraTaxCode = taxCode.avalaraTaxCode,
                    source = taxCode.source,
                )
            }
        }
    }

    private fun upsertProductOptionTaxCodeMappingsByTokens(
        productOptionTokens: List<Token<TokenType.PRODUCT_OPTION>>,
        avalaraTaxCode: String,
    ): List<ProductOptionAvalaraTaxCodeMapping> {
        return transactor.callPrimary { session ->
            productOptionTokens.mapNotNull { currentProductOptionToken ->
                val existingMapping = ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, currentProductOptionToken)
                val upsertedMapping = if (existingMapping != null) {
                    existingMapping.setAvalaraTaxCode(avalaraTaxCode, "Admin")
                    session.update(existingMapping)
                } else {
                    val dbProductOption = ProductOptionQueries.findByTokenOrNull(session, currentProductOptionToken)
                    if (dbProductOption == null) {
                        logger.warn(
                            "Attempted to upsert option-level tax code mappings for non-existent product option " +
                                "with token ${currentProductOptionToken.id}",
                        )
                        return@mapNotNull null
                    }
                    productOptionAvalaraTaxCodeFactory.create(
                        session = session,
                        productOptionToken = dbProductOption.token,
                        avalaraTaxCode = avalaraTaxCode,
                        source = "Admin",
                    )
                }
                ProductOptionAvalaraTaxCodeMapping(
                    productOptionToken = upsertedMapping.productOptionToken.id,
                    avalaraTaxCode = upsertedMapping.avalaraTaxCode,
                    source = upsertedMapping.source,
                )
            }
        }
    }
}
