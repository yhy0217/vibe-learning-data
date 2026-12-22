package com.faire.catalogs.products.persistence.queries

import com.faire.catalogs.persistence.delisting.entities.DbCatalogAdminDelistedProduct
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.product_based_collections.entities.DbCatalogProductBasedCollectionItem
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityMetrics
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItem
import com.faire.catalogs.persistence.replicated.entities.DbCatalogInternalProductReview
import com.faire.catalogs.persistence.replicated.entities.DbCatalogPreorderSyncClassifiedProductOption
import com.faire.catalogs.persistence.replicated.entities.DbCatalogPreorderSyncClassifiedProductOptionTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.BRAND_PRODUCT_TAG
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.CUSTOMIZABLE
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.INVENTORY_COUNT
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.LISTING_QUALITY_ISSUE
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.LISTING_QUALITY_RECOMMENDATION
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.OTHER
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.PREORDERABLE
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.PRODUCT_TYPE
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.PUBLISH_READINESS
import com.faire.catalogs.products.persistence.queries.BrandProductFilterCategory.SKU
import com.faire.catalogs.products.queries.isNotDeleted
import com.faire.catalogs.products.queries.isPublishedAndForSale
import com.faire.catalogs.products.service.BrandProductsPageToken
import com.faire.catalogs.products.service.InventoryCountSource
import com.faire.catalogs.products.service.PagedResult
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.applyIf
import com.faire.common.applyIfNotEmpty
import com.faire.common.applyIfNotNull
import com.faire.common.mapNotNullToSet
import com.faire.common.splitByWhitespace
import com.faire.common.toToken
import com.faire.core.protos.ShippingWindow
import com.faire.persistence.CockroachDBRestrictions
import com.faire.persistence.DbEntity
import com.faire.persistence.MultiColumnCustomOrderBy
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.RowTransformer
import com.faire.persistence.TypedCriteria
import com.faire.persistence.createCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.filters_extensions.toCrdbCriterion
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.InternalProductReview.ResolutionAction
import com.faire.proto.data.InternalProductReview.State.DENIED_QUALITY
import com.faire.proto.data.InternalProductReview.State.DENIED_SAFETY
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SearchEligibleProductsRequest.SortBy.A_TO_Z
import com.faire.proto.data.SearchEligibleProductsRequest.SortBy.RECENTLY_CREATED
import com.faire.proto.data.SearchEligibleProductsRequest.SortBy.SORT_BY_UNKNOWN
import com.faire.proto.data.SortOrder
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator.EQUAL_TO
import com.faire.proto.product.BrandProductFilter.Comparator.GREATER_THAN
import com.faire.proto.product.BrandProductFilter.Comparator.LESS_THAN
import com.faire.proto.product.BrandProductsFilterRequest.ProductType
import com.faire.proto.product.BrandProductsFilterRequest.ProductType.PREORDER
import com.faire.proto.product.BrandProductsFilterRequest.ProductType.PRODUCT_TYPE_UNKNOWN
import com.faire.proto.product.BrandProductsFilterRequest.ProductType.SAMPLE
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.Criteria
import org.hibernate.criterion.CriteriaQuery
import org.hibernate.criterion.DetachedCriteria
import org.hibernate.criterion.MatchMode
import org.hibernate.criterion.Order
import org.hibernate.criterion.Projections
import org.hibernate.criterion.Restrictions
import org.hibernate.criterion.Subqueries
import org.hibernate.sql.JoinType
import org.hibernate.sql.JoinType.LEFT_OUTER_JOIN
import org.hibernate.type.LongType
import org.hibernate.type.StandardBasicTypes
import org.hibernate.type.StandardBasicTypes.STRING
import org.joda.time.DateTime
import java.sql.Timestamp

private enum class BrandProductFilterCategory {
    PRODUCT_TYPE,
    INVENTORY_COUNT,
    SKU,
    LISTING_QUALITY_ISSUE,
    LISTING_QUALITY_RECOMMENDATION,
    BRAND_PRODUCT_TAG,
    CUSTOMIZABLE,
    PREORDERABLE,
    PUBLISH_READINESS,
    OTHER,
}

private const val FIND_PREORDER_SYNC_CLASSIFIED_OPTIONS_CHUNK_SIZE = 100

private val VALID_STATE_CATEGORIES = StateCategory.entries.toSet() -
    StateCategory.STATE_CATEGORY_UNKNOWN -
    StateCategory.LOW_STOCK -
    StateCategory.SELLING_FAST

internal object BrandProductsQueries {
    /**
     * All the queries in this class should use the same base criteria, to ensure the results are consistent.
     */
    private fun baseSearchCriteria(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productAlias: String = "p",
        productFilters: InternalProductFilters,
    ): TypedCriteria<DbCatalogProduct> {
        val optionAlias = "option"
        return session.createCriteria<DbCatalogProduct>(productAlias)
            .addEq("brandToken", brandToken)
            .defineAlias("options", optionAlias)
            // Not allow query search to search by deleted product option's SKU code
            .addNotEq("$optionAlias.states.lifecycleState", SOFT_DELETED)
            .filterDelistedProducts(session, productAlias)
            .filterCounterfeitProducts(session, productAlias)
            .addRequestStateCondition(productFilters.state)
            .addQueryCondition(
                query = productFilters.query,
                optionAlias = optionAlias,
                prefixMatchSkuOnly = true,
                includeOptionName = true,
            )
            .applyProductTypeFilters(productFilters.productTypeFilters)
            .applyIfNotNull(productFilters.brandAvailability) {
                addEq("brandAvailability.availability", productFilters.brandAvailability!!)
            }
            .applyWebBridgeImportJobFilter(session, productAlias, productFilters.webBridgeImportJobTokens)
    }

