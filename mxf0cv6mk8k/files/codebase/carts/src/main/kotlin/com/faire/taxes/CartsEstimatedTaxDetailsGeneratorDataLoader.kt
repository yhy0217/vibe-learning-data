package com.faire.taxes

import com.faire.address.Country
import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.carts.persistence.DbCategoryTreeNodeBrandTable
import com.faire.carts.persistence.DbCategoryTreeNodeProductTable
import com.faire.carts.persistence.ProductQueries
import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.taxes.EstimatedTaxDetailsGenerator.BrandPathIdentifiersCacheKey
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsEstimatedTaxDetailsGeneratorDataLoader @Inject constructor(
    private val transactor: Transactor,
) : EstimatedTaxDetailsGenerator.DataLoader {
    override fun getProductPathIdentifiers(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Set<String>> {
        val results = mutableMapOf<Token<PRODUCT>, Set<String>>()
        transactor.callReplicaReadOnly { session ->
            productTokens.chunked(IN_CLAUSE_CHUNK_SIZE).map { chunk ->
                val productTokenToProductIdentifiers = session
                    .createYawnProjectedCriteria(DbCategoryTreeNodeProductTable) { categoryTreeNodeProduct ->
                        addIn(categoryTreeNodeProduct.cid.productToken, chunk)
                        addEq(categoryTreeNodeProduct.deleted, false)
                        addEq(categoryTreeNodeProduct.categoryTreeName, CategoryTreeService.Companion.getTreeName())
                        project(
                            YawnProjections.pair(
                                categoryTreeNodeProduct.cid.productToken,
                                categoryTreeNodeProduct.categoryTreeNodePathIdentifier,
                            ),
                        )
                    }
                    .list()
                    .groupBy { it.first }
                    .mapValues { (_, rows) -> rows.mapToSet { it.second } }

                results.putAll(chunk.associateWith { productTokenToProductIdentifiers[it] ?: setOf() })
            }
        }

        return results
    }

    override fun getBrandPathIdentifiers(
        cacheKeys: Set<BrandPathIdentifiersCacheKey>,
    ): Map<BrandPathIdentifiersCacheKey, Set<String>> {
        val brandTokens = cacheKeys.mapToSet { it.brandToken }

        // See EstimatedTaxDetailsGenerator.DataLoader KDoc: carts has no node/tree replica to check
        // further, so this trusts the join row's own `deleted` flag.
        val cacheKeysToPathIdentifiers = transactor.callReplicaReadOnly { session ->
            session
                .createYawnProjectedCriteria(DbCategoryTreeNodeBrandTable) { categoryTreeNodeProduct ->
                    addIn(categoryTreeNodeProduct.cid.brandToken, brandTokens)
                    addEq(categoryTreeNodeProduct.deleted, false)
                    project(
                        YawnProjections.pair(
                            categoryTreeNodeProduct.cid.brandToken,
                            categoryTreeNodeProduct.categoryTreeNodePathIdentifier,
                        ),
                    )
                }
                .list()
                .groupBy { it.first }
                .map { (brandToken, rows) ->
                    BrandPathIdentifiersCacheKey(brandToken) to rows.mapToSet { it.second }
                }
                .toMap()
        }
        return cacheKeys.associateWith { cacheKeysToPathIdentifiers[it] ?: setOf() }
    }

    override fun getProductsMadeInCountries(
        productTokens: Collection<Token<PRODUCT>>,
        sourceCountry: Country,
    ): Map<Token<PRODUCT>, Country> {
        return transactor.callReplicaReadOnly { session ->
            val productTokenAndMadeInCountry = ProductQueries.getProductTokenAndMadeInCountry(session, productTokens)

            // default to using source country if product made in country is not available
            productTokenAndMadeInCountry.associate { it.productToken to (it.madeInCountry ?: sourceCountry) }
        }
    }
}
