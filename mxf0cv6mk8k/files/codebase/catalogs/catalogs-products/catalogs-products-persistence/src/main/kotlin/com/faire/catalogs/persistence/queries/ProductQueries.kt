package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.entities.DbCatalogProduct_DbLocalizedDataTable
import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.catalogs.products.queries.isNotDeleted
import com.faire.catalogs.products.queries.isPublishedAndForSale
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.EntityWithTokenIdQueriesImpl
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.references.EntityReferenceByTokenQueriesImpl
import com.faire.persistence.references.EntityReferenceWithTokenQueries
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.yawn.pagination.Page
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnQueryOrder.Direction
import com.faire.yawn.query.YawnQueryRestriction
import org.hibernate.NullPrecedence
import org.hibernate.criterion.Criterion
import org.hibernate.criterion.Restrictions
import org.hibernate.type.StandardBasicTypes
import org.joda.time.DateTime

private val NOT_DRAFT_OR_DELETED_LIFECYCLE_STATES = listOf(
    Product.LifecycleState.PUBLISHED,
    Product.LifecycleState.UNPUBLISHED,
)

object ProductQueries :
    EntityWithTokenIdQueriesImpl<DbCatalogProduct, PRODUCT>(DbCatalogProduct::class.java),
    EntityReferenceWithTokenQueries<DbProductReference, PRODUCT> by EntityReferenceByTokenQueriesImpl(
        DbProductReference::class,
    ) {

    fun singleByIdempotenceTokenOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        idempotenceToken: String,
    ): DbCatalogProduct? {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, brandToken)
            addEq(product.idempotenceToken, idempotenceToken)
        }
            .uniqueResult()
    }

    fun findOptionByIdempotenceTokenOrNull(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        idempotenceToken: String,
    ): DbCatalogProductOption? {
        return session.createYawnCriteria(DbCatalogProductOptionTable) { options ->
            addEq(options.productToken, productToken)
            addEq(options.idempotenceToken, idempotenceToken)
        }.uniqueResult()
    }

    fun brandOwnsAllProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Boolean {
        val ownedCount = session.createYawnCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addIn(products.token, productTokens)
        }.rowCount()

        return ownedCount == productTokens.size.toLong()
    }

    fun getProductTokensNotOwnedByBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addNotEq(products.brandToken, brandToken)
            addIn(products.token, productTokens)
            project(products.token)
        }.set()
    }

    fun filterTokensByTaxonomyType(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) return setOf()

        return productTokens.asSequence()
            .chunked(maxNumbersOfTokensPerQuery())
            .flatMap { productTokensChunk ->
                session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                    addEq(products.taxonomyTypeToken, taxonomyTypeToken)
                    addIn(products.token, productTokensChunk)
                    project(products.token)
                }.set().asSequence()
            }
            .toSet()
    }

    fun productWithNameExistsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        name: String,
        preorder: Boolean,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.name, name)
            isNotDeleted(products)
            addEq(products.orderability.isPreorderable, preorder)
        }.exists()
    }

    fun anyForSaleProductsWithName(
        session: ReadSession,
        brandToken: Token<BRAND>,
        name: String?,
    ): Boolean {
        if (name.isNullOrEmpty()) return false
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.name, name)
            isPublishedAndForSale(products)
        }.exists()
    }

    fun singleOrNullByTokenAndBrand(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        includeDeleted: Boolean,
    ): DbCatalogProduct? {
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addEq(products.token, productToken)
            addEq(products.brandToken, brandToken)
            if (!includeDeleted) {
                addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            }
        }.uniqueResult()
    }

    fun findSoftDeletedTokensForBrand(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        brandToken: Token<BRAND>,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, productTokens)
            addEq(products.brandToken, brandToken)
            addEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            project(products.token)
        }.set()
    }

    fun actOnProductTokensByTaxonomyTypePaginated(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        pageSize: Int,
        action: (List<Pair<Token<PRODUCT>, Token<BRAND>>>) -> Unit,
    ) {
        session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addEq(products.taxonomyTypeToken, taxonomyTypeToken)
            project(
                ProductQueries_ProductAndBrandTokenProjection.create(
                    productToken = products.token,
                    brandToken = products.brandToken,
                ),
            )
        }
            .doPaginated(
                pageSize = pageSize,
                orders = listOf { YawnQueryOrder.asc(id) },
            ) { projections ->
                action(projections.map { projection -> projection.productToken to projection.brandToken })
            }
    }

    fun getPaginatedProductTokensByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        includeDeleted: Boolean,
        page: Page,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            if (!includeDeleted) {
                addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            }
            project(products.token)
        }
            .listPaginated(
                page = page,
                orders = listOf { YawnQueryOrder.asc(id) },
            )
    }

    fun findProductTokensByBrandTokenAllowingSalesWhenOutOfStock(
        session: ReadSession,
        brandToken: Token<BRAND>,
        previousCursorProductId: Id<DbCatalogProduct>? = null,
        batchSize: Int,
    ): List<IdAndProductToken> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            addEq(products.brandAvailability.allowSalesWhenOutOfStock, true)
            if (previousCursorProductId != null) {
                addGt(products.id, previousCursorProductId)
            }
            orderAsc(products.id)
            project(
                ProductQueries_IdAndProductTokenProjection.create(
                    id = products.id,
                    productToken = products.token,
                ),
            )
        }.maxResults(batchSize).list()
    }

    /**
     * Returns whether the brand has more than [limit] published for-sale products, without reading past row
     * [limit] + 1.
     */
    fun hasMorePublishedForSaleProductsThan(
        session: ReadSession,
        brandToken: Token<BRAND>,
        limit: Int,
    ): Boolean {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            project(products.id)
        }.offset(limit).maxResults(1).uniqueResult() != null
    }

    /** Returns the brand's published for-sale products, ordered by product name and then newest first. */
    fun findPublishedForSaleProductNamesByBrandTokenOrderedByName(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<ProductTokenAndName> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            orderAsc(products.name)
            orderDesc(products.createdAt)
            project(
                ProductQueries_ProductTokenAndNameProjection.create(
                    productToken = products.token,
                    name = products.name,
                ),
            )
        }.list()
    }

    @YawnProjection
    data class IdAndProductToken(
        val id: Id<DbCatalogProduct>,
        val productToken: Token<PRODUCT>,
    )

    @YawnProjection
    data class ProductTokenAndName(
        val productToken: Token<PRODUCT>,
        val name: String,
    )

    /**
     * Returns (name, token) of the brand's published, for-sale products whose name matches one of [names], ignoring
     * case and surrounding whitespace. The predicate must stay `lower(trim(name))` to use the
     * `(brand_token, lower(trim(name)))` index on products.
     */
    fun findPublishedForSaleProductTokensByNamesIgnoreCase(
        session: ReadSession,
        brandToken: Token<BRAND>,
        names: Set<String>,
    ): List<Pair<String, Token<PRODUCT>>> {
        return names.asSequence()
            .map { it.trim() }
            .distinct()
            .chunked(maxNumbersOfTokensPerQuery()) { batch ->
                session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                    addEq(products.brandToken, brandToken)
                    add(YawnQueryCriterion(TrimmedCaseInsensitiveNameIn(batch)))
                    isPublishedAndForSale(products)
                    project(YawnProjections.pair(products.name, products.token))
                }.list()
            }
            .flatten()
            .toList()
    }

    fun getProductOptionTokensForProducts(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
        tokensPageSize: Int = 5 * maxNumbersOfTokensPerQuery(),
    ): Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>> {
        return productTokens.asSequence()
            .chunked(maxNumbersOfTokensPerQuery()) { productTokensChunk ->
                productOptionTokensForProductsChunkSequence(session, productTokensChunk, tokensPageSize)
            }
            .flatten()
            .groupBy({ (productToken, _) -> productToken }, { (_, optionToken) -> optionToken })
            .mapValues { it.value.toSet() }
    }

    fun findAllPublishedBrandProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, brandToken)
            addEq(product.states.lifecycleState, PUBLISHED)
            project(product.token)
        }.list()
    }

    fun countPublishedBrandProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Long {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, brandToken)
            isPublishedAndForSale(product)
        }.rowCount()
    }

    /**
     * Sellable-product counts for [brandToken] by taxonomy type (null key = no taxonomy type,
     * still counted in the total). Aggregated server-side rather than one row per product.
     */
    fun getSellableProductCountsByTaxonomyType(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Map<Token<TAXONOMY_TYPE>?, Long> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            val brands = join(products.brand)
            addEq(products.brandToken, brandToken)
            addIn(products.states.lifecycleState, NOT_DRAFT_OR_DELETED_LIFECYCLE_STATES)
            addEq(products.states.state, Product.State.FOR_SALE)
            addEq(brands.active, true)
            addNotEq(products.orderability.isPreorderable, true)
            project(
                ProductQueries_TaxonomyTypeTokenAndCountProjection.create(
                    YawnProjections.groupBy(products.taxonomyTypeToken),
                    YawnProjections.count(products.id),
                ),
            )
        }.list().associate { it.taxonomyTypeToken to it.count }
    }

    /**
     * Of [brandTokens], the subset with a product created at/after [since]. Chunks on the
     * indexed brandToken rather than scanning the whole table by createdAt.
     */
    fun getBrandTokensWithProductsCreatedSince(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
        since: DateTime,
    ): Set<Token<BRAND>> {
        return brandTokens.asSequence()
            .chunked(maxNumbersOfTokensPerQuery())
            .flatMap { chunk ->
                session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                    addIn(products.brandToken, chunk)
                    addGe(products.createdAt, since)
                    project(products.brandToken)
                }.distinct().list().asSequence()
            }
            .toSet()
    }

    fun findProductTokensByBrandTokenForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            project(products.token)
        }.list()
    }

    fun findNamesByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, String> {
        if (tokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, tokens)
            project(YawnProjections.pair(products.token, products.name))
        }.list().toMap()
    }

    fun findNameAndUnitMultiplierByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductNameAndUnitMultiplier> {
        if (tokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, tokens)
            project(
                ProductQueries_ProductNameAndUnitMultiplierProjection.create(
                    productToken = products.token,
                    productName = products.name,
                    unitMultiplier = products.orderability.unitMultiplier,
                ),
            )
        }.list().associateBy { it.productToken }
    }

    fun findAllNonDeletedByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
    ): List<DbCatalogProduct> {
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, tokens)
            addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
        }.list()
    }

    fun findDraftsByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
    ): List<DbCatalogProduct> {
        if (tokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, tokens)
            addEq(products.states.lifecycleState, Product.LifecycleState.DRAFT)
        }.list()
    }

    /**
     * Narrow, projection-only visibility check: which of [tokens] belong to a non-deleted product, optionally
     * restricted to [ownedByBrandToken]. Use this instead of [findAllNonDeletedByTokens] when only the token
     * (not the full product row) is needed.
     */
    fun findNonDeletedTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
        ownedByBrandToken: Token<BRAND>? = null,
    ): Set<Token<PRODUCT>> {
        if (tokens.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            addIn(products.token, tokens)
            addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            if (ownedByBrandToken != null) {
                addEq(products.brandToken, ownedByBrandToken)
            }
            project(products.token)
        }.set()
    }

    fun findLocalizedDataByToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbCatalogProduct.DbLocalizedData> {
        return session.createYawnCriteria(DbCatalogProduct_DbLocalizedDataTable) { localizedData ->
            addEq(localizedData.productToken, productToken)
        }.list()
    }

    fun findAllPublishedForSalesProductsWithoutFirstPurchasable(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, brandToken)
            isPublishedAndForSale(product)
            addIsNull(product.firstPurchasableAt)
            project(product.token)
        }.list()
    }

    private fun productOptionTokensForProductsChunkSequence(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        pageSize: Int,
    ): Sequence<Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>>> = sequence {
        var paginationKey: Pair<Token<PRODUCT_OPTION>, DateTime>? = null
        do {
            val tokenPairs = session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { option ->
                val products = join(option.product)
                addIn(products.token, productTokens)

                if (paginationKey != null) {
                    val (optionToken, createdAt) = paginationKey!!

                    // Options can have the same `createdAt` and it will always increase for new options, so we
                    // cover the case where the page size < number of options with the same `createdAt`.
                    addGe(option.createdAt, createdAt)

                    // We then use `>` for the token to avoid pulling the same token.
                    addGt(option.token, optionToken)
                }

                order(
                    YawnQueryOrder(option.createdAt, Direction.ASC, NullPrecedence.NONE),
                    YawnQueryOrder(option.token, Direction.ASC, NullPrecedence.NONE),
                )

                project(
                    ProductQueries_ProductAndOptionTokenProjection.create(
                        productToken = products.token,
                        optionToken = option.token,
                        optionCreatedAt = option.createdAt,
                    ),
                )
            }
                .maxResults(pageSize)
                .set()

            yieldAll(tokenPairs.map { it.productToken to it.optionToken })

            paginationKey = tokenPairs.lastOrNull()?.let { it.optionToken to it.optionCreatedAt }
        } while (tokenPairs.size == pageSize)
    }

    fun getTaxonomyTypeTokensByProductToken(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Token<TAXONOMY_TYPE>?> {
        return productTokens.asSequence()
            .chunked(maxNumbersOfTokensPerQuery())
            .flatMap { productTokensChunk ->
                session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                    addIn(products.token, productTokensChunk)
                    project(
                        ProductQueries_ProductAndTaxonomyTypeTokenProjection.create(
                            productToken = products.token,
                            taxonomyTypeToken = products.taxonomyTypeToken,
                        ),
                    )
                }.list().asSequence()
            }
            .associate { it.productToken to it.taxonomyTypeToken }
    }

    @YawnProjection
    internal data class ProductAndTaxonomyTypeToken(
        val productToken: Token<PRODUCT>,
        val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    )

    @YawnProjection
    internal data class TaxonomyTypeTokenAndCount(
        val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        val count: Long,
    )

    @YawnProjection
    internal data class ProductAndOptionToken(
        val productToken: Token<PRODUCT>,
        val optionToken: Token<PRODUCT_OPTION>,
        val optionCreatedAt: DateTime,
    )

    @YawnProjection
    internal data class ProductAndBrandToken(
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
    )

    @YawnProjection
    data class ProductNameAndUnitMultiplier(
        val productToken: Token<PRODUCT>,
        val productName: String,
        val unitMultiplier: Long,
    )
}

private class TrimmedCaseInsensitiveNameIn<SOURCE : Any>(
    private val names: List<String>,
) : YawnQueryRestriction<SOURCE> {
    override fun compile(context: YawnCompilationContext): Criterion {
        val placeholders = names.joinToString(", ") { "lower(?)" }
        return Restrictions.sqlRestriction(
            "lower(trim({alias}.name)) in ($placeholders)",
            names.toTypedArray(),
            Array(names.size) { StandardBasicTypes.STRING },
        )
    }
}