    fun baseWithBrandProductFiltersSearchCriteria(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productAlias: String = "p",
        productFilters: InternalProductFilters,
        inventoryCountSource: InventoryCountSource,
    ): TypedCriteria<DbCatalogProduct> {
        val brandProductFiltersMap = productFilters.brandProductFilters.groupBy { it.categorizeBrandProductFilters() }
            .withDefault { listOf() }
        val brandProductFilters = with(brandProductFiltersMap) {
            BrandProductFilters(
                inventoryCountFilters = getValue(INVENTORY_COUNT),
                productTypeFilters = getValue(PRODUCT_TYPE),
                otherFilters = getValue(OTHER),
                skuFilters = getValue(SKU),
                listingQualityIssueFilters = getValue(LISTING_QUALITY_ISSUE),
                listingQualityRecommendationFilters = getValue(LISTING_QUALITY_RECOMMENDATION),
                brandProductTagFilters = getValue(BRAND_PRODUCT_TAG),
                customizableFilters = getValue(CUSTOMIZABLE),
                preorderableFilters = getValue(PREORDERABLE),
                publishReadinessFilters = getValue(PUBLISH_READINESS),
            )
        }

        val optionAlias = "option"
        val productsWithoutInventoryCountFiltersCriteria = session.createCriteria<DbCatalogProduct>(productAlias)
            .addEq("brandToken", brandToken)
            .defineAlias("options", optionAlias)
            // DbProduct.toWire will filter out SOFT_DELETED productOptions
            // Adding option.lifecycleState != SOFT_DELETED to ensure when filter by inventory count
            // Only non-SOFT_DELETED options' available_units are part of our sum
            .addNotEq("$optionAlias.states.lifecycleState", SOFT_DELETED)
            .applyIf(brandProductFilters.productTypeFilters.isNotEmpty()) {
                createAlias("taxonomyType", "taxonomyType", JoinType.LEFT_OUTER_JOIN)
            }
            .applyIf(brandProductFilters.brandProductTagFilters.isNotEmpty()) {
                createAlias("brandProductTagRelations", "brandProductTagRelations", LEFT_OUTER_JOIN)
                addEq("brandProductTagRelations.deleted", false)
            }
            .addRequestStateCondition(productFilters.state)
            .addQueryCondition(
                query = productFilters.query,
                optionAlias = optionAlias,
                prefixMatchSkuOnly = true,
                includeOptionName = true,
            )
            .applyIfNotNull(
                (
                    brandProductFilters.productTypeFilters +
                        brandProductFilters.skuFilters +
                        brandProductFilters.otherFilters +
                        brandProductFilters.brandProductTagFilters
                    )
                    .toCrdbCriterion(productAlias, optionAlias, "brandProductTagRelations"),
            ) { add(it) }
            .applyIf(brandProductFilters.listingQualityIssueFilters.isNotEmpty()) {
                addListingQualityFilters(session, productAlias, brandProductFilters)
            }
            .applyIf(brandProductFilters.listingQualityRecommendationFilters.isNotEmpty()) {
                addListingQualityRecommendationFilters(session, productAlias, brandProductFilters)
            }
            .applyIf(brandProductFilters.customizableFilters.isNotEmpty()) {
                addCustomizableFilters(
                    productAlias,
                    brandProductFilters,
                )
            }
            .applyIf(brandProductFilters.preorderableFilters.isNotEmpty()) {
                addPreorderableFilters(productAlias, brandProductFilters)
            }
        if (brandProductFilters.publishReadinessFilters.isNotEmpty()) {
            productsWithoutInventoryCountFiltersCriteria.addPublishReadinessFilters(productAlias, brandProductFilters)
        }

        return if (brandProductFilters.inventoryCountFilters.isNotEmpty()) {
            val inventoryCountFilters = brandProductFilters.inventoryCountFilters
            val productTokens = when (inventoryCountSource) {
                InventoryCountSource.NoLocation -> setOf()
                InventoryCountSource.OptionLevel ->
                    productsWithoutInventoryCountFiltersCriteria
                        .createAlias("$optionAlias.productOptionCombinedAvailableUnits", "iu")
                        .findProductTokensByInventoryCount(inventoryCountFilters, "replicated_on_hand_units")
                is InventoryCountSource.BrandLocation ->
                    productsWithoutInventoryCountFiltersCriteria
                        .createAlias("$optionAlias.criteriaJoinUseOnlyLocationOnHandUnits", "lu")
                        .addEq("lu.inventoryLocationToken", inventoryCountSource.inventoryLocationToken)
                        .findProductTokensByInventoryCount(inventoryCountFilters, "on_hand_units")
            }

            return session.createCriteria<DbCatalogProduct>(productAlias)
                .addIn("token", productTokens)
        } else {
            productsWithoutInventoryCountFiltersCriteria
        }
            .filterDelistedProducts(session, productAlias)
            .filterCounterfeitProducts(session, productAlias)
            .applyWebBridgeImportJobFilter(session, productAlias, productFilters.webBridgeImportJobTokens)
    }

    fun getRecentlyAddedDraftProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageSize: Int,
        pageNumber: Int,
        earliestCreatedAt: DateTime,
    ): QueryResultWithTotalCount<DbCatalogProduct> {
        return baseRecentlyAddedDraftProductsSearchCriteria(
            session = session,
            brandToken = brandToken,
            earliestCreatedAt = earliestCreatedAt,
        )
            .listWithTotalResults(
                pageNumber = pageNumber,
                pageSize = pageSize,
                orders = getOrderFromSort(SortBy.CREATED_FIRST),
                uniqueColumnProperty = DbCatalogProduct::token.name,
                forceAnsiCompliance = true,
            )
    }

    fun getRecentlyAddedDraftProductCountAndLatestCreatedAt(
        session: ReadSession,
        brandToken: Token<BRAND>,
        earliestCreatedAt: DateTime,
    ): RecentlyAddedDraftProductQueryResult? {
        return baseRecentlyAddedDraftProductsSearchCriteria(
            session = session,
            brandToken = brandToken,
            earliestCreatedAt = earliestCreatedAt,
        )
            .setMappedProjection<RecentlyAddedDraftProductQueryResult>(
                Projections.projectionList()
                    .add(
                        Projections.sqlProjection(
                            "max(this_.created_at) as latest_created_at",
                            arrayOf("latest_created_at"),
                            arrayOf(StandardBasicTypes.TIMESTAMP),
                        ),
                        "latestCreatedAt",
                    )
                    .add(
                        Projections.sqlProjection(
                            "count(distinct this_.token) as total_count",
                            arrayOf("total_count"),
                            arrayOf(LongType.INSTANCE),
                        ),
                        "totalCount",
                    ),
            )
            .uniqueResult()
    }

    fun getPreorderSyncClassifiedProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        earliestClassifiedAt: DateTime,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbCatalogProduct> {
        return basePreorderSyncClassifiedProductsCriteria(session, brandToken, earliestClassifiedAt)
            .listWithTotalResults(
                pageNumber = pageNumber,
                pageSize = pageSize,
                orders = listOf(DraftsFirstOrder) +
                    getOrderFromSort(SortBy.CREATED_FIRST) +
                    Order.asc(DbCatalogProduct::token.name),
                uniqueColumnProperty = DbCatalogProduct::token.name,
                forceAnsiCompliance = true,
            )
    }

    fun getPreorderSyncClassifiedProductCount(
        session: ReadSession,
        brandToken: Token<BRAND>,
        lifecycleState: LifecycleState,
        earliestClassifiedAt: DateTime,
    ): Long {
        return session.createYawnProjectedCriteria(DbCatalogPreorderSyncClassifiedProductOptionTable) { classification ->
            addEq(classification.status, PreorderClassificationStatus.DETECTED_PREORDER)
            addEq(classification.deleted, false)
            addGe(classification.updatedAt, earliestClassifiedAt)
            addIn(
                classification.productToken,
                createProjectedSubQuery(DbCatalogProductTable.forSubQuery()) { products ->
                    addEq(products.brandToken, brandToken)
                    addEq(products.states.lifecycleState, lifecycleState)
                    project(products.token)
                },
            )
            addExists(DbCatalogProductOptionTable.forSubQuery()) { option ->
                add(YawnRestrictions.eq(option.token, classification.productOptionToken))
                add(YawnRestrictions.eq(option.productToken, classification.productToken))
                addEq(option.brandToken, brandToken)
                addNotEq(option.states.lifecycleState, SOFT_DELETED)
            }
            project(YawnProjections.countDistinct(classification.productToken))
        }.uniqueResult() ?: 0L
    }

    /**
     * Counts the brand's draft and published products with a live option that preorder sync classified on or after
     * [earliestClassifiedAt] but never gave its preorder fields, such as an option of an existing Faire product
     * flagged for the brand to review.
     */
    fun getPreorderSyncClassifiedNotAppliedProductCount(
        session: ReadSession,
        brandToken: Token<BRAND>,
        earliestClassifiedAt: DateTime,
    ): Long {
        return session.createYawnProjectedCriteria(DbCatalogPreorderSyncClassifiedProductOptionTable) { classification ->
            addEq(classification.status, PreorderClassificationStatus.DETECTED_PREORDER)
            addEq(classification.deleted, false)
            addIsNull(classification.appliedToFaireProductAt)
            addGe(classification.updatedAt, earliestClassifiedAt)
            addIn(
                classification.productToken,
                createProjectedSubQuery(DbCatalogProductTable.forSubQuery()) { products ->
                    addEq(products.brandToken, brandToken)
                    addIn(products.states.lifecycleState, listOf(DRAFT, PUBLISHED))
                    project(products.token)
                },
            )
            val liveOption = createProjectedSubQuery(DbCatalogProductOptionTable.forSubQuery()) { option ->
                add(YawnRestrictions.eq(option.token, classification.productOptionToken))
                add(YawnRestrictions.eq(option.productToken, classification.productToken))
                addEq(option.brandToken, brandToken)
                addNotEq(option.states.lifecycleState, SOFT_DELETED)
                project(YawnProjections.selectConstant("1"))
            }
            addExists(liveOption)
            project(YawnProjections.countDistinct(classification.productToken))
        }.uniqueResult()!!
    }

    fun findPreorderSyncClassifiedOptionTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        earliestClassifiedAt: DateTime,
    ): Set<Token<PRODUCT_OPTION>> {
        return productTokens.chunked(FIND_PREORDER_SYNC_CLASSIFIED_OPTIONS_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbCatalogPreorderSyncClassifiedProductOptionTable) { classification ->
                addIn(classification.productToken, chunk)
                addEq(classification.status, PreorderClassificationStatus.DETECTED_PREORDER)
                addEq(classification.deleted, false)
                addGe(classification.updatedAt, earliestClassifiedAt)
                addExists(DbCatalogProductOptionTable.forSubQuery()) { option ->
                    add(YawnRestrictions.eq(option.token, classification.productOptionToken))
                    addNotEq(option.states.lifecycleState, SOFT_DELETED)
                }
                project(classification.productOptionToken)
            }.set()
        }.toSet()
    }

    private fun basePreorderSyncClassifiedProductsCriteria(
        session: ReadSession,
        brandToken: Token<BRAND>,
        earliestClassifiedAt: DateTime,
    ): TypedCriteria<DbCatalogProduct> {
        val productAlias = "p"
        return baseSearchCriteria(
            session = session,
            brandToken = brandToken,
            productAlias = productAlias,
            productFilters = InternalProductFilters(),
        )
            .addPreorderSyncClassifiedFilter(productAlias, earliestClassifiedAt)
    }

    private fun TypedCriteria<DbCatalogProduct>.addPreorderSyncClassifiedFilter(
        productAlias: String,
        earliestClassifiedAt: DateTime? = null,
    ): TypedCriteria<DbCatalogProduct> {
        val currentlyClassified =
            DetachedCriteria.forClass(DbCatalogPreorderSyncClassifiedProductOption::class.java, "classification")
                .add(Restrictions.eqProperty("classification.productOptionToken", "classifiedOption.token"))
                .add(Restrictions.eq("classification.status", PreorderClassificationStatus.DETECTED_PREORDER))
                .add(Restrictions.eq("classification.deleted", false))
                .apply { earliestClassifiedAt?.let { add(Restrictions.ge("classification.updatedAt", it)) } }
                .setProjection(Projections.property("classification.id"))
        val classifiedOptions = DetachedCriteria.forClass(DbCatalogProductOption::class.java, "classifiedOption")
            .add(Restrictions.eqProperty("classifiedOption.brandToken", "$productAlias.brandToken"))
            .add(Restrictions.eqProperty("classifiedOption.productToken", "$productAlias.token"))
            .add(Restrictions.ne("classifiedOption.states.lifecycleState", SOFT_DELETED))
            .add(Subqueries.exists(currentlyClassified))
            .setProjection(Projections.property("classifiedOption.id"))
        return add(Subqueries.exists(classifiedOptions))
    }

    private fun baseRecentlyAddedDraftProductsSearchCriteria(
        session: ReadSession,
        brandToken: Token<BRAND>,
        earliestCreatedAt: DateTime,
    ): TypedCriteria<DbCatalogProduct> {
        return baseSearchCriteria(
            session = session,
            brandToken = brandToken,
            productFilters = InternalProductFilters(state = StateCategory.DRAFT),
        )
            .addGe("createdAt", earliestCreatedAt)
    }

    fun getPaginatedProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageSize: Int,
        pageNumber: Int,
        sortBy: SortBy,
        productFilters: InternalProductFilters,
    ): QueryResultWithTotalCount<DbCatalogProduct> {
        return baseSearchCriteria(
            session = session,
            brandToken = brandToken,
            productFilters = productFilters,
        )
            .listWithTotalResults(
                pageNumber = pageNumber,
                pageSize = pageSize,
                orders = getOrderFromSort(sortBy),
                uniqueColumnProperty = DbCatalogProduct::token.name,
                forceAnsiCompliance = true,
            )
    }

    fun getPaginatedProductsWithBrandProductFilters(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageSize: Int,
        pageNumber: Int,
        sortBy: SortBy,
        productFilters: InternalProductFilters,
    ): QueryResultWithTotalCount<DbCatalogProduct> {
        return baseWithBrandProductFiltersSearchCriteria(
            session = session,
            brandToken = brandToken,
            productFilters = productFilters,
            inventoryCountSource = InventoryCountSource.OptionLevel,
        )
            .listWithTotalResults(
                pageNumber = pageNumber,
                pageSize = pageSize,
                orders = getOrderFromSort(sortBy),
                uniqueColumnProperty = DbCatalogProduct::token.name,
                forceAnsiCompliance = true,
            )
    }

    /**
     * Returns one token-ordered page of products matching [productFilters], along with a handle
     * to fetch the next page ([PagedResult.nextPageToken] is null when the scan is exhausted).
     * Callers construct the first token via [BrandProductsPageToken.first] and thereafter round
     * trip whatever they were handed.
     *
     * Uses keyset (not offset) paging under the hood so concurrent inserts/deletes can't shift
     * the window and make the scan skip or double-count a product, and so it can resume from any
     * prior page token after a crash.
     */
    fun pageMatchingProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productFilters: InternalProductFilters,
        pageToken: BrandProductsPageToken,
        pageSize: Int,
    ): PagedResult<DbCatalogProduct> {
        require(pageSize > 0) { "pageSize must be positive, got $pageSize" }
        val afterToken = pageToken.afterProductToken
        val snapshot = pageToken.selectionSnapshotAtMillis

        val fetched = baseWithBrandProductFiltersSearchCriteria(
            session = session,
            brandToken = brandToken,
            productFilters = productFilters,
            inventoryCountSource = InventoryCountSource.OptionLevel,
        )
            .applyIfNotNull(afterToken) { addGt("token", it) }
            .applyIfNotNull(snapshot) { addLe("updatedAt", DateTime(it)) }
            .orderAsc("token")
            .maxResults(pageSize + 1)
            .list()

        val hasNextPage = fetched.size > pageSize
        val items = fetched.take(pageSize)
        val nextToken = if (hasNextPage) {
            BrandProductsPageToken(
                afterProductToken = items.last().token,
                selectionSnapshotAtMillis = snapshot,
            )
        } else {
            null
        }

        return PagedResult(items = items, nextPageToken = nextToken)
    }

    private fun getOrderFromSort(sortBy: SortBy): List<Order> {
        val createdAtOrder = Order.asc("createdAt")

        val orders = when (sortBy) {
            SortBy.A_TO_Z -> listOf(Order.asc("name"))
            SortBy.Z_TO_A -> listOf(Order.desc("name"))
            SortBy.LAST_MODIFIED -> listOf(Order.desc("updatedAt"))
            // TODO (Raf/Rob): replace this with `firstPublishedAt`
            SortBy.PUBLISHED_FIRST -> listOf(Order.desc("createdAt"))
            SortBy.BEST_SCORE_FIRST -> listOf(Order.desc("newScore"), Order.asc("name"))
            SortBy.BEST_SCORE_LAST -> listOf(Order.asc("newScore"), Order.asc("name"))
            SortBy.CREATED_FIRST -> listOf(createdAtOrder)
            SortBy.PRODUCT_ARRANGEMENT -> throw IllegalArgumentException("PRODUCT_ARRANGEMENT is only supported on search")
        }

        // Always sort by createdAt if it is not already in the list to make sure that sorts are consistent.
        return orders + if (createdAtOrder !in orders) listOf(createdAtOrder) else listOf()
    }

    private fun getOrderFromSort(productAlias: String, sortBy: SearchEligibleProductsRequest.SortBy?): List<Order> {
        return when (sortBy) {
            RECENTLY_CREATED -> listOf(Order.desc("$productAlias.createdAt"))
            A_TO_Z -> listOf(Order.asc("$productAlias.name"))
            SORT_BY_UNKNOWN, null -> listOf(Order.desc("$productAlias.updatedAt"))
        }
    }

    fun getCountsByRequestState(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productFilters: InternalProductFilters,
        hasBrandProductFilters: Boolean,
    ): Map<StateCategory, Long> {
        return VALID_STATE_CATEGORIES.associateWith { state ->
            val productFiltersForEachState = productFilters.copy(state = state)

            if (hasBrandProductFilters) {
                baseWithBrandProductFiltersSearchCriteria(
                    session = session,
                    brandToken = brandToken,
                    productFilters = productFiltersForEachState,
                    inventoryCountSource = InventoryCountSource.OptionLevel,
                )
            } else {
                baseSearchCriteria(
                    session = session,
                    brandToken = brandToken,
                    productFilters = productFiltersForEachState,
                )
            }
                .countDistinct("token")
        }
    }

    fun getProductTaxonomyTypes(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productFilters: InternalProductFilters,
    ): List<DbCatalogTaxonomyType> {
        return baseWithBrandProductFiltersSearchCriteria(
            session = session,
            brandToken = brandToken,
            productFilters = productFilters,
            inventoryCountSource = InventoryCountSource.OptionLevel,
        )
            .addIsNotNull("taxonomyType")
            .distinctProjectionProperty<DbCatalogTaxonomyType>("taxonomyType")
            .list()
    }

    fun getBrandProductCount(session: ReadSession, brandToken: Token<BRAND>): Long {
        return session.createYawnCriteria(
            DbCatalogProductTable,
        ) { products ->
            addEq(products.brandToken, brandToken)
            addNotEq(products.states.lifecycleState, LifecycleState.SOFT_DELETED)
        }.rowCount()
    }

    /** Filters that are affected by returnUnselectableProducts. */
    data class ProductSelectabilityFilter(
        val excludeNotForSaleProducts: Boolean,
        val preorderFilter: PreorderFilter,
        val shippingWindow: ShippingWindow?,
    )

    /** Filters that are applied even if returnUnselectableProducts is true. */
    data class ProductSearchFilter(
        val excludeOpenSizingProducts: Boolean,
        val excludeCustomizableProducts: Boolean,
        val brandProductTagTokens: List<Token<BRAND_PRODUCT_TAG>>,
        val excludeProductBasedCollectionTokens: List<Token<PRODUCT_BASED_COLLECTION>>,
    )

    /**
     * When returnUnselectableProducts flag is true then all products matching the query are returned,
     * but products that don’t match the selectabilityFilter are ordered after the matching ones.
     * Note that the searchFilter is always applied, regardless of the value of returnUnselectableProducts.
     */
    fun getPaginatedProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
        query: String?,
        prefixMatchSkuOnly: Boolean,
        selectabilityFilter: ProductSelectabilityFilter,
        returnUnselectableProducts: Boolean,
        searchFilter: ProductSearchFilter,
        sortBy: SearchEligibleProductsRequest.SortBy?,
    ): QueryResultWithTotalCount<DbCatalogProduct> {
        val productAlias = "p"
        val optionAlias = "option"
        return session.createCriteria<DbCatalogProduct>(productAlias)
            .defineAlias("options", optionAlias)
            .addEq("brandToken", brandToken)
            .addEq("states.lifecycleState", PUBLISHED)
            .applyIf(!returnUnselectableProducts) {
                filterUnselectableProducts(selectabilityFilter)
            }
            .applyProductSearchFilter(productAlias, searchFilter)
            .addQueryCondition(query, optionAlias, prefixMatchSkuOnly)
            .listWithTotalResults(
                pageNumber = pageNumber,
                pageSize = pageSize,
                orders = if (returnUnselectableProducts) {
                    listOf(
                        SelectabilityOrder(
                            selectabilityFilter = selectabilityFilter,
                            sortBy = sortBy,
                        ),
                    )
                } else {
                    getOrderFromSort(productAlias, sortBy)
                },
                forceAnsiCompliance = false,
            )
    }

    /**
     * When returnUnselectableProducts flag is true then all product options matching the query are returned,
     * but optionas that don’t match the selectabilityFilter are ordered after the matching ones.
     * Note that the searchFilter is always applied, regardless of the value of returnUnselectableProducts.
     */
    fun getPaginatedProductsWithOptionLevelFiltering(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
        query: String?,
        prefixMatchSkuOnly: Boolean,
        selectabilityFilter: ProductSelectabilityFilter,
        returnUnselectableProducts: Boolean,
        searchFilter: ProductSearchFilter,
        sortBy: SearchEligibleProductsRequest.SortBy?,
    ): QueryResultWithTotalCount<DbCatalogProduct> {
        val productAlias = "p"
        val optionAlias = "option"
        return session.createCriteria<DbCatalogProduct>(productAlias)
            .defineAlias("options", optionAlias)
            .addEq("brandToken", brandToken)
            .addEq("states.lifecycleState", PUBLISHED)
            .addEq("$optionAlias.states.lifecycleState", PUBLISHED)
            .applyIf(!returnUnselectableProducts) {
                filterUnselectableProductOptions(optionAlias, selectabilityFilter)
            }
            .applyProductSearchFilter(productAlias, searchFilter)
            .addQueryCondition(query, optionAlias, prefixMatchSkuOnly)
            .listWithTotalResults(
                pageNumber = pageNumber,
                pageSize = pageSize,
                orders = if (returnUnselectableProducts) {
                    listOf(
                        OptionSelectabilityOrder(
                            selectabilityFilter = selectabilityFilter,
                            sortBy = sortBy,
                        ),
                    )
                } else {
                    getOrderFromSort(productAlias, sortBy)
                },
                groupProperties = listOf(
                    "$optionAlias.orderability.orderabilityType",
                    "$optionAlias.orderability.expectedShipDate",
                    "$optionAlias.orderability.expectedShipWindowDays",
                    "$optionAlias.states.state",
                ),
            )
    }

    fun findByGtin(
        session: ReadSession,
        brandToken: Token<BRAND>,
        gtin: String,
    ): DbCatalogProduct? {
        val globalTradeItemNumber = GlobalTradeItemNumber.create(gtin) as? GlobalTradeItemNumber ?: return null
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            val options = join(products.options)
            addEq(options.brandToken, brandToken)
            addEq(options.globalTradeItemNumber, globalTradeItemNumber)
            addNotEq(options.states.lifecycleState, SOFT_DELETED)
        }.uniqueResult()
    }

    /**
     * Find a product owned by [brandToken] that has a non-deleted option whose SKU (brandCode) matches [sku] exactly.
     *
     * Unlike GTIN, SKU is not guaranteed to be globally unique within a brand's catalog. If multiple products
     * happen to share an option SKU we return the oldest matching option's product (via `orderAsc(option.id)`)
     * so the result is stable across calls. The caller (find-eligible API) just needs any one product to attach
     * to the invoice/order, and this matches the GTIN lookup's "first hit wins" shape.
     */
    fun findBySku(
        session: ReadSession,
        brandToken: Token<BRAND>,
        sku: String,
    ): DbCatalogProduct? {
        if (sku.isEmpty()) return null
        return session.createYawnCriteria(DbCatalogProductOptionTable) { option ->
            addEq(option.brandToken, brandToken)
            addEq(option.brandCode, sku)
            addNotEq(option.states.lifecycleState, SOFT_DELETED)
            orderAsc(option.id)
        }.maxResults(1).uniqueResult()?.product
    }

    // Hibernate doesn't support filtering by a field within the projection
    // To get around this, we will need to use Projections.sqlGroupProjection
    // createInventoryCountFiltersGroupBySqlString will create the native sql statement
    // with multiple inventory count filters
    // For Example: for filtering inventory count > 22 or inventory count = 11 the output
    // GroupBySqlString will be
    // "group by {alias}.token HAVING sum(available_units) > 22 or sum(available_units) = 11"
    //
    // We are not including the table alias in the availableUnitsColumn name because the alias can change
    // depending on the number of joins in the query. This shouldn't create column ambiguity since
    // there shouldn't be more than one join to get availableUnitsColumn
    private fun TypedCriteria<DbCatalogProduct>.findProductTokensByInventoryCount(
        inventoryCountFilters: List<BrandProductFilter>,
        availableUnitsColumn: String,
    ): Set<Token<PRODUCT>> {
        return setProjection<Token<PRODUCT>>(
            Projections.sqlGroupProjection(
                "{alias}.token AS productToken",
                createInventoryCountFiltersGroupBySqlString(
                    inventoryCountProductFilters = inventoryCountFilters,
                    availableUnitsColumn = availableUnitsColumn,
                ),
                arrayOf("productToken"),
                arrayOf(STRING),
            ),
        )
            .setResultTransformer(object : RowTransformer {
                override fun transformTuple(tuple: Array<Any>, aliases: Array<String>): Token<PRODUCT> {
                    return (tuple[0] as String).toToken()
                }
            })
            .set()
    }

    private fun createInventoryCountFiltersGroupBySqlString(
        inventoryCountProductFilters: List<BrandProductFilter>,
        availableUnitsColumn: String,
    ): String {
        val inventoryCountFilterStrings = inventoryCountProductFilters.joinToString(separator = " OR ") {
            "SUM($availableUnitsColumn) ${convertInventoryCountFilterToString(it)}"
        }
        return "{alias}.token HAVING $inventoryCountFilterStrings"
    }

    private fun convertInventoryCountFilterToString(inventoryCountProductFilter: BrandProductFilter): String {
        @Suppress("ElseCaseInsteadOfExhaustiveWhen") // hasInvalidComparator() validates the comparators
        val comparator = when (inventoryCountProductFilter.comparator) {
            EQUAL_TO -> "="
            LESS_THAN -> "<"
            GREATER_THAN -> ">"
            // This will never happen due to BrandProductFilter.hasInvalidComparator() validation
            else -> throw IllegalStateException("Invalid productViewColumn, comparator combination")
        }
        return "$comparator ${inventoryCountProductFilter.intValue}"
    }

    private fun BrandProductFilter.categorizeBrandProductFilters(): BrandProductFilterCategory {
        @Suppress("ElseCaseInsteadOfExhaustiveWhen") // else is exactly what we want here
        return when (productViewColumn) {
            BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
            BrandProductFilter.ProductViewColumn.AVAILABLE_INVENTORY_COUNT,
            -> INVENTORY_COUNT
            BrandProductFilter.ProductViewColumn.PRODUCT_TYPE -> PRODUCT_TYPE
            BrandProductFilter.ProductViewColumn.SKU -> SKU
            BrandProductFilter.ProductViewColumn.LISTING_QUALITY_ISSUE -> LISTING_QUALITY_ISSUE
            BrandProductFilter.ProductViewColumn.LISTING_QUALITY_RECOMMENDATION -> LISTING_QUALITY_RECOMMENDATION
            BrandProductFilter.ProductViewColumn.BRAND_PRODUCT_TAG -> BRAND_PRODUCT_TAG
            BrandProductFilter.ProductViewColumn.CUSTOMIZABLE -> CUSTOMIZABLE
            BrandProductFilter.ProductViewColumn.PREORDERABLE -> PREORDERABLE
            BrandProductFilter.ProductViewColumn.IS_READY_TO_PUBLISH -> PUBLISH_READINESS
            else -> OTHER
        }
    }

    /**
     * Encapsulates different filters a brand can use to filter their products in the Brand portal.
     */
    internal data class InternalProductFilters(
        val state: StateCategory? = null,
        val query: String? = null,
        val productTypeFilters: Map<ProductType, Boolean> = mapOf(),
        val brandAvailability: Product.BrandAvailability? = null,
        val brandProductFilters: List<BrandProductFilter> = listOf(),
        val webBridgeImportJobTokens: List<Token<WEB_BRIDGE_IMPORT_JOB>> = listOf(),
    )
}

