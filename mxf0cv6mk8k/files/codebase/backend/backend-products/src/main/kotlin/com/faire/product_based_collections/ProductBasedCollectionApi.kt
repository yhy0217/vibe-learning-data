package com.faire.product_based_collections

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.common.toValidatedRequiredToken
import com.faire.brand.promos.BrandPromoCollectionService
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BrandProductBasedCollectionItemsResponse
import com.faire.proto.data.BrandProductBasedCollectionResponse
import com.faire.proto.data.GetProductBasedCollectionForDisplayProductResponse
import com.faire.proto.data.GetProductBasedCollectionPreviewsRequest
import com.faire.proto.data.GetProductBasedCollectionPreviewsResponse
import com.faire.proto.data.PbcOverlappingPromotionsResponse
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionOrderingRequest
import com.faire.proto.data.ProductBasedCollectionSearchRequest
import com.faire.proto.data.ProductBasedCollectionSearchResponse
import com.faire.proto.data.RetailerProductBasedCollectionPromoProgressRequest
import com.faire.proto.data.RetailerProductBasedCollectionPromoProgressResponse
import com.faire.proto.data.RetailerProductBasedCollectionResponse
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import com.faire.proto.data.UploadProductBasedCollectionVideoRequest
import com.faire.proto.data.UploadProductBasedCollectionVideoResponse
import com.faire.proto.data.UserRole
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.webserver.ExtraMediaTypes
import com.faire.webserver.PATCH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Consumes
import javax.ws.rs.DELETE
import javax.ws.rs.GET
import javax.ws.rs.POST
import javax.ws.rs.PUT
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.QueryParam
import javax.ws.rs.core.MediaType
import javax.ws.rs.core.Response

