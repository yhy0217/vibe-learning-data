package com.faire.product_based_collections

import com.faire.address.AddressUtils
import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.common.toValidatedToken
import com.faire.api.requireAuth
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.brand.BrandQueries
import com.faire.brand.promos.BrandPromoCollectionFilteringService
import com.faire.brand.promos.BrandPromoCollectionQueries
import com.faire.brand.promos.BrandPromoEditHistory
import com.faire.brand.promos.toBrandPromoCollectionFilteringServiceRetailer
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.VIDEO
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.Page
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.getRetailer
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.state_machine.StateTransition.Result
import com.faire.core.time.Clock
import com.faire.core.tracing.trace
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.images.DbImage
import com.faire.images.ImageOwnershipChecker
import com.faire.images.ImageQueries
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.BackendDatabase
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.toId
import com.faire.prepack.DbBackendProductCollection
import com.faire.product.DbBackendProduct
import com.faire.product.ProductQueries
import com.faire.product.RestrictedAlcoholTaxonomyTypeFetcher
import com.faire.product_based_collections.BrandProductBasedCollectionCRUDService.ProductBasedCollectionForCRUDService
import com.faire.product_based_collections.InternalProductBasedCollectionPromoService.PromoUpdateIdentifier
import com.faire.product_based_collections.InternalProductBasedCollectionPromoService.PromoUpdates
import com.faire.product_based_collections.ProductBasedCollectionEnrichmentHelper.getPbcImage
import com.faire.product_based_collections.ProductBasedCollectionSettings.PRODUCT_BASED_COLLECTION_ITEMS_DEFAULT_PAGE_SIZE
import com.faire.product_based_collections.ProductBasedCollectionValidator.ItemsUpdateOutcome
import com.faire.product_based_collections.RealRetailerProductBasedCollectionReadService.Companion.BRAND_PORTAL_COLLECTION_STATES
import com.faire.product_based_collections.RealRetailerProductBasedCollectionReadService.Companion.RETAILER_COLLECTION_STATES
import com.faire.proto.data.BrandProductBasedCollectionItemsResponse
import com.faire.proto.data.BrandProductBasedCollectionResponse
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.State.ACTIVE
import com.faire.proto.data.BrandPromoCollection.State.PENDING
import com.faire.proto.data.CollectionPromo
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionMetadata
import com.faire.proto.data.ProductBasedCollectionMetadataResponse
import com.faire.proto.data.ProductBasedCollectionOrderingRequest
import com.faire.proto.data.ProductBasedCollectionOrderingRequest.ProductBasedCollectionOrdering
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionSearchResult
import com.faire.proto.data.ProductBasedCollectionSortBy
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.proto.data.ProductBasedCollectionType.LINE_SHEET
import com.faire.proto.data.ProductBasedCollectionType.PRODUCT_BASED_COLLECTION_TYPE_UNKNOWN
import com.faire.proto.data.ProductCollectionMetadataResponse
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest.ProductBasedCollectionItemOrdering
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import com.faire.proto.data.UploadProductBasedCollectionVideoResponse
import com.faire.retailers.RetailerQueries
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import com.faire.settings.Settings
import com.faire.users.UserReferenceQueries
import com.faire.video.VideoCRUDService
import com.faire.video.VideoUploader
import com.faire.video.product_based_collections.DbProductBasedCollectionVideo
import com.faire.yawn.project.YawnProjection
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.util.Collections

private val logger = Logger.getLogger(ProductArea.CORE_COLLECTIONS)

private const val ITEMS_UPDATE_LOCK_GIVE_UP_MILLIS = 10_000L

@YawnProjection
internal data class ProductTokenAndId(
    val token: Token<PRODUCT>,
    val id: Id<DbBackendProduct>,
)

private data class ItemsUpdateResult(
    val response: BrandProductBasedCollectionItemsResponse,
    val itemsChanged: Boolean,
)

/**
 * This service is responsible for managing CRUD for Product Based Collections
 * which includes derivation from DbProductCollection
 */