internal data class RecentlyAddedDraftProductQueryResult(
    val totalCount: Long = 0,
    val latestCreatedAt: Timestamp? = null,
)

private fun TypedCriteria<DbCatalogProduct>.addListingQualityFilters(
    session: ReadSession,
    productAlias: String,
    brandProductFilters: BrandProductFilters,
): TypedCriteria<DbCatalogProduct> {
    return add(
        Subqueries.exists(
            session.createCriteria<DbCatalogProductListingQualityMetrics>("plqm")
                .addEqProperty("$productAlias.token", "plqm.productToken")
                .defineAlias("plqm.allIssues", "plqmi")
                .addEq("plqmi.active", true)
                .addIn(
                    "plqmi.productListingQualityIssueType",
                    brandProductFilters.listingQualityIssueFilters
                        .map { ProductListingQualityIssueType.valueOf(it.stringValue!!) },
                )
                .idProjection<DbCatalogProductListingQualityMetrics>()
                .detach(),
        ),
    )
}

private fun TypedCriteria<DbCatalogProduct>.addListingQualityRecommendationFilters(
    session: ReadSession,
    productAlias: String,
    brandProductFilters: BrandProductFilters,
): TypedCriteria<DbCatalogProduct> {
    return add(
        Subqueries.exists(
            // I couldn't find a way to create a Yawn criteria as a subquery inside a typed criteria,
            // while using a column of the outer query inside the subquery.
            @Suppress("BanLegacyTypedCriteriaQueries")
            session.createCriteria<DbCatalogProductListingQualityRecommendation>("plqr")
                .addEqProperty("$productAlias.token", "plqr.productToken")
                .addEq("plqr.state", ProductListingQualityRecommendationState.APPLIED)
                .addIn(
                    "plqr.recommendationType",
                    brandProductFilters.listingQualityRecommendationFilters
                        .map { ProductListingQualityRecommendation.Type.valueOf(it.stringValue!!) },
                )
                .idProjection<DbCatalogProductListingQualityRecommendation>()
                .detach(),
        ),
    )
}

