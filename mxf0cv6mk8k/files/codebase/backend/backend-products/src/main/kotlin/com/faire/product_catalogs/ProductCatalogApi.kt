package com.faire.product_catalogs

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.BrandReferenceQueries
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrands
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.product_tiles.presentation.LegacyProductTileConverter
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.prepack.PrePackUtils
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product_catalogs.persistence.DbProductCatalog
import com.faire.product_catalogs.persistence.ProductCatalogQueries
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.DeleteProductCatalogResponse
import com.faire.proto.data.ProductCatalog
import com.faire.proto.data.ProductCatalogsResponse
import com.faire.proto.data.Tile
import com.faire.proto.data.UpdateProductCatalogRequest
import com.faire.proto.data.UserRole
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import com.faire.search.LeanProductTileAdapter
import com.faire.video.brand.BrandVideoVisibilityEvaluator
import com.faire.webserver.ExtraMediaTypes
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

@Singleton
@Path("/api/product-catalog")
@TagProductArea(ProductArea.PRODUCTS)
internal class ProductCatalogApi @Inject internal constructor(
    private val transactor: Transactor,
    private val prePackUtils: PrePackUtils,
    private val productCatalogManager: ProductCatalogManager,
    private val sessionDataProvider: SessionDataProvider,
    private val wireAdapter: WireAdapter,
    private val impressionsRecorder: ImpressionsRecorder,
    private val leanProductTileAdapter: LeanProductTileAdapter,
    private val wireCache: WireCache,
    private val legacyProductTileConverter: LegacyProductTileConverter,
) {

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(priority = Priority.NORMAL)
    @LogRequest
    fun createProductCatalog(
        catalogUpdateRequest: UpdateProductCatalogRequest,
    ): ProductCatalogsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val catalog = catalogUpdateRequest.catalog ?: throw badRequest("No catalog!")
        val token = catalog.token

        if (token != null) {
            throw badRequest("Create should not include a token!")
        }

        val requestId = ImpressionsRecorder.generateRequestId()

        return transactor.callPrimary { session ->
            val dbBrand = BrandReferenceQueries.referenceByIdFromToken(session, sessionData.brandToken!!)
            val dbCatalog = productCatalogManager.create(session, catalog, dbBrand)
            ProductCatalogsResponse(
                catalogs = productCatalogsResponseWithPrepacks(session, listOf(dbCatalog)),
                requestId = requestId,
            )
        }
    }

    private fun withRenderableProductTiles(
        catalog: ProductCatalog,
        sessionData: SessionData,
    ): ProductCatalog {
        if (catalog.productTiles.isEmpty()) return catalog

        val tiles = legacyProductTileConverter.convertForRetailerSettingOrNull(
            tiles = catalog.productTiles,
            sessionData = sessionData,
            setting = ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_CATALOG_261124,
            variant = Tile.ProductTileVariant.EVALUATE_TILE,
        ) ?: return catalog
        return catalog.copy(productTiles = listOf(), renderableProductTiles = tiles)
    }

    @PUT
    @Path("/{catalogToken}")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(priority = Priority.CRITICAL)
    @LogRequest
    fun updateProductCatalog(
        @PathParam("catalogToken") token: String,
        catalogUpdateRequest: UpdateProductCatalogRequest,
    ): ProductCatalogsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val catalog = catalogUpdateRequest.catalog ?: throw badRequest("No catalog!")

        val requestId = ImpressionsRecorder.generateRequestId()

        return transactor.callPrimary { session ->
            val dbCatalog = ProductCatalogQueries.findByToken(session, token)
            sessionData.checkEmployeeOrUserOf(dbCatalog.brand.token)
            productCatalogManager.update(session, dbCatalog, catalog)
            ProductCatalogsResponse(
                catalogs = productCatalogsResponseWithPrepacks(session, listOf(dbCatalog)),
                requestId = requestId,
            )
        }
    }

    @GET
    @Path("/{catalogToken}")
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.RETAILER])
    @EndpointPriority(priority = Priority.NORMAL)
    fun getProductCatalog(
        @PathParam("catalogToken") token: String,
        @QueryParam("productSurfaceContainer") productSurfaceContainer: ProductSurfaceContainer?,
        @QueryParam("productContainerVariant") productContainerVariant: ProductContainerVariant?,
    ): ProductCatalogsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val catalog = transactor.callReplicaReadOnly { session ->
            val dbCatalog = ProductCatalogQueries.findByToken(session, token)
            sessionData.isEmployeeOrUserOf(dbCatalog.brand.token).let { isOwnerOrEmployee ->
                val isLinkedBrandVideoVisible = dbCatalog.brandVideo?.let { brandVideo ->
                    BrandVideoVisibilityEvaluator.isVisible(
                        brandMatches = true,
                        state = brandVideo.state,
                        isOwner = isOwnerOrEmployee,
                        visibility = brandVideo.visibility,
                        videoState = brandVideo.video.state,
                    )
                } ?: true
                ProductCatalogVisibilityResolver.checkVisible(
                    catalogState = dbCatalog.state,
                    catalogToken = dbCatalog.token,
                    isOwnerOrEmployee = isOwnerOrEmployee,
                    isLinkedBrandVideoVisible = isLinkedBrandVideoVisible,
                )
            }

            productCatalogsResponseWithPrepacks(session, listOf(dbCatalog))
        }.single()

        val brandTokens = catalog.products.mapToSet { it.brandToken!! }
        val productTiles = leanProductTileAdapter.toLeanProductTiles(
            unWiredProducts = catalog.products,
            unWiredBrandMap = wireCache.getBrands(brandTokens),
            areProductsAlreadyEnhanced = true,
            fetchInsiderBenefitsEagerly = false,
            fetchBrandPromosEagerly = false,
            renderingConfig = EVALUATE,
            populateBrandReviewRatingInfo = true,
        ).products[EVALUATE].orEmpty()

        val requestId = ImpressionsRecorder.generateRequestId()
        val impressionsPath = "/api/product-catalog/$token/"
        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = null,
            path = impressionsPath,
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = productSurfaceContainer,
                    productContainerVariant = productContainerVariant,
                ),
            ),
        )
        val productTokenToImpressionIdMap = productTiles.associate { it.product!!.token!! to it.product!!.impressionId!! }

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = null,
            tiles = productTiles,
            brandsByToken = mapOf(),
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        )

        return ProductCatalogsResponse(
            catalogs = listOf(
                withRenderableProductTiles(
                    catalog = catalog.copy(
                        productTokenToImpressionIdMap = productTokenToImpressionIdMap,
                        requestId = requestId,
                        productTiles = productTiles,
                    ),
                    sessionData = sessionData,
                ),
            ),
            requestId = requestId,
        )
    }

    @DELETE
    @Path("/{catalogToken}")
    @Consumes(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(priority = Priority.NORMAL)
    fun delete(@PathParam("catalogToken") token: String): DeleteProductCatalogResponse {
        val sessionData = sessionDataProvider.getOrThrow()

        transactor.callPrimary { session ->
            val dbCatalog = ProductCatalogQueries.findByToken(session, token)
            sessionData.checkEmployeeOrUserOf(dbCatalog.brand.token)
            productCatalogManager.delete(session, dbCatalog)
        }
        return DeleteProductCatalogResponse()
    }

    private fun productCatalogsResponseWithPrepacks(
        session: ReadSession,
        dbCatalogs: List<DbProductCatalog>,
    ): List<ProductCatalog> {
        return dbCatalogs.map { dbCatalog ->
            val enhancedProducts = wireAdapter.toWire(dbCatalog.products)
                .asSequence()
                .chunked(100) { prePackUtils.enhanceProductsWithPrePacks(session, it) }
                .flatten()
                .toList()

            wireAdapter.toWire(dbCatalog).copy(products = enhancedProducts)
        }
    }
}