@Singleton
internal class RealBrandProductBasedCollectionCRUDService @Inject constructor(
    private val collectionPersistence: BrandProductBasedCollectionPersistence,
    private val collectionVideos: BrandProductBasedCollectionVideos,
    private val collectionResponseRenderer: BrandProductBasedCollectionResponseRenderer,
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val wireAdapter: WireAdapter,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val productBasedCollectionValidator: ProductBasedCollectionValidator,
    private val dbProductBasedCollectionVideoFactory: DbProductBasedCollectionVideo.Factory,
    private val preorderableProductUtils: PreorderableProductUtils,
    private val preorderableProductUtilsUserProvider: ActionScoped<PreorderableProductUtilsUser>,
    private val videoCRUDService: VideoCRUDService,
    private val videoUploader: VideoUploader,
    private val clock: Clock,
    private val restrictedAlcoholTaxonomyTypeFetcher: RestrictedAlcoholTaxonomyTypeFetcher,
    private val jobPublisher: JobPublisher,
    private val productBasedCollectionPromoService: InternalProductBasedCollectionPromoService,
    private val brandPromoCollectionFilteringService: BrandPromoCollectionFilteringService,
    private val sessionDataProvider: SessionDataProvider,
    private val imageOwnershipChecker: ImageOwnershipChecker,
    private val tracer: Tracer,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val productBasedCollectionLock: ProductBasedCollectionLock,
    private val backendDatabase: BackendDatabase,
    private val eventPublisher: EventPublisher,
    private val realRetailerProductBasedCollectionReadService: RealRetailerProductBasedCollectionReadService,
    private val retailerProductBasedCollectionTileService: RetailerProductBasedCollectionTileService,
    private val displayProductManager: DisplayProductManager,
    private val productBasedCollectionPromoManagerProvider: ProductBasedCollectionPromoManagerProvider,
    private val validatedDisplayProductMetadataDisplayConverter: ValidatedDisplayProductMetadataDisplayConverter,
    private val productBasedCollectionRestrictedCategoryFetcher: ProductBasedCollectionRestrictedCategoryFetcher,
    private val brandPromoEditHistory: BrandPromoEditHistory,
) : BrandProductBasedCollectionCRUDService {

    private fun getProductBasedCollectionListPaginated(
        type: ProductBasedCollectionType,
        brandToken: Token<BRAND>,
        states: List<ProductBasedCollectionState>,
        nonEmptyCollectionsOnly: Boolean,
        page: Int,
        pageSize: Int,
        throwIfNoUserSession: Boolean,
        sortBy: ProductBasedCollectionSortBy?,
        query: String?,
    ): QueryResultWithTotalCountGroupedByState<ProductBasedCollectionWithItemCount> {
        val canViewPreorderProducts = try {
            preorderableProductUtils.currentSessionCanViewPreorderableProducts(
                preorderProductsUtilsUser = preorderableProductUtilsUserProvider.get(),
                brandToken = brandToken.id,
            )
        } catch (e: Exception) {
            if (throwIfNoUserSession) {
                throw e
            }
            false
        }

        val restrictedTaxonomyTypes = restrictedAlcoholTaxonomyTypeFetcher.getRestrictedTaxonomyTypesForSession(
            brandToken,
        )

        // avoids breaking the NOT IN clause in the query
        val excludeTaxonomyTypeTokens = if (restrictedTaxonomyTypes.isEmpty()) {
            listOf("")
        } else {
            restrictedTaxonomyTypes.map { it.id }
        }

        return transactor.callReplicaReadOnly { session ->
            val effectiveSortBy = sortBy?.toString() ?: ProductBasedCollectionSortBy.CUSTOM_ORDER.toString()
            val effectiveQuery = query?.takeIf { it.isNotBlank() }
            val productCollectionIds = backendDatabase.productBasedCollectionQueries.listProductBasedCollections(
                brandToken = brandToken.id,
                type = type.toString(),
                states = states.map { it.toString() },
                sortBy = effectiveSortBy,
                pageSize = pageSize.toLong(),
                offset = ((page - 1) * pageSize).toLong(),
                nonEmptyCollectionsOnly = nonEmptyCollectionsOnly,
                canViewPreorderProducts = canViewPreorderProducts,
                excludeTaxonomyTypeTokens = excludeTaxonomyTypeTokens,
                retailerCountry = null,
                retailerState = null,
                query = effectiveQuery,
            ).executeAsList().map { result ->
                @Suppress("UseIdCastAs") // False positive: result.id is Long, not Id<*>, must use toId()
                result.id.toId<DbProductBasedCollection>()
            }

            val totalProductCollection = backendDatabase.productBasedCollectionQueries.countProductBasedCollections(
                brandToken = brandToken.id,
                type = type.toString(),
                states = BRAND_PORTAL_COLLECTION_STATES.map { it.toString() },
                nonEmptyCollectionsOnly = nonEmptyCollectionsOnly,
                canViewPreorderProducts = canViewPreorderProducts,
                excludeTaxonomyTypeTokens = excludeTaxonomyTypeTokens,
                retailerCountry = null,
                retailerState = null,
                query = effectiveQuery,
            ).executeAsList()

            val dbCollections = ProductBasedCollectionQueries.findByIdsOrdered(
                session = session,
                ids = productCollectionIds,
                sortBy = sortBy,
            )

            val totalCount = totalProductCollection.filter { collectionCount ->
                states.map { it.name }.contains(collectionCount.state)
            }.sumOf { it.COUNT }

            QueryResultWithTotalCountGroupedByState(
                results = getBrandProductBasedCollectionsWithItemCount(session, dbCollections),
                totalCount = totalCount,
                statesToCounts = totalProductCollection.associate { it.state to it.COUNT },
            )
        }
    }

    private fun getBrandProductBasedCollectionsWithItemCount(
        session: ReadSession,
        dbCollections: List<DbProductBasedCollection>,
    ): List<ProductBasedCollectionWithItemCount> {
        val itemCounts = ProductBasedCollectionQueries.getActiveProductBasedCollectionItemCounts(
            session = session,
            productBasedCollectionTokens = dbCollections.map { it.token },
        )

        return dbCollections.map { dbCollection ->
            ProductBasedCollectionWithItemCount(
                productBasedCollection = dbCollection.toWireWithoutItems(wireAdapter),
                totalItems = itemCounts[dbCollection.token] ?: 0L,
            )
        }
    }

    private fun getProductBasedCollectionListOptimizedPaginated(
        brandToken: Token<BRAND>,
        states: List<ProductBasedCollectionState>,
        nonEmptyCollectionsOnly: Boolean,
        page: Int,
        pageSize: Int,
    ): QueryResultWithTotalCountGroupedByState<ProductBasedCollectionForCRUDService> {
        val sessionData = sessionDataProvider.get()
        val retailer = sessionData?.retailerToken?.let { wireCache.getRetailer(it) }
        val retailerAddress = AddressUtils.bestLocation(retailer)

        val canViewPreorderProducts = preorderableProductUtils.currentSessionCanViewPreorderableProducts(
            preorderProductsUtilsUser = preorderableProductUtilsUserProvider.get(),
            brandToken = brandToken.id,
        )

        val restrictedAlcoholTaxonomyTypes = restrictedAlcoholTaxonomyTypeFetcher.getRestrictedTaxonomyTypesForSession(brandToken)

        val restrictedCategoryTaxonomyTypes = Country.fromIsoCode(retailer?.country)
            ?.let { productBasedCollectionRestrictedCategoryFetcher.getCategoryRestrictedTaxonomyTypeTokens(brandToken, it) }
            ?: setOf()

        val excludeTaxonomyTypeTokens = (restrictedAlcoholTaxonomyTypes + restrictedCategoryTaxonomyTypes).map { it.id }
            .ifEmpty { listOf("") } // avoids breaking the NOT IN clause in the query

        return transactor.callReplicaReadOnly { session ->
            val productCollectionIds = backendDatabase.productBasedCollectionQueries.listProductBasedCollections(
                brandToken = brandToken.id,
                type = COLLECTION.toString(),
                states = states.map { it.toString() },
                sortBy = ProductBasedCollectionSortBy.CUSTOM_ORDER.toString(),
                pageSize = pageSize.toLong(),
                offset = ((page - 1) * pageSize).toLong(),
                nonEmptyCollectionsOnly = nonEmptyCollectionsOnly,
                canViewPreorderProducts = canViewPreorderProducts,
                excludeTaxonomyTypeTokens = excludeTaxonomyTypeTokens,
                retailerCountry = retailerAddress?.country,
                retailerState = retailerAddress?.stateOrProvince?.name,
                query = null,
            ).executeAsList().map { result ->
                @Suppress("UseIdCastAs") // False positive: result.id is Long, not Id<*>, must use toId()
                result.id.toId<DbProductBasedCollection>()
            }

            val totalProductCollection = backendDatabase.productBasedCollectionQueries.countProductBasedCollections(
                brandToken = brandToken.id,
                type = COLLECTION.toString(),
                states = states.map { it.toString() },
                nonEmptyCollectionsOnly = nonEmptyCollectionsOnly,
                canViewPreorderProducts = canViewPreorderProducts,
                excludeTaxonomyTypeTokens = excludeTaxonomyTypeTokens,
                retailerCountry = retailerAddress?.country,
                retailerState = retailerAddress?.stateOrProvince?.name,
                query = null,
            ).executeAsList()

            val dbCollections = ProductBasedCollectionQueries.findByIdsOrdered(
                session = session,
                ids = productCollectionIds,
            )

            val itemCountsPerCollection = if (productCollectionIds.isEmpty()) {
                mapOf()
            } else {
                backendDatabase.productBasedCollectionQueries.countItemsPerCollection(
                    collectionIds = productCollectionIds.map { it.longValue() },
                    excludeTaxonomyTypeTokens = excludeTaxonomyTypeTokens,
                    retailerCountry = retailerAddress?.country,
                    retailerState = retailerAddress?.stateOrProvince?.name,
                    canViewPreorderProducts = canViewPreorderProducts,
                ).executeAsList().associate { it.collection_id to it.item_count }
            }

            val results = dbCollections.map { dbProductBasedCollection ->
                val localizedData = wireAdapter.getDataForLocale(dbProductBasedCollection)

                ProductBasedCollectionForCRUDService(
                    token = dbProductBasedCollection.token,
                    totalItems = itemCountsPerCollection[dbProductBasedCollection.id.longValue()] ?: 0L,
                    state = dbProductBasedCollection.state,
                    name = localizedData?.nameTranslation?.text ?: dbProductBasedCollection.name,
                    image = dbProductBasedCollection.image?.toWire(),
                    brandToken = dbProductBasedCollection.brand.token,
                    createdAt = dbProductBasedCollection.createdAt.millis,
                    updatedAt = dbProductBasedCollection.updatedAt.millis,
                    productBasedCollectionPromos = dbProductBasedCollection.promos.map { wireAdapter.toWire(it) },
                    description = localizedData?.descriptionTranslation?.text ?: dbProductBasedCollection.description,
                )
            }

            QueryResultWithTotalCountGroupedByState(
                results = results,
                totalCount = totalProductCollection.sumOf { it.COUNT },
                statesToCounts = totalProductCollection.associate { it.state to it.COUNT },
            )
        }
    }

    override fun getBrandProductBasedCollectionResponse(
        token: Token<PRODUCT_BASED_COLLECTION>,
        fetchItems: Boolean,
    ): BrandProductBasedCollectionResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        return transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                session,
                token,
                BRAND_PORTAL_COLLECTION_STATES,
            ) ?: throw notFound()

            val dbBrand = dbProductBasedCollection.brand
            val isEmployeeOrOwner = sessionData.isEmployee || sessionData.isUserOf(dbBrand.token)
            if (!isEmployeeOrOwner) {
                throw forbidden()
            }

            val dbProductBasedCollectionVideos = collectionVideos.getBrandProductBasedCollectionVideos(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
            )

            val productBasedCollection = collectionResponseRenderer.enrichProductBasedCollectionProductsForBrandResponse(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
                dbProductBasedCollectionVideos = dbProductBasedCollectionVideos,
                fetchItems = fetchItems,
            )

            val brandPromoCollection = BrandPromoCollectionQueries.singleOrNullByProductBasedCollection(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
            )
            return@callReplicaReadOnly BrandProductBasedCollectionResponse(
                productCollection = productBasedCollection,
                collectionPromo = brandPromoCollection?.toCollectionPromo(),
            )
        }
    }

    override fun searchProductBasedCollection(
        brandToken: Token<BRAND>,
        query: String,
        maxResults: Int,
    ): List<ProductBasedCollectionSearchResult> {
        return transactor.callReplicaReadOnly { session ->
            val statesInSortOrder = if (query.isBlank()) {
                RETAILER_COLLECTION_STATES
            } else {
                BRAND_PORTAL_COLLECTION_STATES
            }
            val collections = ProductBasedCollectionQueries.searchByCollectionName(
                session = session,
                brandToken = brandToken,
                query = query,
                maxResults = maxResults,
                statesInSortOrder = statesInSortOrder,
            )
            val pbcToBpc = BrandPromoCollectionQueries.findByProductBasedCollections(session, collections)
            collections.map { dbPbc ->
                ProductBasedCollectionSearchResult(
                    productBasedCollectionToken = dbPbc.token.id,
                    state = dbPbc.state,
                    name = dbPbc.name,
                    createdAt = dbPbc.createdAt.millis,
                    updatedAt = dbPbc.updatedAt.millis,
                    total_items = dbPbc.items.size.toLong(),
                    image = getPbcImage(session, dbPbc)?.let { wireAdapter.toWire(it) },
                    collectionPromoToken = pbcToBpc[dbPbc.token]?.id,
                )
            }
        }
    }

    override fun updateProductBasedCollection(productBasedCollection: ProductBasedCollection): ProductBasedCollection {
        val brandToken = requireRequestNotNull(
            productBasedCollection.brandToken?.toValidatedToken<BRAND>(),
        ) { "brandToken is required" }

        val collectionToken = requireRequestNotNull(
            productBasedCollection.token?.toValidatedToken<PRODUCT_BASED_COLLECTION>(),
        ) { "Token should be not null for updating a Product Based Collections" }

        val sessionData = sessionDataProvider.getOrThrow()
        val isEmployeeOrOwner = sessionData.isEmployee || sessionData.isUserOf(brandToken)
        if (!isEmployeeOrOwner) {
            throw forbidden()
        }

        productBasedCollectionValidator.validateUpdate(productBasedCollection)

        // "sent" line sheet cannot be updated
        val collection = productBasedCollectionLock.withLock(brandToken) {
            val promoUpdates = validatePromoUpdates(productBasedCollection)
            val imageOwnershipByToken = setOfNotNull(
                productBasedCollection.image?.token,
                productBasedCollection.bannerImage?.token,
            ).associateWith { imageToken ->
                imageOwnershipChecker.isImageOwnedByBrand(imageToken.toToken<IMAGE>(), brandToken)
            }

            transactor.callPrimary { session ->
                productBasedCollectionValidator.validateUpdateInSession(session, productBasedCollection)

                // Product Based Collection is valid
                val dbProductBasedCollection = updateExistingProductBasedCollection(
                    session = session,
                    productBasedCollection = productBasedCollection,
                    imageOwnershipByToken = imageOwnershipByToken,
                )

                collectionVideos.replaceProductBasedCollectionVideos(
                    session = session,
                    dbProductBasedCollection = dbProductBasedCollection,
                    newProductBasedCollectionVideosList = productBasedCollection.productBasedCollectionVideos,
                )
            }

            if (promoUpdates != null) {
                updatePromosForCollection(brandToken, collectionToken, productBasedCollection, promoUpdates)
            }

            collectionResponseRenderer.fetchEnrichedCollectionFromDatabase(collectionToken)
        }

        jobPublisher.publish(RetailerBrandInsightNewProductBasedCollectionJob(collection.token!!.toToken()))
        return collection
    }

    override fun deleteProductBasedCollection(token: Token<PRODUCT_BASED_COLLECTION>) {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = transactor.callPrimary { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                session,
                token,
                BRAND_PORTAL_COLLECTION_STATES,
            ) ?: throw notFound()

            val dbBrand = dbProductBasedCollection.brand
            val brandToken = dbBrand.token
            val isEmployeeOrOwner = sessionData.isEmployee || sessionData.isUserOf(brandToken)
            if (!isEmployeeOrOwner) {
                throw forbidden()
            }
            if (dbProductBasedCollection.type == LINE_SHEET) {
                throw forbidden("Line Sheets are not supported.")
            }

            productBasedCollectionPromoService.deactivateProductBasedCollectionPromos(session, dbProductBasedCollection)

            delete(session, dbProductBasedCollection)
            collectionVideos.replaceProductBasedCollectionVideos(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
                newProductBasedCollectionVideosList = listOf(),
            )
            brandToken
        }
        jobPublisher.publish(RetailerBrandInsightNewProductBasedCollectionJob(token))
    }

    override fun updateOrderings(request: ProductBasedCollectionOrderingRequest) {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.brandToken ?: throw unauthorized()
        val state = request.state ?: throw badRequest("state is required")

        transactor.callPrimary { session ->
            reorderProductBasedCollections(
                session = session,
                brandToken = brandToken,
                state = state,
                orderingsByToken = request.orderingsByToken,
            )
        }
    }

    override fun uploadVideo(fileName: String, fileSize: Long): UploadProductBasedCollectionVideoResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.getBrandTokenOrThrowUnauthorized()
        val uploadingUserToken = sessionData.userToken
        requireAuth(uploadingUserToken != null)

        videoCRUDService.checkFileSize(fileSize)
        videoCRUDService.checkFileName(fileName)

        val productBasedCollectionVideo = transactor.callPrimary { session ->
            val dbBrand = BrandQueries.referenceByIdFromToken(session, brandToken)
            val dbUploadingUser = UserReferenceQueries.findByTokenForId(session, uploadingUserToken!!)

            val dbProductBasedCollectionVideo = dbProductBasedCollectionVideoFactory.createAsLoading(
                session = session,
                dbVideoLoadingUser = dbUploadingUser,
                dbBrand = dbBrand,
            )
            wireAdapter.toWire(dbProductBasedCollectionVideo)
        }

        val videoToken = productBasedCollectionVideo.video!!.token!!.toToken<VIDEO>()
        videoCRUDService.setOriginalFileName(videoToken, fileName)

        val signedUploadUrl = videoUploader.getSignedUploadUrl(videoToken, fileName)

        return UploadProductBasedCollectionVideoResponse(
            productBasedCollectionVideo = productBasedCollectionVideo,
            signedUploadUrl = signedUploadUrl.toString(),
        )
    }

    override fun deleteProductBasedCollection(session: WriteSession, productCollection: DbBackendProductCollection) {
        if (ProductBasedCollectionQueries.isProductCollectionMigrated(session, productCollection.id)) {
            val productBasedCollection =
                ProductBasedCollectionQueries.getMigratedProductBasedCollection(session, productCollection.id)
            if (productBasedCollection != null) {
                delete(session, productBasedCollection)
            }
        }
    }

    override fun getBrandPublishedProductBasedCollectionMetadata(
        brandToken: Token<BRAND>,
        page: Int?,
        pageSize: Int?,
    ): ProductCollectionMetadataResponse {
        val (effectivePage, effectivePageSize) = realRetailerProductBasedCollectionReadService.getEffectivePageData(
            page = page,
            pageSize = pageSize,
        )

        val isEmployeeOrOwner = sessionDataProvider.getOrThrow().isEmployeeOrUserOf(brandToken)
        val result = getProductBasedCollectionListOptimizedPaginated(
            brandToken = brandToken,
            states = listOf(PUBLISHED),
            nonEmptyCollectionsOnly = !isEmployeeOrOwner,
            page = effectivePage,
            pageSize = effectivePageSize,
        )

        val statesToCounts = result.statesToCounts

        val paginationData = PaginationData(
            pageNumber = effectivePage.toLong(),
            pageSize = effectivePageSize.toLong(),
            pageCount = Page.calculatePageCount(result.totalCount, effectivePageSize.toLong()),
            totalResults = result.totalCount,
        )
        val productBasedCollections = result.results

        val collectionPromos = transactor.callReplicaReadOnly { session ->
            BrandPromoCollectionQueries.getBpcsByPbcTokens(
                session = session,
                pbcTokens = productBasedCollections.map { it.token },
                viewableStates = if (isEmployeeOrOwner) listOf(ACTIVE, PENDING) else listOf(ACTIVE),
            ).mapValues { (_, dbBrandPromoCollection) ->
                Pair(
                    wireAdapter.toWire(dbBrandPromoCollection),
                    dbBrandPromoCollection.toCollectionPromo(),
                )
            }
        }

        val retailerToken = sessionDataProvider.getOrThrow().retailerToken

        val filteredCollectionPromos = if (retailerToken != null) {
            val retailer = transactor.callReplicaReadOnly { session ->
                wireAdapter.toWire(RetailerQueries.findByToken(session, retailerToken))
            }

            val brandPromoCollections = brandPromoCollectionFilteringService.filterEligibleBrandPromoCollectionsForRetailer(
                retailer = retailer.toBrandPromoCollectionFilteringServiceRetailer(),
                brandPromoCollections = collectionPromos.values.asSequence().map { it.first }.toList(),
            )[brandToken] ?: setOf()

            collectionPromos.filterValues { it.first in brandPromoCollections }
        } else {
            collectionPromos
        }

        val showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)

        val productBasedCollectionsResult =
            tracer.trace("getBrandProductCollectionMetadata::filterProductBasedCollectionsTopLevel") { span ->
                span.setTag("productBasedCollectionCount", productBasedCollections.size)
                productBasedCollections.map { productBasedCollection ->
                    toProductBasedCollectionMetadataOptimized(
                        productBasedCollection = productBasedCollection,
                        collectionPromo = filteredCollectionPromos[productBasedCollection.token]?.second,
                        showVerticalImagery = showVerticalImagery,
                    )
                }
            }

        // Note: The trace name doesn't match the current method name because it's been renamed since the original
        // implementation. But the underlying operation has not changed, so we should continue to track this metric.
        return ProductCollectionMetadataResponse(
            productBasedCollections = productBasedCollectionsResult,
            paginationData = paginationData,
            statesToCounts = statesToCounts,
        )
    }

    override fun getBrandProductBasedCollectionMetadata(
        type: ProductBasedCollectionType,
        brandToken: Token<BRAND>,
        state: ProductBasedCollectionState?,
        page: Int?,
        pageSize: Int?,
        throwIfNoUserSession: Boolean,
        sortBy: ProductBasedCollectionSortBy?,
        query: String?,
    ): ProductBasedCollectionMetadataResponse {
        when (type) {
            COLLECTION -> {
                // All brands are eligible for COLLECTION
            }

            LINE_SHEET, PRODUCT_BASED_COLLECTION_TYPE_UNKNOWN -> error("Invalid ProductBasedCollectionType: $type")
        }

        val isEmployeeOrOwner = if (throwIfNoUserSession) {
            sessionDataProvider.getOrThrow().isEmployeeOrUserOf(brandToken)
        } else {
            sessionDataProvider.get()?.isEmployeeOrUserOf(brandToken) ?: false
        }
        val (effectivePage, effectivePageSize) = realRetailerProductBasedCollectionReadService.getEffectivePageData(
            page = page,
            pageSize = pageSize,
        )

        val states = if (state != null && state in BRAND_PORTAL_COLLECTION_STATES) {
            listOf(state)
        } else {
            BRAND_PORTAL_COLLECTION_STATES
        }

        return getProductBasedCollectionMetadataResponse(
            type = type,
            brandToken = brandToken,
            isEmployeeOrOwner = isEmployeeOrOwner,
            states = states,
            page = effectivePage,
            pageSize = effectivePageSize,
            throwIfNoUserSession = throwIfNoUserSession,
            sortBy = sortBy,
            query = query,
        )
    }

    override fun getBrandProductBasedCollectionItemsResponse(
        token: Token<PRODUCT_BASED_COLLECTION>,
        brandToken: Token<BRAND>,
        page: Int?,
        pageSize: Int?,
        offset: Int?,
    ): BrandProductBasedCollectionItemsResponse {
        return transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(
                session = session,
                token = token,
            )

            requireAuth(dbProductBasedCollection.brand.token == brandToken)

            getProductBasedCollectionItemsPaginated(
                session = session,
                token = token,
                page = page,
                pageSize = pageSize,
                offset = offset,
            )
        }
    }

    override fun updateBrandProductBasedCollectionItems(
        token: Token<PRODUCT_BASED_COLLECTION>,
        brandToken: Token<BRAND>,
        updateRequest: UpdateProductBasedCollectionItemRequest,
        page: Int?,
        pageSize: Int?,
    ): BrandProductBasedCollectionItemsResponse {
        val result = productBasedCollectionLock.acquireLockAndRun(
            brandToken = brandToken,
            giveUpTimeMillis = ITEMS_UPDATE_LOCK_GIVE_UP_MILLIS,
        ) {
            transactor.callPrimary { session ->
                val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(
                    session = session,
                    token = token,
                )

                val outcome = productBasedCollectionValidator.validateItemsUpdate(
                    session = session,
                    brandToken = brandToken,
                    dbProductBasedCollection = dbProductBasedCollection,
                    updateRequest = updateRequest,
                )

                when (outcome) {
                    ItemsUpdateOutcome.PROCEED -> applyItemsUpdate(
                        session = session,
                        dbProductBasedCollection = dbProductBasedCollection,
                        updateRequest = updateRequest,
                    )

                    ItemsUpdateOutcome.ALREADY_APPLIED -> logger.warn(
                        "Ignoring items update for collection $token, it was already applied by an identical request",
                    )

                    ItemsUpdateOutcome.NO_OP -> Unit
                }

                ItemsUpdateResult(
                    response = getProductBasedCollectionItemsPaginated(
                        session = session,
                        token = token,
                        page = page,
                        pageSize = pageSize,
                    ),
                    itemsChanged = outcome == ItemsUpdateOutcome.PROCEED,
                )
            }
        }

        if (result.itemsChanged) {
            jobPublisher.publish(RetailerBrandInsightNewProductBasedCollectionJob(token))
        }
        return result.response
    }

    private fun applyItemsUpdate(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
        updateRequest: UpdateProductBasedCollectionItemRequest,
    ) {
        var shouldUpdateOrdering = false
        if (updateRequest.deletedItems.isNotEmpty()) {
            val dbItems = ProductBasedCollectionItemQueries.findByTokens(
                session = session,
                tokens = updateRequest.deletedItems.mapNotNull { it.token?.toToken() },
            ).toMutableList()

            deleteItems(
                session = session,
                items = dbItems,
                dbProductBasedCollection = dbProductBasedCollection,
            )

            shouldUpdateOrdering = true
        }

        if (updateRequest.createdItems.isNotEmpty()) {
            val dbProductsToOptions = collectionPersistence.extractDbProductsToTokens(
                session = session,
                brandToken = dbProductBasedCollection.brand.token,
                productBasedCollectionItems = updateRequest.createdItems,
            )

            for ((index, newItem) in dbProductsToOptions.withIndex()) {
                val createdItem = collectionPersistence.createProductBasedCollectionItem(
                    session = session,
                    dbProductBasedCollection = dbProductBasedCollection,
                    dbProduct = newItem.first,
                    optionTokens = newItem.second,
                    itemIndex = index - dbProductsToOptions.size, // negative index for new items
                )

                // when we already fetched the items by accessing the items property, we will update the items collection
                // object since the reset ordering function does not re-fetch the items
                if (shouldUpdateOrdering) {
                    dbProductBasedCollection.addItemAt(index, createdItem)
                }
            }

            shouldUpdateOrdering = true
        }

        if (shouldUpdateOrdering) {
            resetProductBasedCollectionItemsOrdering(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
            )
        }
    }

    override fun updateBrandProductBasedCollectionItemsOrdering(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        request: UpdateProductBasedCollectionItemOrderingRequest,
    ) {
        val orderingsByToken = request.orderingsByToken
        if (orderingsByToken.isEmpty()) {
            return
        }

        val (orderingStart, orderingEnd) = orderingsByToken.toProductBasedCollectionOrdering()
            .validateAndGetRange { itemToken ->
                requireRequest(itemToken.isValidTokenOf(TokenType.PRODUCT_BASED_COLLECTION_ITEM)) {
                    "token must be a valid product-based collection item token"
                }
            }

        transactor.callPrimary { session ->
            val dbProductBasedCollectionItemsSlice =
                ProductBasedCollectionItemQueries.findBrandCollectionItemsByOrderingRange(
                    session = session,
                    collectionToken = collectionToken,
                    orderingStart = orderingStart,
                    orderingEnd = orderingEnd,
                ).associateBy { it.token.id }

            val newOrderDbProductBasedCollectionItems =
                Array<DbProductBasedCollectionItem?>(dbProductBasedCollectionItemsSlice.size) { null }

            // if there is a gap in the ordering range, prune the orderings using the old orderings way
            if (dbProductBasedCollectionItemsSlice.size != orderingEnd - orderingStart + 1) {
                val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(
                    session = session,
                    token = collectionToken,
                )

                resetProductBasedCollectionItemsOrdering(
                    session = session,
                    dbProductBasedCollection = dbProductBasedCollection,
                ) { dbItems ->
                    val lastIndex = dbItems.lastIndex
                    val validRange = 0..dbItems.lastIndex
                    for ((_, orderingIndexes) in orderingsByToken) {
                        val oldIndex = orderingIndexes.oldIndex!!
                        val newIndex = orderingIndexes.newIndex!!
                        requireRequest(newIndex in validRange && oldIndex in validRange) {
                            "index must be within [0, $lastIndex], items in this collection likely changed."
                        }
                        Collections.swap(dbItems, oldIndex, newIndex)
                    }

                    dbItems
                }

                return@callPrimary
            }

            // prefill the newOrderDbProductBasedCollectionItems with the orderingsByToken
            for ((token, orderingIndexes) in orderingsByToken) {
                val normalizedIndex = orderingIndexes.newIndex!! - orderingStart
                newOrderDbProductBasedCollectionItems[normalizedIndex] = dbProductBasedCollectionItemsSlice[token]
            }

            val filteredDbProductBasedCollectionItems = dbProductBasedCollectionItemsSlice.values.filter {
                it.token.id !in orderingsByToken.keys
            }

            var currentIndex = 0

            // fill the rest of the newOrderDbProductBasedCollectionItems with the filteredDbProductBasedCollectionItems
            // save the new ordering
            for ((index, dbProductBasedCollectionItem) in newOrderDbProductBasedCollectionItems.withIndex()) {
                var updatingDbProductBasedCollectionItem = dbProductBasedCollectionItem
                if (updatingDbProductBasedCollectionItem == null) {
                    updatingDbProductBasedCollectionItem = filteredDbProductBasedCollectionItems[currentIndex++]
                }

                updatingDbProductBasedCollectionItem.ordering = index + orderingStart
                session.update(updatingDbProductBasedCollectionItem)
            }
        }
    }

    private fun validatePromoUpdates(productBasedCollection: ProductBasedCollection): PromoUpdates? {
        requireRequest(productBasedCollection.productBasedCollectionPromos.size <= 1) {
            "For a new collection, productBasedCollectionPromos field cannot have more than 1 item, but can be empty."
        }

        if (!productBasedCollection.hasPromos()) return null

        return productBasedCollectionPromoService.validatePromoUpdateAndExtractNewVsUpdated(
            currentProductBasedCollection = productBasedCollection,
            newStatePromos = productBasedCollection.productBasedCollectionPromos,
        )
    }

    private fun updatePromosForCollection(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        productBasedCollection: ProductBasedCollection,
        promoUpdates: PromoUpdates,
    ) {
        val newPromos = promoUpdates.newPromos
        val existingPromos = promoUpdates.existingPromos

        val displayProductsByIdentifier = buildMap<PromoUpdateIdentifier, Token<PRODUCT>> {
            // Promotions can be either created or updated or both.
            if (newPromos.isNotEmpty()) {
                val promoToCreate = newPromos.single()

                put(
                    key = PromoUpdateIdentifier.fromPromo(promoToCreate),
                    value = createProductForPromo(brandToken, collectionToken, promoToCreate),
                )
            }

            if (existingPromos.isNotEmpty()) {
                val promoToUpdate = existingPromos.single()

                put(
                    key = PromoUpdateIdentifier.fromPromo(promoToUpdate),
                    value = updateProductForPromo(brandToken, collectionToken, promoToUpdate),
                )
            }
        }

        // Then update the promos + display product
        transactor.callPrimary { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(session, collectionToken)

            productBasedCollectionPromoService.updateProductBasedCollectionPromos(
                session = session,
                newStatePromos = productBasedCollection.productBasedCollectionPromos,
                dbProductBasedCollection = dbProductBasedCollection,
                displayProductsByIdentifier = displayProductsByIdentifier,
            )
        }
    }

    private fun createProductForPromo(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        promoToCreate: ProductBasedCollectionPromo,
    ): Token<PRODUCT> {
        val manager = productBasedCollectionPromoManagerProvider.getForType(promoToCreate.type)

        // if we have promos to create, we create a product first (requires RPC)
        val validatedDisplayProductMetadata = manager.getValidatedDisplayProductMetadata(
            brandToken = brandToken,
            displayProductMetadata = promoToCreate.displayProductMetadata!!,
        )

        val displayProductToken = displayProductManager.create(
            createData = validatedDisplayProductMetadataDisplayConverter.convert(
                brandToken = brandToken,
                collectionToken = collectionToken,
                displayProductToCreate = validatedDisplayProductMetadata,
            ),
        )

        return displayProductToken
    }

    private fun updateProductForPromo(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        promoToUpdate: ProductBasedCollectionPromo,
    ): Token<PRODUCT> {
        val displayProductToken = displayProductManager.getDisplayProductTokenForCollection(brandToken, collectionToken)
            ?: createProductForPromo(brandToken, collectionToken, promoToUpdate)

        val manager = productBasedCollectionPromoManagerProvider.getForType(promoToUpdate.type)

        val validatedDisplayProductMetadata = manager.getValidatedDisplayProductMetadata(
            brandToken = brandToken,
            displayProductMetadata = promoToUpdate.displayProductMetadata!!,
        )

        displayProductManager.update(
            productToken = displayProductToken,
            newUpdatedData = validatedDisplayProductMetadataDisplayConverter.convert(
                brandToken = brandToken,
                collectionToken = collectionToken,
                displayProductToCreate = validatedDisplayProductMetadata,
            ),
        )

        return displayProductToken
    }

    private fun resetProductBasedCollectionItemsOrdering(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
        itemsMutator: ((List<DbProductBasedCollectionItem>) -> List<DbProductBasedCollectionItem>) = { it },
    ) {
        val dbItems = itemsMutator(dbProductBasedCollection.getActiveItems().sortedBy { it.ordering })
        for ((index, item) in dbItems.withIndex()) {
            item.ordering = index
            session.update(item)
        }

        session.update(dbProductBasedCollection)

        // publish the event for the collection update since the items have been updated
        eventPublisher.publish(dbProductBasedCollection.getEvent(wireAdapter))
    }

    private fun getProductBasedCollectionItemsPaginated(
        session: ReadSession,
        token: Token<PRODUCT_BASED_COLLECTION>,
        page: Int?,
        pageSize: Int?,
        offset: Int? = null,
    ): BrandProductBasedCollectionItemsResponse {
        val defaultItemsPageSize = settings.get(PRODUCT_BASED_COLLECTION_ITEMS_DEFAULT_PAGE_SIZE)
        val (effectivePage, effectivePageSize, effectiveOffset) = realRetailerProductBasedCollectionReadService
            .getEffectivePageData(
                page = page,
                pageSize = pageSize,
                offset = offset,
                defaultPageSize = defaultItemsPageSize,
            )

        val itemsResult = ProductBasedCollectionQueries.getActiveProductBasedCollectionItems(
            session = session,
            productBasedCollectionToken = token,
            pageNumber = effectivePage,
            pageSize = effectivePageSize,
            skip = effectiveOffset,
        )

        return BrandProductBasedCollectionItemsResponse(
            items = collectionResponseRenderer.enrichProductBasedCollectionProductsItemsForBrandResponse(
                session = session,
                dbProductBasedCollectionItems = itemsResult.results,
            ),
            paginationData = PaginationData(
                pageNumber = effectivePage.toLong(),
                pageSize = effectivePageSize.toLong(),
                pageCount = Page.calculatePageCount(itemsResult.totalCount, effectivePageSize.toLong()),
                totalResults = itemsResult.totalCount,
            ),
        )
    }

    private fun reorderProductBasedCollections(
        session: WriteSession,
        brandToken: Token<BRAND>,
        state: ProductBasedCollectionState,
        orderingsByToken: Map<String, ProductBasedCollectionOrdering>,
    ) {
        if (orderingsByToken.isEmpty()) {
            return
        }

        val (orderingStart, orderingEnd) = orderingsByToken.validateAndGetRange { token ->
            requireRequest(token.isValidTokenOf(PRODUCT_BASED_COLLECTION)) {
                "token must be a valid product-based collection token"
            }
        }

        val dbProductBasedCollectionSlice = ProductBasedCollectionQueries.findByBrandAndStateAndOrderingRange(
            session = session,
            brandToken = brandToken,
            state = state,
            orderingStart = orderingStart,
            orderingEnd = orderingEnd,
        ).associateBy { it.token.id }

        // if there is a gap in the ordering range, prune the orderings using the old orderings way
        if (dbProductBasedCollectionSlice.size != orderingEnd - orderingStart + 1) {
            collectionPersistence.resetProductBasedCollectionOrderings(
                session = session,
                brandToken = brandToken,
                state = state,
            )

            return
        }

        val newOrderDbProductBasedCollection = Array<DbProductBasedCollection?>(dbProductBasedCollectionSlice.size) { null }

        // prefill the newOrderDbProductBasedCollection with the orderingsByToken
        for ((token, orderingIndexes) in orderingsByToken) {
            val normalizedIndex = orderingIndexes.newIndex!! - orderingStart
            newOrderDbProductBasedCollection[normalizedIndex] = dbProductBasedCollectionSlice[token]
        }

        val filteredDbProductBasedCollection = dbProductBasedCollectionSlice.values.filter {
            it.token.id !in orderingsByToken.keys
        }

        var currentIndex = 0

        // fill the rest of the newOrderDbProductBasedCollection with the filteredDbProductBasedCollection
        // save the new ordering
        for ((index, dbProductBasedCollection) in newOrderDbProductBasedCollection.withIndex()) {
            var updatingDbProductBasedCollection = dbProductBasedCollection
            if (updatingDbProductBasedCollection == null) {
                updatingDbProductBasedCollection = filteredDbProductBasedCollection[currentIndex++]
            }

            updatingDbProductBasedCollection.ordering = index + orderingStart
            session.update(updatingDbProductBasedCollection)
        }
    }

    private fun getPbcImage(session: ReadSession, dbPbc: DbProductBasedCollection): DbImage? {
        val dbProduct = dbPbc.promos.firstOrNull()?.freeDisplayProduct?.productToken?.let {
            // use `OrNull` to avoid throwing an exception if the product is not replicated.
            ProductQueries.findByTokenOrNull(session, it)
        }

        val displayImage = dbProduct?.getBestImage()
        val featuredImage = dbPbc.image
        return displayImage ?: featuredImage
    }

    private fun getProductBasedCollectionMetadataResponse(
        type: ProductBasedCollectionType,
        brandToken: Token<BRAND>,
        isEmployeeOrOwner: Boolean,
        states: List<ProductBasedCollectionState>,
        page: Int,
        pageSize: Int,
        throwIfNoUserSession: Boolean,
        sortBy: ProductBasedCollectionSortBy?,
        query: String?,
    ): ProductBasedCollectionMetadataResponse {
        val result = getProductBasedCollectionListPaginated(
            type = type,
            brandToken = brandToken,
            states = states,
            nonEmptyCollectionsOnly = !isEmployeeOrOwner,
            page = page,
            pageSize = pageSize,
            throwIfNoUserSession = throwIfNoUserSession,
            sortBy = sortBy,
            query = query,
        )
        val paginationData = PaginationData(
            pageNumber = page.toLong(),
            pageSize = pageSize.toLong(),
            pageCount = Page.calculatePageCount(result.totalCount, pageSize.toLong()),
            totalResults = result.totalCount,
        )
        val statesToCounts = result.statesToCounts
        val productBasedCollections = result.results

        val collectionPromos = transactor.callReplicaReadOnly { session ->
            BrandPromoCollectionQueries.getBpcsByPbcTokens(
                session = session,
                pbcTokens = productBasedCollections.map { it.productBasedCollection.token!!.toToken() },
                viewableStates = if (isEmployeeOrOwner) listOf(ACTIVE, PENDING) else listOf(ACTIVE),
            ).mapValues { (_, dbBrandPromoCollection) -> dbBrandPromoCollection.toCollectionPromo() }
        }

        val showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)

        val productBasedCollectionsResult =
            tracer.trace("getBrandProductCollectionMetadata::filterProductBasedCollectionsTopLevel") { span ->
                span.setTag("productBasedCollectionCount", productBasedCollections.size)
                productBasedCollections.map { collection ->
                    toProductBasedCollectionMetadata(
                        productBasedCollectionWithItemCount = collection,
                        collectionPromo = collectionPromos[collection.productBasedCollection.token!!.toToken()],
                        showVerticalImagery = showVerticalImagery,
                    )
                }
            }

        // Note: The trace name doesn't match the current method name because it's been renamed since the original
        // implementation. But the underlying operation has not changed, so we should continue to track this metric.
        return ProductBasedCollectionMetadataResponse(
            productBasedCollections = productBasedCollectionsResult,
            paginationData = paginationData,
            statesToCounts = statesToCounts,
        )
    }

    private fun toProductBasedCollectionMetadata(
        productBasedCollectionWithItemCount: ProductBasedCollectionWithItemCount,
        collectionPromo: CollectionPromo?,
        showVerticalImagery: Boolean,
    ): ProductBasedCollectionMetadata {
        val productBasedCollection = productBasedCollectionWithItemCount.productBasedCollection
        val totalItems = productBasedCollectionWithItemCount.totalItems
        val activeFreeDisplay = retailerProductBasedCollectionTileService.getRetailerProductBasedCollectionPromo(
            collectionToken = productBasedCollection.token!!.toToken(),
            brandToken = productBasedCollection.brandToken!!.toToken(),
            collectionPromos = productBasedCollection.productBasedCollectionPromos,
        )
        return ProductBasedCollectionMetadata(
            productBasedCollectionToken = productBasedCollection.token.toString(),
            state = productBasedCollection.state,
            name = productBasedCollection.name,
            image = getPbcImage(
                productBasedCollectionImage = productBasedCollection.image,
                activeDisplayPromo = activeFreeDisplay,
            ),
            totalItems = totalItems,
            brandToken = productBasedCollection.brandToken,
            hoverText = stringTranslator.get("product_based_collections.tile.cta_text"),
            createdAt = productBasedCollection.createdAt,
            updatedAt = productBasedCollection.updatedAt,
            customers = productBasedCollection.customers,
            activePromo = activeFreeDisplay,
            activeDisplayPromo = activeFreeDisplay,
            collectionPromo = collectionPromo,
            showVerticalImagery = showVerticalImagery,
            description = productBasedCollection.description,
        )
    }

    private fun toProductBasedCollectionMetadataOptimized(
        productBasedCollection: ProductBasedCollectionForCRUDService,
        collectionPromo: CollectionPromo?,
        showVerticalImagery: Boolean,
    ): ProductBasedCollectionMetadata {
        val activeFreeDisplay = retailerProductBasedCollectionTileService.getRetailerProductBasedCollectionPromo(
            collectionToken = productBasedCollection.token,
            brandToken = productBasedCollection.brandToken,
            collectionPromos = productBasedCollection.productBasedCollectionPromos,
        )
        return ProductBasedCollectionMetadata(
            productBasedCollectionToken = productBasedCollection.token.toString(),
            state = productBasedCollection.state,
            name = productBasedCollection.name,
            image = getPbcImage(
                productBasedCollectionImage = productBasedCollection.image,
                activeDisplayPromo = activeFreeDisplay,
            ),
            totalItems = productBasedCollection.totalItems,
            brandToken = productBasedCollection.brandToken.id,
            hoverText = stringTranslator.get("product_based_collections.tile.cta_text"),
            createdAt = productBasedCollection.createdAt,
            updatedAt = productBasedCollection.updatedAt,
            activePromo = activeFreeDisplay,
            activeDisplayPromo = activeFreeDisplay,
            collectionPromo = collectionPromo,
            showVerticalImagery = showVerticalImagery,
            description = productBasedCollection.description,
        )
    }

    private fun updateNameAndDescriptionIfChanged(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
        newName: String?,
        newDescription: String?,
        localeKey: LocaleKey,
    ) {
        if (newName != dbProductBasedCollection.name && newName != null) {
            dbProductBasedCollection.setName(
                session = session,
                newName = newName,
                localeKey = localeKey,
            )
        }
        if (newDescription != dbProductBasedCollection.description && newDescription != null) {
            dbProductBasedCollection.setDescription(
                session = session,
                newDescription = newDescription,
                localeKey = localeKey,
            )
        }
    }

    private fun delete(
        session: WriteSession,
        productBasedCollection: DbProductBasedCollection,
    ) {
        deleteItems(session, productBasedCollection.items, productBasedCollection)
        deleteCustomers(session, productBasedCollection.customers)
        productBasedCollection.state = ProductBasedCollectionState.DELETED
        session.update(productBasedCollection)

        cancelActiveCollectionPromo(session, productBasedCollection)
    }

    private fun cancelActiveCollectionPromo(
        session: WriteSession,
        productBasedCollection: DbProductBasedCollection,
    ) {
        val bpc = BrandPromoCollectionQueries.singleOrNullByProductBasedCollection(
            session = session,
            dbProductBasedCollection = productBasedCollection,
        )

        if (bpc != null) {
            brandPromoEditHistory.recordingEdits(session, bpc.token) {
                bpc.setState(session, BrandPromoCollection.State.CANCELED)
                bpc.endAt = clock.currentDateTime()
                session.update(bpc)
            }
            logger.info(
                "Collection-specific promo ${bpc.token} cancelled" +
                    " due to state transition for PBC ${productBasedCollection.token}",
            )
        }
    }

    private fun updateExistingProductBasedCollection(
        session: WriteSession,
        productBasedCollection: ProductBasedCollection,
        imageOwnershipByToken: Map<String, Boolean>,
    ): DbProductBasedCollection {
        val brandToken = productBasedCollection.brandToken ?: throw badRequest("Brand token is mandatory")
        val dbBrand = BrandQueries.referenceByIdFromToken(session, brandToken.toToken())

        val token = productBasedCollection.token ?: throw badRequest("Token is required when editing")
        val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(session, token)
        if (dbProductBasedCollection.brand.token != brandToken.toToken<BRAND>()) {
            throw forbidden()
        }

        val dbImage = if (productBasedCollection.image?.token != dbProductBasedCollection.image?.token?.id) {
            validateImageOwnership(session, productBasedCollection.image?.token, imageOwnershipByToken)
        } else {
            dbProductBasedCollection.image
        }
        val dbBannerImage = if (productBasedCollection.bannerImage?.token != dbProductBasedCollection.bannerImage?.token?.id) {
            validateImageOwnership(session, productBasedCollection.bannerImage?.token, imageOwnershipByToken)
        } else {
            dbProductBasedCollection.bannerImage
        }

        val type = productBasedCollection.type ?: COLLECTION
        if (dbProductBasedCollection.type != type) {
            throw badRequest("Cannot change type of a product-based-collection")
        }

        if (dbProductBasedCollection.type == LINE_SHEET && dbProductBasedCollection.isSent) {
            throw forbidden("Line sheet cannot be updated after being shared")
        }

        updateNameAndDescriptionIfChanged(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
            newName = productBasedCollection.name,
            newDescription = productBasedCollection.description,
            localeKey = dbProductBasedCollection.getOriginalLocaleKey() ?: LocaleKey.ENGLISH,
        )

        val newState = productBasedCollection.state ?: throw badRequest("State is mandatory")
        val oldState = dbProductBasedCollection.state
        val stateChanged = newState != oldState

        if (stateChanged) {
            val checkedTransition = ProductBasedCollectionStateMachine.checkTransition(dbProductBasedCollection, newState)
            when (val result = checkedTransition.result) {
                is Result.Invalid -> {
                    logger.warn("Invalid PBC State Transition: ${dbProductBasedCollection.state} -> $newState: ${result.error}")
                    throw badRequest("Invalid PBC State Transition")
                }

                else -> dbProductBasedCollection.state = newState
            }
        }

        dbProductBasedCollection.image = dbImage
        if (dbBannerImage != null) {
            dbProductBasedCollection.bannerImage = dbBannerImage
        }
        if (stateChanged) {
            collectionPersistence.updateOrderingsUponCreateOrUpdate(
                session = session,
                brandToken = dbBrand.token,
                state = newState,
                oldState = oldState,
                dbProductBasedCollection = dbProductBasedCollection,
            )
        }

        session.update(dbProductBasedCollection)
        if (stateChanged && dbProductBasedCollection.state != PUBLISHED) {
            cancelActiveCollectionPromo(session, dbProductBasedCollection)
        }

        return dbProductBasedCollection
    }

    private fun deleteItems(
        session: WriteSession,
        items: MutableList<DbProductBasedCollectionItem>,
        dbProductBasedCollection: DbProductBasedCollection,
    ) {
        ProductBasedCollectionQueries.deleteAllOptions(
            session = session,
            ids = items.flatMap { it.options }.map { it.id },
        )
        ProductBasedCollectionQueries.deleteAllItems(session, ids = items.map { it.id })
        for (item in items.toList()) {
            dbProductBasedCollection.items.remove(item)
        }
    }

    private fun deleteCustomers(session: WriteSession, customers: MutableList<DbProductBasedCollectionCustomer>) {
        ProductBasedCollectionQueries.deleteAllCustomers(
            session = session,
            ids = customers.map { it.id },
        )
        customers.clear()
    }

    private fun SessionData.getBrandTokenOrThrowUnauthorized(): Token<BRAND> {
        return brandToken
            ?: editingAsBrandToken
            ?: throw ApiException.unauthorized()
    }

    private fun Map<String, ProductBasedCollectionItemOrdering>.toProductBasedCollectionOrdering():
        Map<String, ProductBasedCollectionOrdering> {
        return mapValues { (_, ordering) ->
            ProductBasedCollectionOrdering(
                oldIndex = ordering.oldIndex,
                newIndex = ordering.newIndex,
            )
        }
    }

    private fun validateImageOwnership(
        session: ReadSession,
        imageToken: String?,
        imageOwnershipByToken: Map<String, Boolean>,
    ): DbImage? {
        imageToken ?: return null
        if (!imageOwnershipByToken.getValue(imageToken)) {
            throw forbidden("Image does not belong to this brand")
        }
        return ImageQueries.findByToken(session, imageToken)
    }

    private data class ProductBasedCollectionWithItemCount(
        val productBasedCollection: ProductBasedCollection,
        val totalItems: Long,
    )

    private data class QueryResultWithTotalCountGroupedByState<T>(
        val results: List<T>,
        val totalCount: Long,
        val statesToCounts: Map<String, Long>,
    )
}