private fun TypedCriteria<DbCatalogProduct>.addCustomizableFilters(
    productAlias: String,
    brandProductFilters: BrandProductFilters,
): TypedCriteria<DbCatalogProduct> {
    return addExistenceFilters(brandProductFilters.customizableFilters) {
        DetachedCriteria.forClass(DbCatalogProductCustomization::class.java, "customization")
            .add(Restrictions.eq("customization.active", true))
            .add(Restrictions.eqProperty("$productAlias.token", "customization.productToken"))
            .setProjection(Projections.property("customization.productToken"))
    }
}

private fun TypedCriteria<DbCatalogProduct>.addPreorderableFilters(
    productAlias: String,
    brandProductFilters: BrandProductFilters,
): TypedCriteria<DbCatalogProduct> {
    return addExistenceFilters(brandProductFilters.preorderableFilters) {
        DetachedCriteria.forClass(DbCatalogProductOption::class.java, "preorderOption")
            .add(Restrictions.eqProperty("$productAlias.token", "preorderOption.productToken"))
            .add(Restrictions.ne("preorderOption.states.lifecycleState", SOFT_DELETED))
            .add(Restrictions.eq("preorderOption.orderability.orderabilityType", ProductOption.OrderabilityType.PREORDER))
            .setProjection(Projections.property("preorderOption.id"))
    }
}

