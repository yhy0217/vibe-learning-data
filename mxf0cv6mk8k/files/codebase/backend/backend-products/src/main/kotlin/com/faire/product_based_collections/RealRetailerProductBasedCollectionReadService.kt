package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.brand.promos.BrandPromoCollectionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.UserTranslateStringUtils
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_based_collections.BrandProductBasedCollectionVideos.Companion.MAX_AMOUNT_OF_VIDEOS_PER_COLLECTION
import com.faire.product_based_collections.RetailerProductBasedCollectionPaginator.DEFAULT_PAGE_SIZE
import com.faire.product_based_collections.RetailerProductBasedCollectionPaginator.toPaginationData
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.GetProductBasedCollectionPreviewsResponse
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState.ARCHIVED
import com.faire.proto.data.ProductBasedCollectionState.DRAFT
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.proto.data.ProductBasedCollectionVideo
import com.faire.proto.data.UserTranslatedString
import com.faire.video.product_based_collections.DbProductBasedCollectionVideo
import com.faire.video.product_based_collections.ProductBasedCollectionVideoQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealRetailerProductBasedCollectionReadService @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val collectionWireRenderer: ProductBasedCollectionWireRenderer,
    private val stringTranslator: StringTranslator,
    private val productBasedCollectionProductsAdapter: ProductBasedCollectionProductsAdapter,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getPublishedLeanProductBasedCollection(
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        maxProducts: Int,
    ): LeanProductBasedCollection? {
        val (collection, productTokens) = transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                session = session,
                token = productBasedCollectionToken,
                states = listOf(PUBLISHED),
            )

            dbProductBasedCollection?.let { productBasedCollection ->
                val wiredCollection = productBasedCollection.toWireWithoutItems(wireAdapter)
                val productTokens = ProductBasedCollectionQueries.getProductsByCollectionToken(
                    session = session,
                    token = productBasedCollection.token,
                    maxResults = maxProducts,
                )
                wiredCollection to productTokens
            }
        } ?: return null
        val collectionName = collection.name ?: return null

        return LeanProductBasedCollection(
            token = collection.token!!.toToken(),
            name = collectionName,
            unfilteredProductTokens = productTokens,
        )
    }

    fun getFirstPublishedLeanProductBasedCollectionForProduct(
        productToken: Token<PRODUCT>,
        maxProducts: Int,
    ): LeanProductBasedCollection? {
        val (collection, productTokens) = transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.getFirstOrderedCollectionContainingProduct(
                session = session,
                productToken = productToken,
            )

            dbProductBasedCollection?.let { productBasedCollection ->
                val wiredCollection = productBasedCollection.toWireWithoutItems(wireAdapter)
                val productTokens = ProductBasedCollectionQueries.getProductsByCollectionToken(
                    session = session,
                    token = productBasedCollection.token,
                    maxResults = maxProducts,
                )

                wiredCollection to productTokens
            }
        } ?: return null
        val collectionName = collection.name ?: return null

        return LeanProductBasedCollection(
            token = collection.token!!.toToken(),
            name = collectionName,
            unfilteredProductTokens = productTokens,
        )
    }

    fun fetchCollectionPreviews(
        brandToken: Token<BRAND>,
        collectionTokens: List<Token<PRODUCT_BASED_COLLECTION>>,
    ): GetProductBasedCollectionPreviewsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val collectionPreviews = transactor.callReplicaReadOnly { session ->
            val dbCollections = ProductBasedCollectionQueries.findByTokensAndBrandTokenAndTypeAndStates(
                session = session,
                tokens = collectionTokens.toSet(),
                brandToken = brandToken,
                type = COLLECTION,
                states = COLLECTION_PREVIEW_STATES,
            )

            val collectionPreviewsByToken = dbCollections.associate { dbCollection ->
                val isVisible = dbCollection.brand.active || sessionData.isUserOf(dbCollection.brand.token)
                val preview = if (dbCollection.state == PUBLISHED && isVisible) {
                    val localizedCollection = dbCollection.toWireWithoutItems(wireAdapter)

                    val collectionPromos = dbCollection.promos.map { wireAdapter.toWire(it) }
                    val displayProductImage = collectionPromos.firstOrNull { it.isActive!! }?.displayProductMetadata?.image
                    val image = displayProductImage ?: localizedCollection.image

                    GetProductBasedCollectionPreviewsResponse.CollectionPreview(
                        token = localizedCollection.token!!,
                        brandToken = localizedCollection.brandToken!!,
                        name = localizedCollection.name,
                        description = localizedCollection.description,
                        image = image,
                        unavailable = false,
                    )
                } else {
                    GetProductBasedCollectionPreviewsResponse.CollectionPreview(
                        token = dbCollection.token.id,
                        brandToken = dbCollection.brand.token.id,
                        name = stringTranslator.get("product_based_collections.unavailable.name"),
                        description = stringTranslator.get("product_based_collections.unavailable.description"),
                        image = null,
                        unavailable = true,
                    )
                }
                dbCollection.token to preview
            }

            // Return previews in the same order as the input tokens
            collectionTokens.mapNotNull { token -> collectionPreviewsByToken[token] }
        }

        return GetProductBasedCollectionPreviewsResponse(collectionPreviews = collectionPreviews)
    }

    fun getEffectivePageData(
        page: Int?,
        pageSize: Int?,
        offset: Int? = null,
        defaultPageSize: Int = DEFAULT_PAGE_SIZE,
    ): PageData {
        return PageData(
            page = page?.takeIf { it > 0 } ?: 1,
            pageSize = pageSize?.takeIf { pageSize > 0 } ?: defaultPageSize,
            offset = offset?.takeIf { it > 0 } ?: 0,
        )
    }

    fun getRetailerProductBasedCollectionWithProductData(
        token: Token<PRODUCT_BASED_COLLECTION>,
        userSessionData: SessionData,
        userLocaleKey: LocaleKey?,
        paginationRequest: RetailerCollectionPaginationRequest?,
    ): RetailerProductBasedCollectionWithProductData {
        val isBrand = userSessionData.isBrand
        return transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                session = session,
                token = token,
                states = if (isBrand) BRAND_PORTAL_COLLECTION_STATES else RETAILER_COLLECTION_STATES,
            ) ?: throw notFound()

            val dbBrand = dbProductBasedCollection.brand
            val isEmployeeOrOwner = userSessionData.isEmployeeOrUserOf(dbBrand.token)
            assertValidProductBasedCollectionAccess(session, dbProductBasedCollection, isEmployeeOrOwner)

            getRetailerProductBasedCollectionWithProductData(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
                userLocaleKey = userLocaleKey,
                paginationRequest = paginationRequest,
            )
        }
    }

    private fun getRetailerProductBasedCollectionWithProductData(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
        userLocaleKey: LocaleKey?,
        paginationRequest: RetailerCollectionPaginationRequest?,
    ): RetailerProductBasedCollectionWithProductData {
        val dbProductBasedCollectionVideos = getRetailerProductBasedCollectionVideos(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
        )

        val productBasedCollection = collectionWireRenderer.wireProductBasedCollectionWithVideos(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
            dbProductBasedCollectionVideos = dbProductBasedCollectionVideos,
            fetchItems = false,
        )
        val userTranslatedDescription = getUserTranslatedDescription(
            originalDescription = dbProductBasedCollection.description,
            translatedDescription = productBasedCollection.description,
            userLocaleKey = userLocaleKey ?: LocaleKey.ENGLISH,
            originalLocaleKey = dbProductBasedCollection.getOriginalLocaleKey() ?: LocaleKey.ENGLISH,
        )

        val dbCollectionPromo = BrandPromoCollectionQueries.singleOrNullByProductBasedCollection(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
            states = listOf(BrandPromoCollection.State.ACTIVE),
        )

        val (products, paginationData) = loadRetailerCollectionProducts(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
            paginationRequest = paginationRequest,
        )

        return RetailerProductBasedCollectionWithProductData(
            productBasedCollection = productBasedCollection,
            products = products,
            userTranslatedDescription = userTranslatedDescription,
            brandPromoCollection = dbCollectionPromo?.let { wireAdapter.toWire(it) },
            paginationData = paginationData,
        )
    }

    private fun loadRetailerCollectionProducts(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
        paginationRequest: RetailerCollectionPaginationRequest?,
    ): Pair<List<Product>, PaginationData?> {
        if (paginationRequest == null) {
            return productBasedCollectionProductsAdapter.getWiredProducts(session, dbProductBasedCollection) to null
        }

        if (!paginationRequest.offsetFitsInInt()) {
            return listOf<Product>() to null
        }

        val itemsResult = ProductBasedCollectionQueries.getActiveProductBasedCollectionItems(
            session = session,
            productBasedCollectionToken = dbProductBasedCollection.token,
            pageNumber = paginationRequest.pageNumber,
            pageSize = paginationRequest.pageSize,
        )
        val products = productBasedCollectionProductsAdapter.getWiredProductsFromItems(
            session = session,
            dbProductBasedCollectionType = dbProductBasedCollection.type,
            dbProductBasedCollectionItems = itemsResult.results,
        )
        return products to toPaginationData(paginationRequest, itemsResult.totalCount)
    }

    private fun getUserTranslatedDescription(
        originalDescription: String?,
        translatedDescription: String?,
        userLocaleKey: LocaleKey,
        originalLocaleKey: LocaleKey,
    ): UserTranslatedString? {
        return translatedDescription?.let { translatedString ->
            UserTranslateStringUtils.createForLocale(
                translatedString = translatedString,
                translatedLocaleId = userLocaleKey.toLocaleId(),
                originalString = originalDescription,
                originalLocaleId = originalLocaleKey.toLocaleId(),
            )
        }
    }

    private fun getRetailerProductBasedCollectionVideos(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
    ): List<DbProductBasedCollectionVideo> {
        // Avoiding video queries when the collection type is not COLLECTION (e.g. LINE_SHEETS)
        if (dbProductBasedCollection.type != COLLECTION) return listOf()

        return ProductBasedCollectionVideoQueries.getVideosForProductBasedCollectionByStates(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
            states = RETAILER_COLLECTION_VIDEO_STATES,
            maxResults = MAX_AMOUNT_OF_VIDEOS_PER_COLLECTION,
        )
    }

    private fun assertValidProductBasedCollectionAccess(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
        canViewPrivateCollections: Boolean,
    ) {
        if (!canViewPrivateCollections) {
            // Note: this could be a logged-in retailer, another brand, or a logged out user.
            // They should all only be able to see the public collections.
            assertPublicProductBasedCollectionAccess(session, dbProductBasedCollection)
        }

        assertProductBasedCollectionType(session, dbProductBasedCollection)
    }

    private fun assertPublicProductBasedCollectionAccess(session: ReadSession, dbProductBasedCollection: DbProductBasedCollection) {
        if (dbProductBasedCollection.state !in RETAILER_COLLECTION_STATES) throw notFound()
        if (!dbProductBasedCollection.brand.active) throw notFound()
        val activeItemCount = ProductBasedCollectionQueries.getActiveProductBasedCollectionItemCount(
            session = session,
            productBasedCollectionToken = dbProductBasedCollection.token,
        )
        if (activeItemCount == 0L) throw notFound()
    }

    private fun assertProductBasedCollectionType(session: ReadSession, dbProductBasedCollection: DbProductBasedCollection) {
        requireRequest(dbProductBasedCollection.type == COLLECTION) { "Invalid ProductBasedCollectionType" }
    }

    companion object {
        val BRAND_PORTAL_COLLECTION_STATES = listOf(PUBLISHED, DRAFT, ARCHIVED)
        val RETAILER_COLLECTION_STATES = listOf(PUBLISHED)
        val COLLECTION_PREVIEW_STATES = listOf(PUBLISHED, DRAFT, ARCHIVED)
        val RETAILER_COLLECTION_VIDEO_STATES = listOf(ProductBasedCollectionVideo.State.PUBLISHED)
    }

    data class RetailerProductBasedCollectionWithProductData(
        val productBasedCollection: ProductBasedCollection,
        val products: List<Product>,
        val userTranslatedDescription: UserTranslatedString?,
        val brandPromoCollection: BrandPromoCollection?,
        val paginationData: PaginationData?,
    )
}
