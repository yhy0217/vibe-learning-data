package com.faire.product_based_collections

import com.faire.brand.BrandMinimums
import com.faire.brand.fromBrand
import com.faire.brand.fromRetailer
import com.faire.brand.promos.BrandPromoCollectionFilteringService
import com.faire.brand.promos.toBrandPromoCollectionFilteringServiceRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrand
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.AccountDataProvider
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.core.session.buildFromSession
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.enrichment.products.listing_quality.suggestion.ProductTileProductExperimentationDecorator
import com.faire.enrichment.products.producers.BanditAwareListingQualitySuggestionFetcher
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.images.applyOrientationCrop
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.utils.fromLeanProductTileBrandForProductTile
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product_based_collections.ProductBasedCollectionEnrichmentHelper.getPbcImage
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_RETAILER_COLLECTION_PAGINATION_260917
import com.faire.product_based_collections.RetailerProductBasedCollectionPaginator.paginationRequestOrNull
import com.faire.product_based_collections.product_listing_quality.ProductBasedCollectionProductImageCandidatesBuilder
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.Surface
import com.faire.product_restrictions.allowSalesPaused
import com.faire.product_restrictions.removeRestrictedProducts
import com.faire.product_restrictions.toRestrictedProductBrand
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CollectionPromo
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.GetProductBasedCollectionPreviewsResponse
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.Retailer
import com.faire.proto.data.RetailerProductBasedCollectionPromo
import com.faire.proto.data.RetailerProductBasedCollectionResponse
import com.faire.proto.data.Tile
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.data.Video
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.restricted_products.RestrictedProductContext
import com.faire.restricted_products.RestrictedProductRule
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import com.faire.search.LeanProductTileAdapter
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class RetailerProductBasedCollectionTileService @Inject constructor(
    private val retailerProductBasedCollectionReadService: RealRetailerProductBasedCollectionReadService,
    private val sessionDataProvider: SessionDataProvider,
    private val accountDataProviderFactory: AccountDataProvider.Factory,
    private val transactor: Transactor,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val wireCache: WireCache,
    private val wireAdapter: WireAdapter,
    private val leanProductTileAdapter: LeanProductTileAdapter,
    private val impressionsRecorder: ImpressionsRecorder,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val stringTranslator: StringTranslator,
    private val brandMinimums: BrandMinimums,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val restrictedProductRuleFactory: RestrictedProductRule.Factory<*>,
    private val productTileContainerStyleApplier: ProductTileContainerStyleApplier,
    private val banditAwareListingQualitySuggestionFetcher: BanditAwareListingQualitySuggestionFetcher,
    private val productTileProductExperimentationDecorator: ProductTileProductExperimentationDecorator,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val brandPromoCollectionFilteringService: BrandPromoCollectionFilteringService,
) : RetailerProductBasedCollectionReadService {
    override fun getRetailerProductBasedCollectionResponse(
        token: Token<PRODUCT_BASED_COLLECTION>,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
        pageNumber: Int?,
        pageSize: Int?,
    ): RetailerProductBasedCollectionResponse {
        val userSessionData = sessionDataProvider.getOrThrow()
        val accountData = accountDataProviderFactory.buildFromSession(userSessionData)
        val isBrand = userSessionData.isBrand
        val paginationRequest = paginationRequestOrNull(
            paginationEnabled = settings.get(userSessionData, ENABLE_RETAILER_COLLECTION_PAGINATION_260917),
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
        val retailerProductBasedCollectionWithProductData = retailerProductBasedCollectionReadService
            .getRetailerProductBasedCollectionWithProductData(
                token = token,
                userSessionData = userSessionData,
                userLocaleKey = localeKeyProvider.get(),
                paginationRequest = paginationRequest,
            )
        val productBasedCollection = retailerProductBasedCollectionWithProductData.productBasedCollection
        val products = retailerProductBasedCollectionWithProductData.products
        val brand = wireCache.getBrand(productBasedCollection.brandToken!!)

        val restrictedProductRuleContext = userSessionData.toRestrictedProductContext(accountData).allowSalesPaused()
        val restrictedProductRule = restrictedProductRuleFactory.create(restrictedProductRuleContext)
        val nonRestrictedProducts = restrictedProductRule.removeRestrictedProducts(
            products = products,
            minNumberOfProductsInclusive = 0,
            identifierName = READ_SERVICE_IDENTIFIER_NAME,
            productBrandsByToken = mapOf(brand.token!! to brand.toRestrictedProductBrand()),
        ).toList()

        if (nonRestrictedProducts.isEmpty()) return RetailerProductBasedCollectionResponse()

        val brandMap = mapOf(brand.token!! to brand)

        val retailerProductBasedCollectionPromo = getRetailerProductBasedCollectionPromo(
            collectionToken = productBasedCollection.token!!.toToken(),
            brandToken = productBasedCollection.brandToken!!.toToken(),
            collectionPromos = productBasedCollection.productBasedCollectionPromos,
        )

        val showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brand.token!!.toToken())

        val productTilesWithBrands = leanProductTileAdapter.toLeanProductTiles(
            unWiredProducts = nonRestrictedProducts,
            unWiredBrandMap = brandMap,
            areProductsAlreadyEnhanced = false,
            fetchInsiderBenefitsEagerly = true,
            fetchBrandPromosEagerly = true,
            renderingConfig = EVALUATE,
            populateBrandReviewRatingInfo = false,
        )

        val tilesWithNormal3x4 = if (showVerticalImagery) {
            productTilesWithBrands.copy(
                products = productTilesWithBrands.products.mapValues { (_, scopeTiles) ->
                    scopeTiles.map { tile ->
                        tile.copy(
                            imageOrientation = LeanProductTile.ImageOrientation.PORTRAIT,
                            bestImage = tile.bestImage.applyOrientationCrop(LeanProductTile.ImageOrientation.PORTRAIT),
                        )
                    }
                },
            )
        } else {
            productTilesWithBrands
        }

        /**
         * Apply product experimentation to the product tiles. This can be removed once PBC endpoint is fully migrated to the
         * producer-based product tiles.
         */
        val productTokens = nonRestrictedProducts.mapNotNull { it.token?.toToken<PRODUCT>() }
        val tilesByProductToken = tilesWithNormal3x4.products[EVALUATE].orEmpty()
            .mapNotNull { tile ->
                tile.product?.token?.toToken<PRODUCT>()?.let { productToken -> productToken to tile }
            }
            .toMap()
        val suggestions = banditAwareListingQualitySuggestionFetcher.getSuggestions(
            productTokens = productTokens,
            suggestionTypes = ContentSuggestionType.Tile,
            candidateSet = ProductBasedCollectionProductImageCandidatesBuilder.build(
                products = nonRestrictedProducts,
                tilesByProductToken = tilesByProductToken,
            ),
        )
        val requestId = ImpressionsRecorder.generateRequestId()
        val decoratedTilesWithBrands = tilesWithNormal3x4.copy(
            products = tilesWithNormal3x4.products.mapValues { (_, scopeTiles) ->
                productTileProductExperimentationDecorator.decorate(
                    productTiles = scopeTiles,
                    suggestions = suggestions,
                    surface = Surface.PRODUCT_BASED_COLLECTION,
                    requestId = requestId,
                    showVerticalImage = showVerticalImagery,
                )
            },
        )
        val decoratedTiles = decoratedTilesWithBrands.products[EVALUATE].orEmpty()

        val productTiles = productTileContainerStyleApplier.applyForGridSurface(decoratedTiles)

        val collectionPromo = eligibleBrandPromoCollectionOrNull(
            retailer = accountData.retailer,
            brandPromoCollection = retailerProductBasedCollectionWithProductData.brandPromoCollection,
        )?.toCollectionPromo()

        recordImpressions(decoratedTilesWithBrands, requestId, token, productSurfaceContainer, productContainerVariant)

        val retailerProductBasedCollection = createRetailerProductBasedCollectionProto(
            productBasedCollection = productBasedCollection,
            brand = brand,
            retailer = accountData.retailer,
            userTranslatedDescription = retailerProductBasedCollectionWithProductData.userTranslatedDescription,
            itemSummaryShipText = getItemSummaryShipText(nonRestrictedProducts),
            itemSummaryPreorderText = getItemSummaryPreorderText(nonRestrictedProducts),
            videos = productBasedCollection.productBasedCollectionVideos.map { it.video!! },
            activeDisplayPromo = retailerProductBasedCollectionPromo,
            requestId = requestId,
        )

        val renderableTileAdaptor = renderableTileAdaptorResolver.getSessionRenderableTileAdaptorOrNull(
            sessionData = userSessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124,
        )
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        val showRetailOnlyPriceWhenLoggedOut = userSessionData.isLoggedOut && productSurfaceContainer == null
        val renderableProductTiles = renderableTileAdaptor?.let { adaptor ->
            productTiles.mapNotNull { leanTile ->
                adaptor.adapt(
                    leanTile.toProductTileData(showVerticalImagery = showVerticalImagery),
                    RenderableProductTileAdaptorContext(
                        isMobileApp = isMobileApp,
                        variant = Tile.ProductTileVariant.EVALUATE_TILE,
                        responsiveVariant = null,
                        brand = BrandTile.fromLeanProductTileBrandForProductTile(
                            brand = decoratedTilesWithBrands.brands[leanTile.product?.brandToken],
                        ),
                        showRetailOnlyPriceWhenLoggedOut = showRetailOnlyPriceWhenLoggedOut,
                    ),
                )
            }
        }.orEmpty()

        return RetailerProductBasedCollectionResponse(
            productCollection = retailerProductBasedCollection,
            productTiles = if (renderableTileAdaptor == null) productTiles else listOf(),
            showVerticalImagery = if (renderableTileAdaptor == null) showVerticalImagery else null,
            collectionPromo = collectionPromo,
            paginationData = retailerProductBasedCollectionWithProductData.paginationData,
            renderableProductTiles = renderableProductTiles,
        )
    }

    override fun getPublishedLeanProductBasedCollection(
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        maxProducts: Int,
    ): LeanProductBasedCollection? {
        return retailerProductBasedCollectionReadService.getPublishedLeanProductBasedCollection(
            productBasedCollectionToken = productBasedCollectionToken,
            maxProducts = maxProducts,
        )
    }

    override fun getFirstPublishedLeanProductBasedCollectionForProduct(
        productToken: Token<PRODUCT>,
        maxProducts: Int,
    ): LeanProductBasedCollection? {
        return retailerProductBasedCollectionReadService.getFirstPublishedLeanProductBasedCollectionForProduct(
            productToken = productToken,
            maxProducts = maxProducts,
        )
    }

    override fun fetchCollectionPreviews(
        brandToken: Token<BRAND>,
        collectionTokens: List<Token<PRODUCT_BASED_COLLECTION>>,
        retailerToken: Token<RETAILER>?,
    ): GetProductBasedCollectionPreviewsResponse {
        return retailerProductBasedCollectionReadService.fetchCollectionPreviews(
            brandToken = brandToken,
            collectionTokens = collectionTokens,
        )
    }

    fun getRetailerProductBasedCollectionPromo(
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        brandToken: Token<BRAND>,
        collectionPromos: List<ProductBasedCollectionPromo>,
    ): RetailerProductBasedCollectionPromo? {
        val promo = collectionPromos.firstOrNull { it.isActive!! } ?: return null

        val brandMap = mapOf(brandToken.id to wireCache.getBrand(brandToken))

        val displayProduct = transactor.callReplicaReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(session, collectionToken)
            val dbDisplayProduct = dbProductBasedCollection.promos.singleOrNull { it.isActive }
                ?.freeDisplayProduct?.product
            val displayProductWithOption = dbDisplayProduct?.let { displayProduct ->
                wireAdapter.toWire(displayProduct).copy(
                    options = wireAdapter.toWire(displayProduct.optionsIncludingDeleted),
                )
            }
            displayProductWithOption
        }

        val productTile = leanProductTileAdapter.toLeanProductTiles(
            unWiredProducts = listOfNotNull(displayProduct),
            unWiredBrandMap = brandMap,
            areProductsAlreadyEnhanced = true, // (RS) guaranteed to not be a pre-pack
            fetchInsiderBenefitsEagerly = true,
            fetchBrandPromosEagerly = true,
            renderingConfig = EVALUATE,
            populateBrandReviewRatingInfo = false,
        ).products[EVALUATE].orEmpty().single().copy(
            // This is used by FE to add this display product to cart
            selectedProductOptionToken = displayProduct!!.options.single().token,
        )

        return RetailerProductBasedCollectionPromo(
            token = promo.token,
            type = promo.type,
            qualificationType = promo.qualificationType,
            minimumOrderAmount = promo.minimumOrderAmount,
            freeDisplayProduct = RetailerProductBasedCollectionPromo.DisplayProduct(
                tile = productTile,
                metadata = promo.displayProductMetadata,
            ),
        )
    }

    private fun eligibleBrandPromoCollectionOrNull(
        retailer: Retailer?,
        brandPromoCollection: BrandPromoCollection?,
    ): BrandPromoCollection? {
        if (brandPromoCollection == null) {
            return null
        }

        val brandToken = brandPromoCollection.brandToken?.toToken<BRAND>() ?: return null
        val eligibleCollections = brandPromoCollectionFilteringService.filterEligibleBrandPromoCollectionsForRetailer(
            retailer = retailer?.toBrandPromoCollectionFilteringServiceRetailer(),
            brandPromoCollections = listOf(brandPromoCollection),
        )[brandToken].orEmpty()
        val isEligible = eligibleCollections.any { it.token == brandPromoCollection.token }

        return if (isEligible) brandPromoCollection else null
    }

    private fun SessionData.toRestrictedProductContext(accountData: AccountDataProvider): RestrictedProductContext {
        return RestrictedProductContext(
            isAdmin = isAdmin,
            isEmployee = isEmployee,
            isIdentityConfirmed = accountData.retailer?.identityConfirmed ?: false,
            emailAddress = accountData.user?.emailAddress,
            retailerToken = retailerToken,
            brandToken = brandToken,
            isRobotUser = isRobot,
            isLoggedOutSession = isLoggedOut,
            editingAsBrandToken = editingAsBrandToken,
        )
    }

    private fun getItemSummaryShipText(products: List<Product>): String? {
        val count = products.count { product ->
            val atsCounts = product.productOrderabilityCounts?.immediatelyOrderableOptionsCount ?: 0
            atsCounts > 0
        }
        return when {
            count == 1 -> stringTranslator.get("product_based_collections.header.item_summary_ats.singular", count)
            count > 1 -> stringTranslator.get("product_based_collections.header.item_summary_ats.plural", count)
            else -> null
        }
    }

    private fun getItemSummaryPreorderText(products: List<Product>): String? {
        val count = products.count { product ->
            val preorderCounts = product.productOrderabilityCounts?.preorderableOptionsCount ?: 0
            preorderCounts > 0
        }
        return when {
            count == 1 -> stringTranslator.get("product_based_collections.header.item_summary_preorder.singular", count)
            count > 1 -> stringTranslator.get("product_based_collections.header.item_summary_preorder.plural", count)
            else -> null
        }
    }

    private fun createRetailerProductBasedCollectionProto(
        productBasedCollection: ProductBasedCollection,
        brand: Brand,
        retailer: Retailer?,
        userTranslatedDescription: UserTranslatedString?,
        itemSummaryShipText: String?,
        itemSummaryPreorderText: String?,
        videos: List<Video> = listOf(),
        activeDisplayPromo: RetailerProductBasedCollectionPromo?,
        requestId: String,
    ): RetailerProductBasedCollectionResponse.RetailerProductBasedCollection {
        val minimumOrderAmount: FaireMoney? = retailer?.let { getBrandRetailerMinimumOrderAmount(brand, retailer) }

        return RetailerProductBasedCollectionResponse.RetailerProductBasedCollection(
            token = productBasedCollection.token,
            brandToken = productBasedCollection.brandToken,
            brandName = brand.name,
            brandLogoImage = brand.logoImage ?: brand.profileImage,
            name = productBasedCollection.name,
            description = productBasedCollection.description,
            translatedDescription = userTranslatedDescription,
            image = getPbcImage(productBasedCollection.image, activeDisplayPromo),
            bannerImage = productBasedCollection.bannerImage,
            itemSummaryShipText = itemSummaryShipText,
            itemSummaryPreorderText = itemSummaryPreorderText,
            brandIsTopShop = brand.isTopShop,
            createdAt = productBasedCollection.createdAt,
            updatedAt = productBasedCollection.updatedAt,
            videos = videos,
            minimumOrderAmount = minimumOrderAmount,
            activePromo = activeDisplayPromo,
            activeDisplayPromo = activeDisplayPromo,
            requestId = requestId,
        )
    }

    private fun getBrandRetailerMinimumOrderAmount(brand: Brand, retailer: Retailer): FaireMoney {
        return brandMinimums.getEffectiveBrandMinimum(
            retailer = BrandMinimums.BrandMinimumsRetailer.fromRetailer(retailer),
            brand = BrandMinimums.BrandMinimumsBrand.fromBrand(brand),
            currencyUnit = userSessionCurrencyProvider.get(),
        )
    }

    private fun recordImpressions(
        productTilesWithBrands: LeanProductTilesWithBrands,
        requestId: String,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
    ) {
        val impressionPath = "/api/product-based-collections/$productBasedCollectionToken/retailer"

        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = null,
            path = impressionPath,
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = productSurfaceContainer,
                    productContainerVariant = productContainerVariant,
                ),
            ),
        )

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = null,
            tiles = productTilesWithBrands.products[EVALUATE].orEmpty(),
            brandsByToken = productTilesWithBrands.brands,
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        )
    }
}

private const val READ_SERVICE_IDENTIFIER_NAME = "RealRetailerProductBasedCollectionReadService"

private fun BrandPromoCollection.toCollectionPromo(): CollectionPromo {
    return CollectionPromo(
        brandPromoCollectionToken = token,
        discountBps = promos.firstOrNull()?.discountBps,
        startedAt = scheduledStartAt ?: startAt,
        expiredAt = scheduledEndAt ?: endAt,
        code = code,
    )
}