private fun TypedCriteria<DbCatalogProduct>.addPublishReadinessFilters(
    productAlias: String,
    brandProductFilters: BrandProductFilters,
): TypedCriteria<DbCatalogProduct> {
    val readyRow = {
        DetachedCriteria.forClass(DbCatalogProductPublishReadiness::class.java, "publishReadiness")
            .add(Restrictions.eqProperty("$productAlias.token", "publishReadiness.token"))
            .add(Restrictions.eq("publishReadiness.isReadyToPublish", true))
            .setProjection(Projections.property("publishReadiness.token"))
    }
    val requestedValues = brandProductFilters.publishReadinessFilters.mapNotNullToSet { it.booleanValue }
    return when (requestedValues.singleOrNull()) {
        true -> addEq("$productAlias.states.lifecycleState", DRAFT).add(Subqueries.exists(readyRow()))
        false -> addEq("$productAlias.states.lifecycleState", DRAFT).add(Subqueries.notExists(readyRow()))
        null -> this
    }
}

private fun TypedCriteria<DbCatalogProduct>.addExistenceFilters(
    filters: List<BrandProductFilter>,
    subQuery: () -> DetachedCriteria,
): TypedCriteria<DbCatalogProduct> {
    val criterions = filters.mapNotNull { filter ->
        val booleanValue = filter.booleanValue ?: return@mapNotNull null
        if (booleanValue) {
            Subqueries.exists(subQuery())
        } else {
            Subqueries.notExists(subQuery())
        }
    }

    return when {
        criterions.size > 1 -> add(Restrictions.or(*criterions.toTypedArray()))
        criterions.size == 1 -> add(criterions.single())
        else -> this
    }
}

private fun TypedCriteria<DbCatalogProduct>.applyProductTypeFilters(
    productTypeFilters: Map<ProductType, Boolean>,
): TypedCriteria<DbCatalogProduct> {
    return applyIf(productTypeFilters.isNotEmpty()) {
        val filters = productTypeFilters.mapNotNull { filter ->
            when (filter.key) {
                PREORDER -> Restrictions.eq("orderability.isPreorderable", filter.value)
                SAMPLE -> null
                PRODUCT_TYPE_UNKNOWN -> null
            }
        }.toTypedArray()
        addAnd(*filters)
    }
}

private fun TypedCriteria<DbCatalogProduct>.addQueryCondition(
    query: String?,
    optionAlias: String,
    prefixMatchSkuOnly: Boolean,
    includeOptionName: Boolean = false,
): TypedCriteria<DbCatalogProduct> {
    if (query == null) return this

    val normalizedQuery = query.trim()
    if (normalizedQuery.isEmpty()) return this

    val tokens = normalizedQuery.splitByWhitespace().filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return this

    val skuMatchMode = if (prefixMatchSkuOnly) MatchMode.START else MatchMode.ANYWHERE
    val nameTokenCriteria = tokens.map { token ->
        CockroachDBRestrictions.caseInsensitiveLike("name", token, MatchMode.ANYWHERE)
    }
    val nameMatch = if (nameTokenCriteria.size == 1) {
        nameTokenCriteria.single()
    } else {
        Restrictions.and(*nameTokenCriteria.toTypedArray())
    }
    val criteria = mutableListOf(
        nameMatch,
        CockroachDBRestrictions.caseInsensitiveLike("$optionAlias.brandCode", normalizedQuery, skuMatchMode),
    )
    if (includeOptionName) {
        criteria.add(CockroachDBRestrictions.caseInsensitiveLike("$optionAlias.name", normalizedQuery, MatchMode.ANYWHERE))
    }
    return addOr(*criteria.toTypedArray())
}

private fun TypedCriteria<DbCatalogProduct>.addRequestStateCondition(
    state: StateCategory?,
): TypedCriteria<DbCatalogProduct> {
    return when (state) {
        StateCategory.DRAFT -> {
            addEq("states.lifecycleState", DRAFT)
        }

        StateCategory.ACTIVE -> {
            isPublishedAndForSale()
        }

        StateCategory.INACTIVE -> {
            addEq("states.lifecycleState", UNPUBLISHED)
        }

        StateCategory.OUT_OF_STOCK -> {
            this.addEq("states.lifecycleState", PUBLISHED)
                .addEq("states.state", SALES_PAUSED)
                .addIsNull("states.backorderedUntilDate")
        }

        StateCategory.BACKORDERED -> {
            this.addEq("states.lifecycleState", PUBLISHED)
                .addEq("states.state", SALES_PAUSED)
                .addIsNotNull("states.backorderedUntilDate")
        }

        StateCategory.PUBLISHED -> {
            addEq("states.lifecycleState", PUBLISHED)
        }

        StateCategory.UNPUBLISHED -> {
            addEq("states.lifecycleState", UNPUBLISHED)
        }

        StateCategory.LOW_STOCK, StateCategory.SELLING_FAST, StateCategory.STATE_CATEGORY_UNKNOWN, null -> {
            isNotDeleted()
        }
    }
}

