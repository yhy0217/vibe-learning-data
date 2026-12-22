package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.filterIf
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.Page
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.PaginationData
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.EXISTING_INTEGRATIONS
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.SalesChannelV2MigrationProductImportPreference
import com.faire.shop_integration.SearchProductsToImportForSalesChannelV2Response
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference.PUBLISH
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.match.BrandPosCatalogSearcher
import com.faire.shop_integration.persistence.ShopIntegrationDatabase
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductImportPreference
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.REQUESTED
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.google.inject.Provider
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.ceil

private const val DEFAULT_PRODUCTS_LIMIT_PER_QUERY_IN_TEST = 1L
private const val DEFAULT_PRODUCTS_LIMIT_PER_QUERY = 200L
private const val PENDING_SALES_CHANNEL_REMOVAL_CHUNK_SIZE = 50

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class PosProductImportPreferenceService @Inject internal constructor(
    private val brandPosCatalogSearcher: BrandPosCatalogSearcher,
    private val transactor: Transactor,
    private val dbPosProductImportPreferenceFactory: DbPosProductImportPreference.Factory,
    private val shopIntegrationDatabaseProvider: Provider<ShopIntegrationDatabase>,
    private val env: Env,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) {
    fun searchUnlinkedProductsToImportForSalesChannelV2(
        posLinkId: Id<DbPosLink>,
        query: String?,
        searchBy: PosProductOptionSearchBy,
        pageNumber: Long,
        pageSize: Long,
    ): SearchProductsToImportForSalesChannelV2Response {
        val (productSummaries, searchTotals) = brandPosCatalogSearcher.buildProductSummariesAndSearchTotals(
            posLinkId = posLinkId,
            query = query,
            searchBy = searchBy,
            includeInvalid = true,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )

        val searchedPosProductExternalIds = productSummaries.mapNotNullToSet { it.externalId }

        val (productImportPreferences, importPreferenceCounts) = buildProductImportPreferencesAndPreferenceCounts(
            posLinkId = posLinkId,
            searchedPosProductExternalIds = searchedPosProductExternalIds,
            searchedTotalProducts = searchTotals.totalProducts,
            query = query,
            includeInvalid = true,
        )

        return SearchProductsToImportForSalesChannelV2Response(
            products = productSummaries,
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = Page.calculatePageCount(searchTotals.totalProducts, pageSize),
                totalResults = searchTotals.totalProducts,
            ),
            totalProducts = searchTotals.totalProducts,
            totalProductVariants = searchTotals.totalProductOptions,
            productImportPreferences = productImportPreferences.map { importPreference ->
                SalesChannelV2MigrationProductImportPreference(
                    externalId = importPreference.externalId,
                    importToFaire = importPreference.importToFaire,
                    setByUser = importPreference.setByUser,
                )
            },
            totalProductsToImport = importPreferenceCounts.totalProductsToImport,
            totalProductsNotToImport = importPreferenceCounts.totalProductsNotToImport,
        )
    }

    private fun buildProductImportPreferencesAndPreferenceCounts(
        posLinkId: Id<DbPosLink>,
        searchedPosProductExternalIds: Set<String>,
        searchedTotalProducts: Long,
        query: String?,
        includeInvalid: Boolean,
    ): Pair<List<ProductImportPreference>, ProductsImportPreferenceCounts> {
        val productImportPreferences = mutableListOf<ProductImportPreference>()
        lateinit var importPreferenceCounts: ProductsImportPreferenceCounts

        val externalIdsToImport = transactor.callPrimaryReadOnly { session ->
            // Fetch and add all requested product import preferences
            val dbRequestedProductImportPreferences = session.runSlowQuery {
                PosProductImportPreferenceQueries.findAllByPosLinkId(
                    session = session,
                    posLinkId = posLinkId,
                )
            }

            productImportPreferences.addAll(
                dbRequestedProductImportPreferences
                    .asSequence()
                    .mapNotNull { importPreference ->
                        if (
                            importPreference.posProductExternalId in searchedPosProductExternalIds
                            && importPreference.state == REQUESTED
                        ) {
                            ProductImportPreference(
                                externalId = importPreference.posProductExternalId,
                                importToFaire = importPreference.importToFaire,
                                setByUser = importPreference.setByUser,
                            )
                        } else {
                            null
                        }
                    },
            )

            val totalProductsNotToImport = dbRequestedProductImportPreferences.count {
                !it.importToFaire && it.setByUser && it.state == REQUESTED
            }.toLong()
            val totalProcessedProducts = dbRequestedProductImportPreferences.count { it.state != REQUESTED }.toLong()
            val totalProducts = if (query.isNullOrBlank()) {
                searchedTotalProducts
            } else {
                // We need to fetch total count of products to import because QUERY will filter out some products.
                session.runSlowQuery {
                    shopIntegrationDatabaseProvider.get()
                        .posProductQueries
                        .findProductsToImportTotalCount(posLinkId = posLinkId.id, includeInvalid = includeInvalid)
                        .executeAsOne()
                }.totalProducts
            }

            importPreferenceCounts = ProductsImportPreferenceCounts(
                totalProductsToImport = totalProducts - totalProductsNotToImport - totalProcessedProducts,
                totalProductsNotToImport = totalProductsNotToImport,
            )

            searchedPosProductExternalIds - dbRequestedProductImportPreferences.mapToSet {
                it.posProductExternalId
            }
        }

        // Add all remaining product import preferences.
        productImportPreferences.addAll(
            externalIdsToImport.map { externalId ->
                ProductImportPreference(
                    externalId = externalId,
                    importToFaire = true, // By default, set preference to import.
                    setByUser = false,
                )
            },
        )

        return Pair(productImportPreferences, importPreferenceCounts)
    }

    fun upsertProductsToImportForSalesChannelV2(
        posLinkId: Id<DbPosLink>,
        request: UpdateProductsToImportForSalesChannelV2Request,
        searchBy: PosProductOptionSearchBy,
    ) {
        val requestedImportToFaire = request.productImportPreference == PUBLISH

        transactor.callPrimary { session ->
            val externalIdsToUpdate = if (request.selectAll == true) {
                val productsLimitPerQuery = if (env.isTest) {
                    // Limit queried products in test environment.
                    DEFAULT_PRODUCTS_LIMIT_PER_QUERY_IN_TEST
                } else {
                    DEFAULT_PRODUCTS_LIMIT_PER_QUERY
                }

                val externalIds = mutableSetOf<String>()

                session.runSlowQuery {
                    val (searchResult, searchTotals) = brandPosCatalogSearcher.searchProductsToImport(
                        posLinkId = posLinkId,
                        query = request.query,
                        searchBy = searchBy,
                        includeInvalid = false,
                        pageNumber = 1,
                        pageSize = productsLimitPerQuery,
                    )

                    externalIds.addAll(searchResult.mapNotNullToSet { it.productExternalId })

                    // Fetch remaining products to import if products are more than productsLimitPerQuery.
                    val remainingSearchCounts = ceil(searchTotals.totalProducts / productsLimitPerQuery.toDouble()).toLong() - 1

                    // Start from page 2 because we already fetched page 1.
                    for (searchCount in 0..<remainingSearchCounts) {
                        val (searchResult, _) = brandPosCatalogSearcher.searchProductsToImport(
                            posLinkId = posLinkId,
                            query = request.query,
                            searchBy = searchBy,
                            includeInvalid = false,
                            pageNumber = searchCount + 2,
                            pageSize = productsLimitPerQuery,
                        )

                        externalIds.addAll(searchResult.mapNotNullToSet { it.productExternalId })
                    }
                }

                externalIds
            } else {
                request.externalIds.toSet()
            }

            val dbPosProductImportPreferences = PosProductImportPreferenceQueries.findAllByPosProductExternalIds(
                session = session,
                posLinkId = posLinkId,
                posProductExternalIds = externalIdsToUpdate,
            )

            for (dbPosProductImportPreference in dbPosProductImportPreferences) {
                if (shouldUpdateDbPosProductImportPreference(session, dbPosProductImportPreference, requestedImportToFaire)) {
                    dbPosProductImportPreference.importToFaire = requestedImportToFaire
                    dbPosProductImportPreference.setByUser = true
                    session.update(dbPosProductImportPreference)
                }
            }

            if (shouldInsertProductImportPreferences(session, posLinkId, requestedImportToFaire)) {
                val externalIdsToInsert = externalIdsToUpdate - dbPosProductImportPreferences.mapToSet {
                    it.posProductExternalId
                }
                externalIdsToInsert.map { externalId ->
                    val dbPosProduct = PosProductQueries.singleByExternalId(session, posLinkId, externalId)
                    dbPosProductImportPreferenceFactory.create(
                        session = session,
                        posLinkId = posLinkId,
                        dbPosProduct = dbPosProduct,
                        importToFaire = requestedImportToFaire, // requestedImportToFaire is always false at this point.
                        state = REQUESTED,
                    )
                }
            }
        }
    }

    fun fetchAllNotToImportProducts(posLinkId: Id<DbPosLink>, isScheduledSalesChannelRemoval: Boolean): Set<String> {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosProductImportPreferences = PosProductImportPreferenceQueries.findAllRequestedByPosLinkId(
                session = session,
                posLinkId = posLinkId,
            )
            dbPosProductImportPreferences
                .asSequence()
                .filterIf(!isScheduledSalesChannelRemoval) { dbPosProductImportPreference ->
                    // This query is used by RemoveFaireSalesChannelsForShopifyProductsJob when fetching all products to
                    // remove the sales channel for.
                    // If it is a scheduled job, then we do not care about the importToFaire value, since we will by default
                    // remove the sales channel for all unmatched products (which at this point, are products with a
                    // dbPosProductImportPreference).
                    // If it is not the scheduled job, we should only consider it a `do not import` preference when that was
                    // explicitly set by the user. If it was not set by the user, then given that the default preference we
                    // show in the UI is to import, we should assume they want it imported.
                    !dbPosProductImportPreference.importToFaire && dbPosProductImportPreference.setByUser
                }
                .mapToSet { it.posProductExternalId }
        }
    }

    fun updateProductImportPreferencesState(
        posLinkId: Id<DbPosLink>,
        externalIds: Set<String>,
        state: PosProductImportPreferenceState,
        isScheduledSalesChannelRemoval: Boolean,
    ) {
        transactor.callPrimary { session ->
            val dbProductImportPreferences = PosProductImportPreferenceQueries.findAllRequestedByPosProductExternalIds(
                session = session,
                posLinkId = posLinkId,
                posProductExternalIds = externalIds,
            )

            for (dbProductImportPreference in dbProductImportPreferences) {
                dbProductImportPreference.state = state

                if (!dbProductImportPreference.importToFaire || isScheduledSalesChannelRemoval) {
                    dbProductImportPreference.posProduct.deleted = true
                }
                session.update(dbProductImportPreference)
            }
        }
    }

    fun updateRequestedImportToProductPreferencesState(
        posLinkId: Id<DbPosLink>,
        state: PosProductImportPreferenceState,
        isScheduledSalesChannelRemoval: Boolean,
    ) {
        transactor.callPrimary { session ->
            val dbProductImportPreferences = PosProductImportPreferenceQueries.findAllRequestedImportToFaireByPosLinkId(
                session = session,
                posLinkId = posLinkId,
                isScheduledSalesChannelRemoval = isScheduledSalesChannelRemoval,
            )

            for (dbProductImportPreference in dbProductImportPreferences) {
                dbProductImportPreference.state = state
                session.update(dbProductImportPreference)
            }
        }
    }

    /**
     * Records a pending Faire sales channel removal for each Shopify product as a REQUESTED "do not import"
     * preference, so the removal outlives the skipped job. Rows already REQUESTED keep their values; rows in any
     * other state are reset to REQUESTED. Returns the external ids that have no pos product, which get no row.
     */
    fun recordPendingSalesChannelRemovals(posLinkId: Id<DbPosLink>, externalIds: Set<String>): Set<String> {
        val externalIdsWithoutPosProduct = mutableSetOf<String>()

        externalIds.chunked(PENDING_SALES_CHANNEL_REMOVAL_CHUNK_SIZE).asSequence().forEach { externalIdsChunk ->
            transactor.callPrimary { session ->
                val dbImportPreferences = PosProductImportPreferenceQueries.findAllByPosProductExternalIds(
                    session = session,
                    posLinkId = posLinkId,
                    posProductExternalIds = externalIdsChunk.toSet(),
                )

                for (dbImportPreference in dbImportPreferences.filter { it.state != REQUESTED }) {
                    dbImportPreference.state = REQUESTED
                    dbImportPreference.importToFaire = false
                    dbImportPreference.setByUser = true
                    session.update(dbImportPreference)
                }

                val externalIdsWithoutImportPreference = externalIdsChunk - dbImportPreferences.mapToSet {
                    it.posProductExternalId
                }
                for (externalId in externalIdsWithoutImportPreference) {
                    val dbPosProduct = PosProductQueries.singleOrNullByExternalId(session, posLinkId, externalId)
                    if (dbPosProduct == null) {
                        externalIdsWithoutPosProduct.add(externalId)
                    } else {
                        dbPosProductImportPreferenceFactory.create(
                            session = session,
                            posLinkId = posLinkId,
                            dbPosProduct = dbPosProduct,
                            importToFaire = false,
                            state = REQUESTED,
                            setByUser = true,
                        )
                    }
                }
            }
        }

        return externalIdsWithoutPosProduct
    }

    fun markUnmatchedProductsNotImportToFaire(
        posLinkId: Id<DbPosLink>,
    ) {
        val unmatchedExternalIds = transactor.callPrimaryReadOnly { _ ->
            return@callPrimaryReadOnly shopIntegrationDatabaseProvider.get()
                .posProductQueries
                .findAllUnmatchedProductExternalIds(posLinkId = posLinkId.id)
                .executeAsList()
        }

        if (unmatchedExternalIds.isEmpty()) {
            return
        }

        insertProductImportPreferencesByExternalIds(
            posLinkId = posLinkId,
            externalIdsToInsert = unmatchedExternalIds.toSet(),
            importToFaire = false,
            setByUser = false,
        )
    }

    @Trace
    private fun insertProductImportPreferencesByExternalIds(
        posLinkId: Id<DbPosLink>,
        externalIdsToInsert: Set<String>,
        importToFaire: Boolean,
        setByUser: Boolean,
    ) {
        externalIdsToInsert.chunked(50).asSequence().forEach { externalIdsToInsertChunk ->
            transactor.callPrimary { session ->
                val posProductExternalIdsWithoutImportPreference =
                    PosProductImportPreferenceQueries.findAllPosProductExternalIdsWithoutImportPreference(
                        session = session,
                        posLinkId = posLinkId,
                        posProductExternalIds = externalIdsToInsertChunk.toSet(),
                    )
                for (posProductExternalId in posProductExternalIdsWithoutImportPreference) {
                    val dbPosProduct = PosProductQueries.singleByExternalId(session, posLinkId, posProductExternalId)
                    dbPosProductImportPreferenceFactory.create(
                        session = session,
                        posLinkId = posLinkId,
                        dbPosProduct = dbPosProduct,
                        importToFaire = importToFaire,
                        state = REQUESTED,
                        setByUser = setByUser,
                    )
                }
            }
        }
    }

    private fun shouldInsertProductImportPreferences(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        requestedImportToFaire: Boolean,
    ): Boolean {
        // For the V2 migration flow for low risk, existing integration brands, we asynchronously create an
        // importToFaire = false preference for all unmatched products. We need to create an import preference with
        // importToFaire = true for these brands in case this request is executed before the asynchronous job completes.
        // For all other migration flows, we only need to insert a record for preference importToFaire = false if it
        // doesn't exist.
        return if (!requestedImportToFaire) {
            true
        } else {
            val releaseBucket = productAutoCreationAndStatusSyncReleaseHelper.getBucketForBrandLink(
                session = session,
                dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)!!,
            )
            releaseBucket == EXISTING_INTEGRATIONS
        }
    }

    private fun shouldUpdateDbPosProductImportPreference(
        session: ReadSession,
        dbPosProductImportPreference: DbPosProductImportPreference,
        requestedImportToFaire: Boolean,
    ): Boolean {
        return dbPosProductImportPreference.state == REQUESTED &&
            (dbPosProductImportPreference.importToFaire != requestedImportToFaire || !dbPosProductImportPreference.setByUser)
    }
}

internal data class ProductImportPreference(
    val externalId: String,
    val importToFaire: Boolean,
    val setByUser: Boolean,
)

internal data class ProductsImportPreferenceCounts(
    val totalProductsToImport: Long,
    val totalProductsNotToImport: Long,
)
