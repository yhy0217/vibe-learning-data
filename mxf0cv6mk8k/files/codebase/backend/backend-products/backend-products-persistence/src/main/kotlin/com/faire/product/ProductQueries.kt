// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.ReadSession.Companion.BATCH_FETCH_CHUNK_SIZE
import com.faire.persistence.TypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.distinctEntityList
import com.faire.persistence.references.EntityReferenceWithTokenByIdQueriesImpl
import com.faire.persistence.references.EntityReferenceWithTokenQueries
import com.faire.product.references.DbProductReference
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.sql.JoinType
import org.joda.time.DateTime

private val NOT_DRAFT_OR_DELETED_LIFECYCLE_STATES = listOf(PUBLISHED, UNPUBLISHED)
private val DRAFT_OR_UNPUBLISHED_LIFECYCLE_STATES = listOf(LifecycleState.DRAFT, UNPUBLISHED)

/**
 * Sort orders supported by retailer-facing product token queries.
 */
enum class ProductSort {
    NEW_SCORE_ASC,
    FIRST_PURCHASABLE_AT_DESC,
}

/**
 * Query Class for DbBackendProduct
 */
@TagProductArea(ProductArea.PRODUCTS)
object ProductQueries :
    EntityWithTokenQueries<DbBackendProduct, PRODUCT>(DbBackendProduct::class.java),
    EntityReferenceWithTokenQueries<DbProductReference, PRODUCT> by
    EntityReferenceWithTokenByIdQueriesImpl(DbProductReference::class, DbBackendProduct::class) {

    override fun findExistingIdsByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Id<DbBackendProduct>> {
        // need to call the super method to take advantage of session level query caching via [LoadedExposedEntityTracker]
        return super.findExistingIdsByTokens(session, tokens).mapValues { it.value as Id<DbBackendProduct> }
    }

    fun findPublishedByToken(session: ReadSession, productToken: Token<PRODUCT>): DbBackendProduct {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.token, productToken)
            addEq(products.states.lifecycleState, PUBLISHED)
        }.uniqueResult() ?: throw notFound(productToken)
    }

    fun findByTokensAndEagerlyLoadOptionsAndPrices(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
    ): List<DbBackendProduct> {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            join(products.options, JoinType.LEFT_OUTER_JOIN)
            addIn(products.token, tokens)
        }.distinctEntityList()
    }

    fun productWithNameExistsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        name: String,
        preorder: Boolean,
    ): Boolean {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.name, name)
            isNotDeleted(products)
            addEq(products.orderability.isPreorderable, preorder)
        }.exists()
    }

    fun getProductOptionTokensForProducts(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
        tokensPageSize: Int = 5 * ProductQueries.maxNumbersOfTokensPerQuery(),
    ): Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>> {
        return productTokens.asSequence()
            .chunked(ProductQueries.maxNumbersOfTokensPerQuery()) { productTokensChunk ->
                productOptionTokensForProductsChunkSequence(session, productTokensChunk, tokensPageSize)
            }
            .flatten()
            .groupBy({ (productToken, _) -> productToken }, { (_, optionToken) -> optionToken })
            .mapValues { it.value.toSet() }
    }

    private fun productOptionTokensForProductsChunkSequence(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        pageSize: Int,
    ): Sequence<Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>>> = sequence {
        var paginationKey: Id<DbBackendProductOption>? = null
        do {
            val tokenPairs = session.createYawnProjectedCriteria(DbBackendProductOptionTable) { option ->
                val products = join(option.product)
                addIn(products.token, productTokens)
                if (paginationKey != null) {
                    addGt(option.id, paginationKey!!)
                }

                orderAsc(option.id)
                project(
                    ProductQueries_ProductAndOptionTokenProjection.create(
                        productToken = products.token,
                        optionId = option.id,
                        optionToken = option.token,
                    ),
                )
            }
                .maxResults(pageSize)
                .set()

            yieldAll(tokenPairs.map { it.productToken to it.optionToken })

            paginationKey = tokenPairs.lastOrNull()?.optionId
        } while (tokenPairs.size == pageSize)
    }

    fun singleTokenByIdempotenceTokenOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        idempotenceToken: String,
    ): Token<PRODUCT>? {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { product ->
            addEq(product.brandToken, brandToken)
            addEq(product.idempotenceToken, idempotenceToken)

            project(product.token)
        }
            .uniqueResult()
    }

    fun findProductTokensByBrandTokenForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        offset: Int? = null,
        maxResults: Int? = null,
    ): List<Token<PRODUCT>> {
        var criteria = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isNotDeleted(products)
            project(products.token)
        }
        if (offset != null) {
            criteria = criteria.offset(offset)
        }
        if (maxResults != null) {
            criteria = criteria.maxResults(maxResults)
        }
        return criteria.list()
    }

    @Deprecated(
        message = "newScore hasn't been updated since Aug 2022, use GenericProductTokenRecommender instead",
        replaceWith = ReplaceWith("ProductQualityScoreProvider"),
    )
    fun findProductWithBestScore(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<DbBackendProduct> {
        return findProductsWithBestScoreFromBrands(
            session,
            setOf(brandToken),
            maxResults,
        )
    }

    @Deprecated(
        message = "newScore hasn't been updated since Aug 2022, use GenericProductTokenRecommender instead",
        replaceWith = ReplaceWith("ProductQualityScoreProvider"),
    )
    fun findProductsWithBestScoreFromBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        maxResults: Int,
    ): List<DbBackendProduct> {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addIn(products.brandToken, brandTokens)
            isPublishedAndForSale(products)
            orderAsc(products.newScore)
        }.maxResults(maxResults).list()
    }

    @Deprecated(
        message = "newScore hasn't been updated since Aug 2022, use GenericProductTokenRecommender instead",
        replaceWith = ReplaceWith("ProductQualityScoreProvider"),
    )
    fun findProductsMarkedBestSellingWithBestScore(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int = 1,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            orderDesc(products._makerBestSeller)
            orderAsc(products.newScore)
            project(products.token)
        }.maxResults(maxResults).list()
    }

    fun findAllPublishedBrandProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        forSaleOnly: Boolean,
        maxResults: Int? = null,
    ): List<Token<PRODUCT>> {
        var criteria = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.states.lifecycleState, PUBLISHED)
            if (forSaleOnly) {
                val brands = join(products.brand)
                addEq(products.states.state, FOR_SALE)
                addEq(brands.active, true)
            }
            project(products.token)
        }
        if (maxResults != null) {
            criteria = criteria.maxResults(maxResults)
        }
        return criteria.list()
    }

    fun findBrandsWithAtLeastOneProduct(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.brandToken, brandTokens)
            isPublishedAndForSale(products)
            project(products.brandToken)
        }.distinct().set()
    }

    fun findProductTokensByBrandTokens(
        session: ReadSession,
        brandTokens: List<Token<BRAND>>,
        forSaleOnly: Boolean,
        maxResults: Int? = null,
        sort: ProductSort? = null,
        filterPreorderable: Boolean = false,
        excludedTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>> = setOf(),
    ): Map<Token<BRAND>, List<Token<PRODUCT>>> {
        var criteria = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.brandToken, brandTokens)
            addIn(products.states.lifecycleState, NOT_DRAFT_OR_DELETED_LIFECYCLE_STATES)
            if (excludedTaxonomyTypeTokens.isNotEmpty()) {
                addOr(
                    YawnRestrictions.isNull(products.taxonomyTypeToken),
                    YawnRestrictions.notIn(products.taxonomyTypeToken, excludedTaxonomyTypeTokens),
                )
            }
            if (forSaleOnly) {
                val brands = join(products.brand)
                addEq(products.states.state, FOR_SALE)
                addEq(brands.active, true)
            }
            if (filterPreorderable) {
                addNotEq(products.orderability.isPreorderable, true)
            }
            when (sort) {
                ProductSort.NEW_SCORE_ASC -> orderAsc(products.newScore)
                ProductSort.FIRST_PURCHASABLE_AT_DESC -> orderDesc(products.firstPurchasableAt)
                null -> {}
            }
            project(YawnProjections.pair(products.token, products.brandToken))
        }
        if (maxResults != null) {
            criteria = criteria.maxResults(maxResults)
        }
        return criteria.list().groupBy({ it.second }, { it.first })
    }

    fun findProductTokensByBrandTokensAndTaxonomyForRetailer(
        session: ReadSession,
        brandTokens: List<Token<BRAND>>,
        taxonomyTypeTokens: List<Token<TAXONOMY_TYPE>>,
        forSaleOnly: Boolean,
        maxResults: Int? = null,
        filterPreorderable: Boolean = false,
        productLifeCycleStates: List<Product.LifecycleState> = NOT_DRAFT_OR_DELETED_LIFECYCLE_STATES,
    ): List<Token<PRODUCT>> {
        var criteria = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.brandToken, brandTokens)
            addIn(products.taxonomyTypeToken, taxonomyTypeTokens)
            addIn(products.states.lifecycleState, productLifeCycleStates)
            if (forSaleOnly) {
                val brands = join(products.brand)
                addEq(products.states.state, FOR_SALE)
                addEq(brands.active, true)
            }
            if (filterPreorderable) {
                addNotEq(products.orderability.isPreorderable, true)
            }
            orderAsc(products.newScore)
            project(products.token)
        }
        if (maxResults != null) {
            criteria = criteria.maxResults(maxResults)
        }
        return criteria.list()
    }

    // stable pagination by `id` Ascending
    fun getPaginatedProductsByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        limit: Int,
        page: Int,
        includeDeleted: Boolean,
    ): List<DbBackendProduct> {
        // fetch distinct ids to ensure pagination won't be affected by joins
        val productIds = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            if (!includeDeleted) {
                isNotDeleted(products)
            }
            project(YawnProjections.groupBy(products.id))
        }.listPaginated(
            page = Page(pageNumber = PageNumber.oneIndexed(page), pageSize = limit),
            orders = listOf { YawnQueryOrder.asc(id) },
        )

        // we should never join any one-to-many relations here
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addIn(products.id, productIds)
            orderAsc(products.id)
        }.list()
    }

    fun getPaginatedProductTokensByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        includeDeleted: Boolean,
        page: Int,
        limit: Int,
    ): List<Token<PRODUCT>> {
        // fetch distinct ids to ensure pagination won't be affected by joins
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            if (!includeDeleted) {
                isNotDeleted(products)
            }
            project(products.token)
        }.listPaginated(
            page = Page(pageNumber = PageNumber.oneIndexed(page), pageSize = limit),
            orders = listOf { YawnQueryOrder.asc(id) },
        )
    }

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): Set<DbBackendProduct> {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
        }.maxResults(maxResults).set()
    }

    fun findBrandTokenByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Token<BRAND>? {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.token, productToken)
            project(products.brandToken)
        }.uniqueResult()
    }

    @Deprecated("Use productFetcher.getOwningBrands now that Catalogs is the SOT for products")
    fun brandOwnsAllProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
    ): Boolean {
        // Use a sequence to ensure we compute the chunks one-by-one rather than mapping all at once.
        return productTokens.asSequence()
            .chunked(BATCH_FETCH_CHUNK_SIZE)
            .all { chunk ->
                val ownedCount = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
                    addEq(products.brandToken, brandToken)
                    addIn(products.token, chunk)
                    project(YawnProjections.count(products.id))
                }.uniqueResult()
                ownedCount == chunk.size.toLong()
            }
    }

    fun anyForSaleProductsWithName(
        session: ReadSession,
        brandToken: Token<BRAND>,
        name: String?,
    ): Boolean {
        if (name.isNullOrEmpty()) return false
        val count = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.name, name)
            isPublishedAndForSale(products)
            project(YawnProjections.count(products.id))
        }.uniqueResult()
        return count != null && count > 0
    }

    fun isPublishedWithActiveBrand(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Boolean {
        val count = session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            val brands = join(products.brand)
            addEq(products.token, productToken)
            addEq(products.states.lifecycleState, PUBLISHED)
            addEq(brands.active, true)
            project(YawnProjections.count(products.id))
        }.uniqueResult()
        return count != null && count > 0
    }

    fun findRecentPublishedBrandProductTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        createdAt: DateTime? = null,
        maxResult: Int,
        excludedProductTokens: Set<Token<PRODUCT>> = setOf(),
        onlyInStock: Boolean = false,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            val brands = join(products.brand)
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            addEq(brands.active, true)
            if (excludedProductTokens.isNotEmpty()) {
                addNotIn(products.token, excludedProductTokens)
            }
            if (onlyInStock) {
                addEq(products.brandAvailability.availability, Product.BrandAvailability.IN_STOCK)
            }
            if (createdAt != null) {
                addGt(products.createdAt, createdAt)
            }
            orderDesc(products.createdAt)
            project(products.token)
        }.maxResults(maxResult).list()
    }

    fun hasBrandRecentlyUpdatedProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        updatedAfter: DateTime,
    ): Boolean {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            val brands = join(products.brand)
            addEq(brands.active, true)
            isPublishedAndForSale(products)
            addEq(products.brandToken, brandToken)
            addLt(products.createdAt, updatedAfter)
            addGt(products.updatedAt, updatedAfter)
        }.exists()
    }

    fun hasBrandRecentlyPublishedProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        createdAfter: DateTime,
    ): Boolean {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            val brands = join(products.brand)
            addEq(brands.active, true)
            isPublishedAndForSale(products)
            addEq(products.brandToken, brandToken)
            addOr(
                YawnRestrictions.gt(products.createdAt, createdAfter),
                YawnRestrictions.gt(products.firstPurchasableAt, createdAfter),
            )
        }.exists()
    }

    fun countRecentlyPublishedBrandProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        createdAfter: DateTime,
    ): Long {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            val brands = join(products.brand)
            addEq(brands.active, true)
            isPublishedAndForSale(products)
            addEq(products.brandToken, brandToken)
            addOr(
                YawnRestrictions.gt(products.createdAt, createdAfter),
                YawnRestrictions.gt(products.firstPurchasableAt, createdAfter),
            )
            project(YawnProjections.count(products.id))
        }.uniqueResult() ?: 0L
    }

    fun batchCountRecentlyPublishedBrandProducts(
        session: ReadSession,
        brandTokens: List<Token<BRAND>>,
        createdAfter: DateTime,
    ): List<BrandNewProductCount> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            val brands = join(products.brand)
            addIn(products.brandToken, brandTokens)
            addEq(brands.active, true)
            isPublishedAndForSale(products)
            addOr(
                YawnRestrictions.gt(products.createdAt, createdAfter),
                YawnRestrictions.gt(products.firstPurchasableAt, createdAfter),
            )
            project(
                BrandNewProductCountProjection.create(
                    brandToken = YawnProjections.groupBy(products.brandToken),
                    count = YawnProjections.count(products.id),
                ),
            )
        }.list()
    }

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        forSaleOnly: Boolean,
        maxResults: Int? = null,
        filterPreorderable: Boolean = false,
    ): List<DbBackendProduct> {
        var criteria = session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addIn(products.states.lifecycleState, NOT_DRAFT_OR_DELETED_LIFECYCLE_STATES)
            if (forSaleOnly) {
                val brands = join(products.brand)
                addEq(products.states.state, FOR_SALE)
                addEq(brands.active, true)
            }
            if (filterPreorderable) {
                addNotEq(products.orderability.isPreorderable, true)
            }
        }
        if (maxResults != null) {
            criteria = criteria.maxResults(maxResults)
        }
        return criteria.list()
    }

    fun getNamesOfProductsWithTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<ProductTokenAndName> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.token, productTokens)
            project(
                ProductTokenAndNameProjection.create(
                    token = products.token,
                    name = products.name,
                ),
            )
        }.list()
    }

    fun findByTokensForBrand(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
        brandToken: Token<BRAND>,
    ): List<DbBackendProduct> {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addIn(products.token, productTokens)
            addEq(products.brandToken, brandToken)
        }.list()
    }

    fun findSoftDeletedTokensForBrand(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        brandToken: Token<BRAND>,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.token, productTokens)
            addEq(products.brandToken, brandToken)
            addEq(products.states.lifecycleState, LifecycleState.SOFT_DELETED)
            project(products.token)
        }.set()
    }

    fun singleOrNullByTokenForBrand(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        includeDeleted: Boolean,
    ): DbBackendProduct? {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.token, productToken)
            addEq(products.brandToken, brandToken)
            if (!includeDeleted) {
                isNotDeleted(products)
            }
        }.uniqueResult()
    }

    fun countActivePreordersByShipWindowForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
        createdAfter: DateTime,
    ): List<PreorderShipWindowCount> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            isPublishedAndForSale(products)
            addEq(products.orderability.isPreorderable, true)
            addEq(products.brandToken, brandToken)
            addGe(products.createdAt, createdAfter)
            addIn(products.taxonomyTypeToken, taxonomyTypeTokens)
            addIsNotNull(products.orderability.expectedShipDate)
            addIsNotNull(products.orderability.expectedShipWindowDays)
            project(
                PreorderShipWindowCountProjection.create(
                    expectedShipDate = YawnProjections.groupBy(products.orderability.expectedShipDate),
                    expectedShipWindowDays = YawnProjections.groupBy(products.orderability.expectedShipWindowDays),
                    productCount = YawnProjections.count(products.id),
                ),
            )
        }.list()
    }

    fun getNumProductsByBrandToken(session: ReadSession, brandToken: Token<BRAND>): Long {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.states.lifecycleState, PUBLISHED)
            project(YawnProjections.count(products.id))
        }.uniqueResult() ?: 0L
    }

    fun hasNonDeletedProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Boolean {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isNotDeleted(products)
        }.exists()
    }

    fun getProductTokensByBrandTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<BRAND>, Set<Token<PRODUCT>>> {
        return productTokens.chunked(100)
            .flatMap { productTokensChunk ->
                session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
                    addIn(products.token, productTokensChunk)
                    project(YawnProjections.pair(products.token, products.brandToken))
                }.list()
            }
            .groupBy({ it.second }, { it.first })
            .mapValues { it.value.toSet() }
    }

    fun countPublishedNormalProductsOfBrand(session: ReadSession, brandToken: Token<BRAND>): Long {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            project(YawnProjections.count(products.id))
        }.uniqueResult() ?: 0L
    }

    fun countDraftAndUnpublishedProductsOfBrand(session: ReadSession, brandToken: Token<BRAND>): Long {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addIn(products.states.lifecycleState, DRAFT_OR_UNPUBLISHED_LIFECYCLE_STATES)
            project(YawnProjections.count(products.id))
        }.uniqueResult() ?: 0L
    }

    fun getProductTokensNotOwnedByBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addNotEq(products.brandToken, brandToken)
            addIn(products.token, productTokens)
            project(products.token)
        }.set()
    }

    fun getProductTokensWithStateAndLifecycleState(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<ProductTokenAndStates> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.token, productTokens)
            project(
                ProductQueries_ProductTokenAndStatesProjection.create(
                    token = products.token,
                    state = products.states.state,
                    lifecycleState = products.states.lifecycleState,
                    backorderedUntilDate = products.states.backorderedUntilDate,
                ),
            )
        }.list()
    }

    fun getPseudoRandomPublishedProductsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        numProducts: Int,
        excludedProductTokens: List<Token<PRODUCT>> = listOf(),
    ): List<DbBackendProduct> {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            if (excludedProductTokens.isNotEmpty()) {
                addNotIn(products.token, excludedProductTokens)
            }
            orderDesc(products.updatedAt)
            orderAsc(products.token)
        }.maxResults(numProducts).list()
    }

    fun allProductsCountByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Long {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            project(YawnProjections.count(products.id))
        }.uniqueResult() ?: 0L
    }

    fun getMadeInCountry(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Country?> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.token, productTokens)
            project(
                ProductMadeInCountryProjection.create(
                    token = products.token,
                    madeInCountry = products.madeInCountry,
                ),
            )
        }.list()
            .associate { it.token to it.madeInCountry }
    }

    fun getBrandOptimizationProductData(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<BrandOptimizationProductData> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            val images = join(products.images)
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            project(
                BrandOptimizationProductDataProjection.create(
                    productToken = YawnProjections.groupBy(products.token),
                    imageCount = YawnProjections.countDistinct(images.id),
                    unitMultiplier = products.orderability.unitMultiplier,
                ),
            )
        }.list()
    }

    fun findLatestPurchasableAtTimeForBrandBetween(
        session: ReadSession,
        brandToken: Token<BRAND>,
        startTime: DateTime,
        endTime: DateTime,
    ): DateTime? {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            val brands = join(products.brand)
            addEq(brands.active, true)
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            addGe(products.firstPurchasableAt, startTime)
            addLt(products.firstPurchasableAt, endTime)
            project(YawnProjections.max(products.firstPurchasableAt))
        }.uniqueResult()
    }

    fun countPublishedProductsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Long {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.states.lifecycleState, PUBLISHED)
            project(YawnProjections.countDistinct(products.token))
        }.uniqueResult() ?: 0L
    }

    fun getLatestActiveProductTokensForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        exclusionList: List<Token<PRODUCT>>,
        limit: Int,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            if (exclusionList.isNotEmpty()) {
                addNotIn(products.token, exclusionList)
            }
            orderDesc(products.createdAt)
            project(products.token)
        }.maxResults(limit).list()
    }

    fun findLifecycleState(session: ReadSession, token: Token<PRODUCT>): Product.LifecycleState {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.token, token)
            project(products.states.lifecycleState)
        }.uniqueResult() ?: throw notFound(
            entityToken = token,
            message = "No Product found with token of $token",
        )
    }

    fun getTotalPublishedProductCount(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Long {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            project(YawnProjections.countDistinct(products.token))
        }.uniqueResult() ?: 0L
    }

    fun getProductState(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): ProductState? {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.token, productToken)
            project(
                ProductQueries_ProductStateProjection.create(
                    brandToken = products.brandToken,
                    state = products.states.state,
                    lifecycleState = products.states.lifecycleState,
                ),
            )
        }.uniqueResult()
    }

    fun getProductAndProductOptionState(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): ProductAndProductOptionState? {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            val options = join(products.options)
            addEq(products.token, productToken)
            addEq(options.token, productOptionToken)
            project(
                ProductQueries_ProductAndProductOptionStateProjection.create(
                    brandToken = products.brandToken,
                    productState = products.states.state,
                    productLifecycleState = products.states.lifecycleState,
                    productOptionState = options.states.state,
                    productOptionLifecycleState = options.states.lifecycleState,
                ),
            )
        }.uniqueResult()
    }

    fun getProductBadgeData(session: ReadSession, productToken: Token<PRODUCT>): ProductBadgeData? {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.token, productToken)
            project(
                ProductBadgeDataProjection.create(
                    productToken = products.token,
                    brandToken = products.brandToken,
                    firstPurchasableAt = products.firstPurchasableAt,
                    taxonomyTypeToken = products.taxonomyTypeToken,
                ),
            )
        }.uniqueResult()
    }

    fun getNewProductCountByBrand(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        minCreatedAt: DateTime,
    ): Map<Token<BRAND>, Long> {
        return brandTokens.chunked(maxNumberOfElementsPerInClause())
            .flatMap { brandTokensChunk ->
                session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
                    isPublishedAndForSale(products)
                    addIn(products.brandToken, brandTokensChunk)
                    addGe(products.createdAt, minCreatedAt)
                    project(
                        BrandNewProductCountProjection.create(
                            brandToken = YawnProjections.groupBy(products.brandToken),
                            count = YawnProjections.count(products.id),
                        ),
                    )
                }.list()
            }
            .associateBy({ it.brandToken }, { it.count })
    }

    fun getPurchasableProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addIn(products.token, productTokens)
            isPublishedAndForSale(products)
            project(products.token)
        }.list()
    }

    fun actOnProductTokensByTaxonomyTypePaginated(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        pageSize: Int,
        action: (List<Pair<Token<PRODUCT>, Token<BRAND>>>) -> Unit,
    ) {
        session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.taxonomyTypeToken, taxonomyTypeToken)
            project(YawnProjections.pair(products.token, products.brandToken))
        }.doPaginated(pageSize = pageSize, orders = listOf { YawnQueryOrder.asc(id) }, action = action)
    }

    fun getTaxonomyTypeToken(session: ReadSession, productToken: Token<PRODUCT>): Token<TAXONOMY_TYPE>? {
        return session.createYawnProjectedCriteria(DbBackendProductTable) { products ->
            addEq(products.token, productToken)
            project(products.taxonomyTypeToken)
        }.uniqueResult()
    }

    /**
     * Get brand tokens for the given product tokens
     */
    fun getBrandTokensByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Token<BRAND>> {
        if (productTokens.isEmpty()) return mapOf()

        return productTokens.chunked(2000).flatMap { productTokensChunk ->
            session.createYawnProjectedCriteria(DbBackendProductTable) { row ->
                addIn(row.token, productTokensChunk)
                project(YawnProjections.pair(row.token, row.brandToken))
            }.list()
        }.toMap()
    }

    /**
     * Batch look up lifecycle states for products identified by their idempotence tokens.
     * Returns a map from idempotence token to lifecycle state for all matched products.
     */
    fun findLifecycleStatesByIdempotenceTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        idempotenceTokens: Collection<String>,
    ): Map<String, Product.LifecycleState> {
        if (idempotenceTokens.isEmpty()) return mapOf()

        return idempotenceTokens.chunked(BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBackendProductTable) { row ->
                addEq(row.brandToken, brandToken)
                addIn(row.idempotenceToken, chunk)
                project(YawnProjections.pair(row.idempotenceToken, row.states.lifecycleState))
            }.list()
        }.associate { (idempotenceToken, lifecycleState) -> idempotenceToken!! to lifecycleState }
    }

    /**
     * Define the sort order of ProductQueries
     */
    enum class SortBy {
        CREATED_AT,
        UPDATED_AT,
    }

    /**
     * Simple data describing a product's state.
     */
    @YawnProjection
    data class ProductTokenAndStates(
        val token: Token<PRODUCT>,
        val state: Product.State,
        val lifecycleState: Product.LifecycleState,
        val backorderedUntilDate: DateTime?,
    )

    @YawnProjection
    data class ProductState(
        val brandToken: Token<BRAND>,
        val state: Product.State,
        val lifecycleState: Product.LifecycleState,
    )

    @YawnProjection
    data class ProductAndProductOptionState(
        val brandToken: Token<BRAND>,
        val productState: Product.State,
        val productLifecycleState: Product.LifecycleState,
        val productOptionState: Product.State,
        val productOptionLifecycleState: Product.LifecycleState,
    )

    @YawnProjection
    internal data class ProductAndOptionToken(
        val productToken: Token<PRODUCT>,
        val optionId: Id<DbBackendProductOption>,
        val optionToken: Token<PRODUCT_OPTION>,
    )
}