fun <T : DbEntity> TypedCriteria<T>.filterDelistedProducts(
    session: ReadSession,
    productAlias: String,
): TypedCriteria<T> {
    return add(
        Subqueries.notExists(
            // Filter on `brandToken` to reduce the search space for products.
            // Without, the query generated ends up with a full table scan for `admin_delisted_products`.
            session.createCriteria<DbCatalogAdminDelistedProduct>("adp")
                .addEqProperty("adp.productToken", "$productAlias.token")
                .addEqProperty("adp.brandToken", "$productAlias.brandToken")
                .addIsNull("adp.relistedAt")
                .idProjection<DbCatalogAdminDelistedProduct>()
                .detach(),
        ),
    )
}

private fun TypedCriteria<DbCatalogProduct>.filterCounterfeitProducts(
    session: ReadSession,
    productAlias: String,
): TypedCriteria<DbCatalogProduct> {
    return add(
        Restrictions.not(
            Restrictions.and(
                Restrictions.eq("$productAlias.states.lifecycleState", UNPUBLISHED),

                Subqueries.exists(
                    session.createCriteria<DbCatalogInternalProductReview>("ipr")
                        .addEqProperty("ipr.productToken", "$productAlias.token")
                        .addEq("ipr.deleted", false)
                        .addIn("ipr.state", listOf(DENIED_SAFETY, DENIED_QUALITY))
                        .addEq("ipr.resolutionAction", ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN)
                        .idProjection<DbCatalogInternalProductReview>()
                        .detach(),
                ),
            ),
        ),
    )
}

/**
 * Extension function to apply web bridge import job filter to avoid duplication.
 * Supports filtering by multiple tokens with OR logic.
 */
private fun <T : DbEntity> TypedCriteria<T>.applyWebBridgeImportJobFilter(
    session: ReadSession,
    productAlias: String,
    webBridgeImportJobTokens: List<Token<WEB_BRIDGE_IMPORT_JOB>>,
): TypedCriteria<T> {
    return applyIfNotEmpty(webBridgeImportJobTokens) {
        val webBridgeItemAlias = "webBridgeItem"
        val subQuery = DetachedCriteria.forClass(DbCatalogWebBridgeImportJobItem::class.java, webBridgeItemAlias)
            .add(Restrictions.eqProperty("$productAlias.token", "$webBridgeItemAlias.productToken"))
            .createAlias("importJob", "importJob")
            .add(Restrictions.`in`("importJob.token", webBridgeImportJobTokens))
            .setProjection(Projections.property("$webBridgeItemAlias.productToken"))

        add(Subqueries.exists(subQuery))
    }
}

private data class BrandProductFilters(
    val productTypeFilters: List<BrandProductFilter>,
    val inventoryCountFilters: List<BrandProductFilter>,
    val skuFilters: List<BrandProductFilter>,
    val otherFilters: List<BrandProductFilter>,
    val listingQualityIssueFilters: List<BrandProductFilter>,
    val listingQualityRecommendationFilters: List<BrandProductFilter>,
    val brandProductTagFilters: List<BrandProductFilter>,
    val customizableFilters: List<BrandProductFilter>,
    val preorderableFilters: List<BrandProductFilter>,
    val publishReadinessFilters: List<BrandProductFilter>,
)

private fun TypedCriteria<DbCatalogProduct>.applyProductSearchFilter(
    productAlias: String,
    filter: BrandProductsQueries.ProductSearchFilter,
): TypedCriteria<DbCatalogProduct> {
    return applyIf(filter.excludeOpenSizingProducts) {
        addEq("orderability.perStyleMinOrderQuantity", Quantity.Zero)
    }
        .applyIf(filter.excludeCustomizableProducts) {
            // exclude products with active customizations by fetching all the active customizations
            // and checking if there exists a record
            val subQuery = DetachedCriteria.forClass(DbCatalogProductCustomization::class.java, "customization")
                .add(Restrictions.eq("customization.active", true))
                .add(Restrictions.eqProperty("$productAlias.token", "customization.productToken"))
                .setProjection(Projections.property("customization.productToken"))

            add(Subqueries.notExists(subQuery))
        }
        .applyIfNotEmpty(filter.brandProductTagTokens) {
            createAlias("brandProductTagRelations", "brandProductTagRelations")
            addEq("brandProductTagRelations.deleted", false)
            addIn("brandProductTagRelations.cid.brandProductTagToken", filter.brandProductTagTokens)
        }
        .applyIfNotEmpty(filter.excludeProductBasedCollectionTokens) {
            val subQuery =
                DetachedCriteria.forClass(DbCatalogProductBasedCollectionItem::class.java, "productBasedCollectionItem")
                    .add(Restrictions.`in`("productBasedCollectionToken", filter.excludeProductBasedCollectionTokens))
                    .add(Restrictions.eqProperty("$productAlias.token", "productBasedCollectionItem.productToken"))
                    .setProjection(Projections.property("productBasedCollectionItem.productToken"))

            add(Subqueries.notExists(subQuery))
        }
}

private fun TypedCriteria<DbCatalogProduct>.filterUnselectableProducts(
    filter: BrandProductsQueries.ProductSelectabilityFilter,
): TypedCriteria<DbCatalogProduct> {
    return applyIfNotNull(filter.shippingWindow) { window ->
        addEq("orderability.expectedShipDate", window.start)
        addEq("orderability.expectedShipWindowDays", window.durationDays)
    }
        .applyIf(filter.excludeNotForSaleProducts) {
            addEq("states.state", FOR_SALE)
        }
        .applyIf(filter.preorderFilter == PreorderFilter.ONLY) {
            addEq("orderability.isPreorderable", true)
        }
        .applyIf(filter.preorderFilter == PreorderFilter.EXCEPT) {
            addEq("orderability.isPreorderable", false)
        }
}

private fun TypedCriteria<DbCatalogProduct>.filterUnselectableProductOptions(
    optionAlias: String,
    filter: BrandProductsQueries.ProductSelectabilityFilter,
): TypedCriteria<DbCatalogProduct> {
    return applyIfNotNull(filter.shippingWindow) { window ->
        addEq("$optionAlias.orderability.expectedShipDate", window.start)
        addEq("$optionAlias.orderability.expectedShipWindowDays", window.durationDays)
    }
        .applyIf(filter.excludeNotForSaleProducts) {
            addEq("states.state", FOR_SALE)
            addEq("$optionAlias.states.state", FOR_SALE)
        }
        // Even though this is the filter for options, we filter by the product's preorder status,
        // because preorders are represented at the product level. This is being actively changed
        // to point to option-level, but as of 2024-11-19 its not there yet.
        .applyIf(filter.preorderFilter == PreorderFilter.ONLY) {
            addEq("orderability.isPreorderable", true)
        }
        .applyIf(filter.preorderFilter == PreorderFilter.EXCEPT) {
            addEq("orderability.isPreorderable", false)
        }
}

/**
 * Puts DRAFT products before every other lifecycle state, so brands see the products that still need
 * listing details (and ship dates) first. Other states keep their relative order from the next sort.
 */