@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
@Path("/api/product-based-collections")
internal class ProductBasedCollectionApi @Inject internal constructor(
    createProductBasedCollectionApi: RealCreateProductBasedCollectionApi,
    private val brandProductBasedCollectionCRUDService: BrandProductBasedCollectionCRUDService,
    private val retailerProductBasedCollectionReadService: RetailerProductBasedCollectionReadService,
    private val productBasedCollectionPromoService: InternalProductBasedCollectionPromoService,
    private val productBasedCollectionPromoProgressChecker: ProductBasedCollectionPromoProgressChecker,
    private val brandPromoCollectionService: BrandPromoCollectionService,
    private val sessionDataProvider: SessionDataProvider,
) : CreateProductBasedCollectionApi by createProductBasedCollectionApi {
    /*****************
     * Retailer APIs *
     *****************/
    /**
     * This API is used by Retailer to fetch a single Product Based Collection from
     * its token
     */
    @GET
    @Path("/{product_based_collection_token}/retailer")
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @TagProductArea(ProductArea.COLLECTIONS_RETAILER_DISPLAY)
    fun getRetailerProductBasedCollection(
        @PathParam("product_based_collection_token") productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        @QueryParam("productSurfaceContainer") productSurfaceContainer: ProductSurfaceContainer?,
        @QueryParam("productContainerVariant") productContainerVariant: ProductContainerVariant?,
        @QueryParam("pageNumber") pageNumber: Int?,
        @QueryParam("pageSize") pageSize: Int?,
    ): RetailerProductBasedCollectionResponse {
        return retailerProductBasedCollectionReadService.getRetailerProductBasedCollectionResponse(
            productBasedCollectionToken,
            productSurfaceContainer,
            productContainerVariant,
            pageNumber,
            pageSize,
        )
    }

    /**
     * This API is used by Retailers to fetch their progress towards unlocking the promo attached to the collection.
     */
    @POST
    @Path("/{product_based_collection_token}/active-promo-progress")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @TagProductArea(ProductArea.COLLECTIONS_RETAILER_DISPLAY)
    @LogRequest
    fun getProductBasedCollectionPromoProgressForRetailer(
        @PathParam("product_based_collection_token") productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        request: RetailerProductBasedCollectionPromoProgressRequest,
    ): RetailerProductBasedCollectionPromoProgressResponse {
        val promoToken = request.promoToken
            .toValidatedRequiredToken<PRODUCT_BASED_COLLECTION_PROMO>()

        val orderAmountProgress = productBasedCollectionPromoProgressChecker.getRetailerCollectionPromoProgress(
            productBasedCollectionToken = productBasedCollectionToken,
            promoToken = promoToken,
        )

        return RetailerProductBasedCollectionPromoProgressResponse(
            promoToken = promoToken.id,
            orderAmountProgress = RetailerProductBasedCollectionPromoProgressResponse.OrderAmountProgress(
                currentOrderAmount = orderAmountProgress.currentOrderAmount,
                minimumOrderAmount = orderAmountProgress.minimumOrderAmount,
            ),
            orderQuantityProgress = null,
        )
    }

    /**
     * This API is used by Retailers to fetch token for the collection that contains a particular display product.
     */
    @GET
    @Path("/{product_token}/collection-for-display-product")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.RETAILER, UserRole.MAKER])
    @TagProductArea(ProductArea.COLLECTIONS_RETAILER_DISPLAY)
    fun getProductBasedCollectionForDisplayProduct(
        @PathParam("product_token") displayProductToken: Token<PRODUCT>,
    ): GetProductBasedCollectionForDisplayProductResponse {
        val pbcInfo = productBasedCollectionPromoService.getCollectionTokenContainingFreeDisplayProduct(displayProductToken)
            ?: return GetProductBasedCollectionForDisplayProductResponse()

        return GetProductBasedCollectionForDisplayProductResponse(
            productBasedCollectionToken = pbcInfo.token.id,
            productBasedCollectionName = pbcInfo.name,
        )
    }

    /**
     * This API is used by both Retailers and Brands to batch fetch lightweight collection previews
     * for messenger/list views. Both user types see the same retailer view data.
     */
    @POST
    @Path("/get-previews")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.RETAILER])
    @EndpointPriority(priority = Priority.NORMAL)
    @TagProductArea(ProductArea.COLLECTIONS_RETAILER_DISPLAY)
    @LogRequest
    fun getProductBasedCollectionPreviews(
        request: GetProductBasedCollectionPreviewsRequest,
    ): GetProductBasedCollectionPreviewsResponse {
        val brandToken = request.brandToken.toValidatedRequiredToken<BRAND>()
        val collectionTokens = request.productBasedCollectionTokens
            .map { it.toValidatedRequiredToken<PRODUCT_BASED_COLLECTION>() }
        val retailerToken = request.retailerToken?.toValidatedRequiredToken<RETAILER>()

        return retailerProductBasedCollectionReadService.fetchCollectionPreviews(
            brandToken = brandToken,
            collectionTokens = collectionTokens,
            retailerToken = retailerToken,
        )
    }

    /**************
     * Brand APIs *
     **************/
    /**
     * This API is used by Brand to fetch a single Product Based Collection from
     * its token
     */
    @GET
    @Path("/{product_based_collection_token}/brand")
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    fun getBrandProductBasedCollection(
        @PathParam("product_based_collection_token") productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        @QueryParam("fetch_items") fetchItems: Boolean?,
    ): BrandProductBasedCollectionResponse {
        return brandProductBasedCollectionCRUDService.getBrandProductBasedCollectionResponse(
            token = productBasedCollectionToken,
            fetchItems = fetchItems != false,
        )
    }

    /**
     * This API is used by Brand to fetch the Product Based Collection items for a particular collection paginated
     */
    @GET
    @Path("/{product_based_collection_token}/items")
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    fun getBrandProductBasedCollectionItems(
        @PathParam("product_based_collection_token") productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        @QueryParam("page") page: Int?,
        @QueryParam("pageSize") pageSize: Int?,
        @QueryParam("offset") offset: Int?,
    ): BrandProductBasedCollectionItemsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.getBrandTokenOrThrowUnauthorized()

        return brandProductBasedCollectionCRUDService.getBrandProductBasedCollectionItemsResponse(
            brandToken = brandToken,
            token = productBasedCollectionToken,
            page = page,
            pageSize = pageSize,
            offset = offset,
        )
    }

    /**
     * This API is used by Brand to update the Product Based Collection items for a particular collection
     * Note1: This API is used to delete the items within the collection
     * Note2: This API is used to add new items to the collection
     */
    @PATCH
    @Path("/{product_based_collection_token}/items")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun updateBrandProductBasedCollectionItems(
        updateRequest: UpdateProductBasedCollectionItemRequest,
        @PathParam("product_based_collection_token") productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        @QueryParam("page") page: Int?,
        @QueryParam("pageSize") pageSize: Int?,
    ): BrandProductBasedCollectionItemsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.getBrandTokenOrThrowUnauthorized()

        return brandProductBasedCollectionCRUDService.updateBrandProductBasedCollectionItems(
            token = productBasedCollectionToken,
            brandToken = brandToken,
            updateRequest = updateRequest,
            page = page,
            pageSize = pageSize,
        )
    }

    /**
     * This API is used by Brand to update the Product Based Collection items ordering for a particular collection
     */
    @PATCH
    @Path("/{product_based_collection_token}/items/ordering")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun updateBrandProductBasedCollectionItemsOrdering(
        orderingRequest: UpdateProductBasedCollectionItemOrderingRequest,
        @PathParam("product_based_collection_token") productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
    ): Response {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.getBrandTokenOrThrowUnauthorized()

        brandProductBasedCollectionCRUDService.updateBrandProductBasedCollectionItemsOrdering(
            brandToken = brandToken,
            collectionToken = productBasedCollectionToken,
            request = orderingRequest,
        )

        return Response.ok().build()
    }

    /**
     * This API is used by Brand to update a single Product Based Collection
     */
    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun updateProductBasedCollection(productBasedCollection: ProductBasedCollection): ProductBasedCollection {
        return brandProductBasedCollectionCRUDService.updateProductBasedCollection(productBasedCollection)
    }

    /**
     * This API is used by Brand to delete a single Product Based Collection
     */
    @DELETE
    @Path("/{product_based_collection_token}")
    @Consumes(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    fun deleteProductBasedCollection(
        @PathParam("product_based_collection_token") productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
    ): Response {
        brandProductBasedCollectionCRUDService.deleteProductBasedCollection(productBasedCollectionToken)
        return Response.ok().build()
    }

    /**
     * This API is used by Brand to update the orderings of the Product Based Collections
     * for a particular State.  Note: this does not reorder collection Items (products)
     * within a collection.
     */
    @PATCH
    @Path("/ordering")
    @EndpointPriority(Priority.LOW)
    @Consumes(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun updateOrderings(orderingRequest: ProductBasedCollectionOrderingRequest): Response {
        brandProductBasedCollectionCRUDService.updateOrderings(orderingRequest)
        return Response.ok().build()
    }

    @POST
    @Path("/videos/upload")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @LogRequest
    fun uploadVideo(request: UploadProductBasedCollectionVideoRequest): UploadProductBasedCollectionVideoResponse {
        val fileName = request.fileName ?: throw badRequest("Please include a file name")
        val fileSize = request.fileSizeBytes ?: throw badRequest("Please provide a file size")

        return brandProductBasedCollectionCRUDService.uploadVideo(fileName, fileSize)
    }

    @GET
    @Path("/product-based-collection-with-overlapping-promotions")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    fun getOverlappingPromotions(): PbcOverlappingPromotionsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.getBrandTokenOrThrowUnauthorized()

        val results = brandPromoCollectionService.findPublishedProductBasedCollectionsWithOverlappingPromotions(
            brandToken,
        )
            .mapKeys { it.key.id }
            .mapValues { PbcOverlappingPromotionsResponse.OverlappingPromotions(it.value.map { v -> v.id }) }

        return PbcOverlappingPromotionsResponse(
            pbcToOverlappingPromotions = results,
        )
    }

    @POST
    @Path("/search")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @DoNotLogRequest
    fun search(request: ProductBasedCollectionSearchRequest): ProductBasedCollectionSearchResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.getBrandTokenOrThrowUnauthorized()

        val query = request.query ?: throw badRequest("query is required")

        val productBasedCollectionSearchResults = brandProductBasedCollectionCRUDService.searchProductBasedCollection(
            brandToken = brandToken,
            query = query,
            maxResults = request.maxResults?.toInt() ?: 20,
        )

        return ProductBasedCollectionSearchResponse(
            results = productBasedCollectionSearchResults,
        )
    }

    private fun SessionData.getBrandTokenOrThrowUnauthorized(): Token<BRAND> {
        return brandToken
            ?: editingAsBrandToken
            ?: throw ApiException.unauthorized()
    }
}