/**
 * Brand token and the count of new products
 */
@YawnProjection
data class BrandNewProductCount(
    val brandToken: Token<BRAND>,
    val count: Long,
)

/**
 * Product token and the name of the product
 */
@YawnProjection
data class ProductTokenAndName(
    val token: Token<PRODUCT>,
    val name: String,
)

/**
 * Grouped count of active preorder products by expected ship window.
 */
@YawnProjection
data class PreorderShipWindowCount(
    val expectedShipDate: DateTime?,
    val expectedShipWindowDays: Int?,
    val productCount: Long,
)

@YawnProjection
internal data class ProductMadeInCountry(
    val token: Token<PRODUCT>,
    val madeInCountry: Country?,
)

/**
 * Define product data used for BrandOptimization
 */
@YawnProjection
data class BrandOptimizationProductData(
    val productToken: Token<PRODUCT>,
    val imageCount: Long,
    val unitMultiplier: Long,
)

/**
 * Product data required to construct a [BadgesService.Product]
 */
@YawnProjection
data class ProductBadgeData(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val firstPurchasableAt: DateTime?,
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
)

// Backend Yawn-specific version of ProductEntityTypedCriteriaExtensions
fun DbBackendProductEntityQueryScope.isPublishedAndForSale(
    products: DbBackendProductTableDefType,
): DbBackendProductEntityQueryScope {
    addEq(products.states.lifecycleState, Product.LifecycleState.PUBLISHED)
    addEq(products.states.state, Product.State.FOR_SALE)
    return this
}

fun <T : DbEntity> TypedCriteria<T>.addProductIsPublishedAndForSale(productAlias: String): TypedCriteria<T> {
    addEq("$productAlias.states.lifecycleState", LifecycleState.PUBLISHED)
    addEq("$productAlias.states.state", State.FOR_SALE)
    return this
}

fun <T : Any, U : Any> YawnQueryScopeWithWhere<T, U>.addProductIsPublishedAndForSale(
    product: DbBackendProductTableDef<T>,
) {
    addEq(product.states.lifecycleState, LifecycleState.PUBLISHED)
    addEq(product.states.state, State.FOR_SALE)
}

fun <T : DbEntity> TypedCriteria<T>.addProductIsNotDeleted(productAlias: String): TypedCriteria<T> {
    addNotEq("$productAlias.states.lifecycleState", LifecycleState.SOFT_DELETED)
    return this
}

fun <T : Any, U : Any> YawnQueryScopeWithWhere<T, U>.addProductIsNotDeleted(
    product: DbBackendProductTableDef<T>,
) {
    addNotEq(product.states.lifecycleState, LifecycleState.SOFT_DELETED)
}