private object DraftsFirstOrder : MultiColumnCustomOrderBy(SortOrder.ASC, listOf("states.lifecycleState")) {
    override fun toSqlString(criteria: Criteria?, criteriaQuery: CriteriaQuery?): String {
        requireNotNull(criteria)
        requireNotNull(criteriaQuery)
        val lifecycleColumn = criteriaQuery.getColumnsUsingProjection(criteria, "states.lifecycleState").single()
        return "CASE WHEN $lifecycleColumn = '${DRAFT.name}' THEN 1 ELSE 2 END ASC"
    }
}

private class SelectabilityOrder(
    private val selectabilityFilter: BrandProductsQueries.ProductSelectabilityFilter,
    private val sortBy: SearchEligibleProductsRequest.SortBy?,
) : MultiColumnCustomOrderBy(SortOrder.ASC, listOf()) {

    init {
        when (selectabilityFilter.preorderFilter) {
            PreorderFilter.ONLY, PreorderFilter.EXCEPT -> dynamicProperties.add("orderability.isPreorderable")
            PreorderFilter.ALL -> {} // do nothing, since this won't include anything in the order by
        }
        if (selectabilityFilter.shippingWindow != null) {
            dynamicProperties.add("orderability.expectedShipDate")
            dynamicProperties.add("orderability.expectedShipWindowDays")
        }
        if (selectabilityFilter.excludeNotForSaleProducts) {
            dynamicProperties.add("state")
        }
        dynamicProperties.add(
            when (sortBy) {
                RECENTLY_CREATED -> "createdAt"
                A_TO_Z -> "name"
                SORT_BY_UNKNOWN, null -> "updatedAt"
            },
        )
    }

    override fun toSqlString(criteria: Criteria?, criteriaQuery: CriteriaQuery?): String {
        // these must be provided or we can't translate from hibernate props -> column names
        requireNotNull(criteria)
        requireNotNull(criteriaQuery)
        val preordersCondition = when (selectabilityFilter.preorderFilter) {
            PreorderFilter.ONLY -> "${columnName(criteria, criteriaQuery, "orderability.isPreorderable")} = true"
            PreorderFilter.EXCEPT -> "${columnName(criteria, criteriaQuery, "orderability.isPreorderable")} = false"
            PreorderFilter.ALL -> null
        }

        val validWindowCondition = selectabilityFilter.shippingWindow?.let { window ->
            "${columnName(criteria, criteriaQuery, "orderability.expectedShipDate")} = '${window.start}' AND " +
                "${columnName(criteria, criteriaQuery, "orderability.expectedShipWindowDays")} = ${window.durationDays}"
        }

        val productForSaleCondition = if (selectabilityFilter.excludeNotForSaleProducts) {
            "${columnName(criteria, criteriaQuery, "state")} = '$FOR_SALE'"
        } else {
            null
        }

        val orderByCondition = listOfNotNull(
            preordersCondition,
            validWindowCondition,
            productForSaleCondition,
        ).joinToString(" AND ")

        val (fieldForRecentSort, direction) = when (sortBy) {
            RECENTLY_CREATED -> "createdAt" to "DESC"
            A_TO_Z -> "name" to "ASC"
            SORT_BY_UNKNOWN, null -> "updatedAt" to "DESC"
        }
        val sortClause = "${columnName(criteria, criteriaQuery, fieldForRecentSort)} $direction"

        return if (orderByCondition.isNotEmpty()) {
            "CASE WHEN $orderByCondition THEN 1 ELSE 2 END, $sortClause"
        } else {
            sortClause
        }
    }

    private fun columnName(criteria: Criteria, criteriaQuery: CriteriaQuery, propertyName: String): String {
        return criteriaQuery.getColumnsUsingProjection(criteria, propertyName).single()
    }
}

private class OptionSelectabilityOrder(
    private val selectabilityFilter: BrandProductsQueries.ProductSelectabilityFilter,
    private val sortBy: SearchEligibleProductsRequest.SortBy?,
) : MultiColumnCustomOrderBy(SortOrder.ASC, listOf()) {

    init {
        when (selectabilityFilter.preorderFilter) {
            PreorderFilter.ONLY, PreorderFilter.EXCEPT -> dynamicProperties.add("orderability.isPreorderable")
            PreorderFilter.ALL -> {} // do nothing, since this won't include anything in the order by
        }
        if (selectabilityFilter.shippingWindow != null) {
            dynamicProperties.add("option.orderability.expectedShipDate")
            dynamicProperties.add("option.orderability.expectedShipWindowDays")
        }
        if (selectabilityFilter.excludeNotForSaleProducts) {
            dynamicProperties.add("states.state")
            dynamicProperties.add("option.states.state")
        }
        dynamicProperties.add(
            when (sortBy) {
                RECENTLY_CREATED -> "createdAt"
                A_TO_Z -> "name"
                SORT_BY_UNKNOWN, null -> "updatedAt"
            },
        )
    }

    override fun toSqlString(criteria: Criteria?, criteriaQuery: CriteriaQuery?): String {
        // these must be provided or we can't translate from hibernate props -> column names
        requireNotNull(criteria)
        requireNotNull(criteriaQuery)
        val preordersCondition = when (selectabilityFilter.preorderFilter) {
            // Even though this is the order for options, we use the product's preorder status,
            // because preorders are represented at the product level. This is being actively changed
            // to point to option-level, but as of 2024-11-19 its not there yet.
            PreorderFilter.ONLY -> "${columnName(criteria, criteriaQuery, "orderability.isPreorderable")} = true"
            PreorderFilter.EXCEPT -> "${columnName(criteria, criteriaQuery, "orderability.isPreorderable")} = false"
            PreorderFilter.ALL -> null
        }

        val validWindowCondition = selectabilityFilter.shippingWindow?.let { window ->
            buildString {
                append(columnName(criteria, criteriaQuery, "option.orderability.expectedShipDate"))
                    .append(" = '${window.start}' AND ")
                append(columnName(criteria, criteriaQuery, "option.orderability.expectedShipWindowDays"))
                    .append(" = ${window.durationDays}")
            }
        }

        val productForSaleCondition = if (selectabilityFilter.excludeNotForSaleProducts) {
            "${columnName(criteria, criteriaQuery, "states.state")} = '$FOR_SALE' AND " +
                "${columnName(criteria, criteriaQuery, "option.states.state")} = '$FOR_SALE'"
        } else {
            null
        }

        val orderByCondition = listOfNotNull(
            preordersCondition,
            validWindowCondition,
            productForSaleCondition,
        ).joinToString(" AND ")

        val (fieldForRecentSort, direction) = when (sortBy) {
            RECENTLY_CREATED -> "createdAt" to "DESC"
            A_TO_Z -> "name" to "ASC"
            SORT_BY_UNKNOWN, null -> "updatedAt" to "DESC"
        }
        val sortClause = "${columnName(criteria, criteriaQuery, fieldForRecentSort)} $direction"

        return if (orderByCondition.isNotEmpty()) {
            "CASE WHEN $orderByCondition THEN 1 ELSE 2 END, $sortClause"
        } else {
            sortClause
        }
    }

    private fun columnName(criteria: Criteria, criteriaQuery: CriteriaQuery, propertyName: String): String {
        return criteriaQuery.getColumnsUsingProjection(criteria, propertyName).single()
    }
}
