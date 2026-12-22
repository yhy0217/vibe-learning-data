package com.faire.search.find_similar

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.events.ComponentContainerData
import com.faire.events.DataFetchIdentifiers
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SDUISectionFactory
import com.faire.layout.general_components.NoResultsHeaderComponentBuilder
import com.faire.layout.generateLayoutID
import com.faire.layout.none
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderCommunityComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.SimilarProductsBannerBuilder
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetSimilarProductsRequest
import com.faire.proto.data.GetSimilarProductsResponse
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLoggingData
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.ProductSurfaceContainer.FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER
import com.faire.proto.logging.ProductSurfaceContainer.FIND_SIMILAR_RESULTS_PRIMARY_RESULTS
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_IMAGE_RESULTS_PRIMARY_RESULTS
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchBrandProductsClient
import com.faire.search.SearchCoreSettings.FIND_SIMILAR_ON_FIND_SIMILAR_PAGE_260203
import com.faire.search.SearchPageProductEnricher
import com.faire.search.SearchPageSDUIComponentHelpers
import com.faire.search.SearchPageTileData
import com.faire.search.SearchPageTileData.ContainerName
import com.faire.search.SearchPageTileData.SearchPageTileEnrichmentContext
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.settings.ProductTileGridSettings
import com.faire.settings.Settings
import com.google.common.hash.Hashing
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.util.concurrent.CompletableFuture
import kotlin.reflect.jvm.jvmName
import com.faire.proto.data.RpcProduct as RpcProductProto
import com.faire.search.client.utils.RequestPaginationData as SearchRequestPaginationData

private const val FIND_SIMILAR_IMPRESSION_PATH = "/find-similar"
private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)
private const val FIND_SIMILAR_HEADER_COMPONENT_NAME = "find_similar_header"
private const val FIND_SIMILAR_BANNER_COMPONENT_NAME = "FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER"

private const val FIND_SIMILAR_HEADER_TRANSLATION_KEY = "layout.find_similar.header.title"
private const val FIND_SIMILAR_EMPTY_PAGE_TITLE_TRANSLATION_KEY = "layout.find_similar.empty_page.title"
private const val FIND_SIMILAR_EMPTY_PAGE_SUBTITLE_TRANSLATION_KEY = "layout.find_similar.empty_page.subtitle"

@Singleton
internal class LayoutSDUIFindSimilarPageFetcher @Inject constructor(
    private val settings: Settings,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val pageTemplateSelector: PageTemplateSelector,
    private val searchPageProductEnricher: SearchPageProductEnricher,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val searchPageSDUIComponentHelpers: SearchPageSDUIComponentHelpers,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val impressionsRecorder: ImpressionsRecorder,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val searchBrandProductsClient: SearchBrandProductsClient,
    private val productTileGridSettings: ProductTileGridSettings,
    private val env: Env,
    @Named("find-similar-images-bucket-name") private val findSimilarImagesBucketName: String,
    private val s3Client: S3Client,
    private val similarProductsBannerBuilder: SimilarProductsBannerBuilder,
    private val stringTranslator: StringTranslator,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
    faireExecutors: FaireExecutors,
) {
    private val imageUploadExecutor = faireExecutors.newVirtualThreadPerTaskExecutor("layout-find-similar-image-upload")

    private data class FindSimilarSearchResult(
        val rpcProducts: List<RpcProductProto>,
        val paginationData: PaginationData?,
        val cachedRequestId: String?,
        val retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        val settingsToAssignOnView: List<String>,
        val postSlottingCandidateSetId: String?,
    )

    private fun fetchFindSimilarSearchResult(
        retailerToken: Token<TokenType.RETAILER>,
        parentProductToken: Token<PRODUCT>?,
        imageBase64: String?,
        requestId: String,
        searchPaginationData: RequestPaginationData,
        returnRetrievalAndRankingDebugInfo: Boolean,
        dataFetchIdentifiers: DataFetchIdentifiers,
        productContainerDefinition: ProductContainerDefinition,
    ): FindSimilarSearchResult {
        val visualResponse = searchRecommendedProductsClient.getVisuallySimilarProducts(
            retailerToken = retailerToken.id,
            requestId = requestId,
            paginationData = searchPaginationData,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            productToken = parentProductToken?.id,
            imageBase64 = imageBase64,
            dataFetchIdentifiers = dataFetchIdentifiers,
            productContainerDefinition = productContainerDefinition,
        )
        return FindSimilarSearchResult(
            rpcProducts = visualResponse.rpcProducts,
            paginationData = visualResponse.paginationData,
            cachedRequestId = visualResponse.cachedRequestId,
            retrievalAndRankingDebugInfo = visualResponse.retrievalAndRankingDebugInfo,
            settingsToAssignOnView = visualResponse.settingsToAssignOnView,
            postSlottingCandidateSetId = visualResponse.postSlottingCandidateSetId,
        )
    }

    private data class FindSimilarHeaderComponentsResult(
        val components: List<Component>,
        val headerProductTileForImpressions: LeanProductTile?,
        val headerBrandForImpressions: LeanProductTile.Brand?,
    )

    fun getViewLayout(productToken: String?, sessionData: SessionData?): ViewLayout {
        val requestId = ImpressionsRecorder.generateRequestId()

        // Check if grid immersion experiment is enabled to determine padding
        val isGridImmersionEnabled = sessionData?.let { data ->
            RetailerSessionData.fromSessionData(data)?.let { retailerSessionData ->
                settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
            }
        } ?: false

        val responsiveHorizontalPadding = ProductListingGridStyleResolver.screenEdgePadding(
            isGridImmersionEnabled = isGridImmersionEnabled,
            tabletPageGutter = Spacing.R,
            desktopPageGutter = Spacing.XXL,
        )

        val responsiveTopPadding = if (isGridImmersionEnabled) {
            ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
        } else {
            ResponsiveSpacing(mobileAndAbove = Spacing.R)
        }

        val responsiveBottomPadding = if (isGridImmersionEnabled) {
            ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
        } else {
            ResponsiveSpacing(mobileAndAbove = Spacing.R)
        }

        val filterablePaginatedSection = Section(
            id = generateLayoutID(),
            loggingData = SectionLoggingData(
                sectionType = FilterablePaginatedSection::class.java.simpleName,
                sectionPosition = 1,
            ),
            isRequiredForInteractivity = true,
            style = SectionStyle(
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                responsiveHorizontalPadding = responsiveHorizontalPadding,
                responsiveTopPadding = responsiveTopPadding,
                responsiveBottomPadding = responsiveBottomPadding,
            ),
            filterablePaginatedSection = FilterablePaginatedSection(
                interPageSpacing = ProductListingGridStyleResolver.rowSpacing(isGridImmersionEnabled),
            ),
        )

        return ViewLayout(
            id = generateLayoutID(),
            loggingData = ViewLoggingData(
                viewDisplayPage = DisplayPageType.FIND_SIMILAR_PAGE,
                requestId = requestId,
                containerIdentifier = "find_similar_sdui_page",
                viewInstanceIdentifier = productToken ?: "image_search",
            ),
            content = listOf(filterablePaginatedSection),
        )
    }

    fun getSimilarProducts(
        request: GetSimilarProductsRequest,
        sessionData: SessionData?,
        retailerToken: Token<TokenType.RETAILER>,
        pageNumber: Long,
    ): GetSimilarProductsResponse {
        val parentProductToken = request.parentProductToken
            ?.takeIf { it.isNotBlank() }
            ?.toToken<PRODUCT>()
        val dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest()
        val requestId = dataFetchIdentifiers.rootDataFetchId
        // Get the page template first to determine the correct page size based on client type
        val requestInformation = requestInformationProvider.getOrThrow()
        val pageTemplate = pageTemplateSelector.getTemplate(
            pageNumber = pageNumber.toInt(),
            isFindSimilar = true,
            requestInformation = requestInformation,
        )
        // Use the template's page size for the search request
        val searchPaginationData = RequestPaginationData(
            pageNumber = pageNumber,
            pageSize = pageTemplate.template.pageSize.toLong(),
        )

        val imageAnchorFingerprint = request.imageBase64?.let { payload ->
            Hashing.murmur3_128().hashString(payload, Charsets.UTF_8).toString()
        }

        // Fire-and-forget S3 upload; errors are logged asynchronously and never block the response
        if (imageAnchorFingerprint != null) {
            val payloadBytes = request.imageBase64!!.toByteArray(Charsets.UTF_8)
            CompletableFuture.runAsync(
                {
                    s3Client.putConditional(
                        bucketName = findSimilarImagesBucketName,
                        fileName = imageAnchorFingerprint,
                        inputStream = payloadBytes.inputStream(),
                        contentLength = payloadBytes.size.toLong(),
                        contentType = "text/plain",
                        ifNoneMatch = "*",
                    )
                },
                imageUploadExecutor,
            ).whenComplete { _, err ->
                if (err != null) logger.warn(err) { "Failed to upload find-similar image to S3" }
            }
        }

        // Image-anchored find-similar uses search image logging containers; product-anchored stays on find-similar.
        val productSurfaceContainer = if (!request.imageBase64.isNullOrBlank()) {
            SEARCH_IMAGE_RESULTS_PRIMARY_RESULTS
        } else {
            FIND_SIMILAR_RESULTS_PRIMARY_RESULTS
        }

        val searchResult = fetchFindSimilarSearchResult(
            retailerToken = retailerToken,
            parentProductToken = parentProductToken,
            imageBase64 = request.imageBase64,
            requestId = requestId,
            searchPaginationData = searchPaginationData,
            returnRetrievalAndRankingDebugInfo = request.returnDebugInfo == true,
            dataFetchIdentifiers = dataFetchIdentifiers,
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = productSurfaceContainer,
                productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
        )

        var products = searchResult.rpcProducts
        var responsePaginationData = searchResult.paginationData

        // Try fallback for impersonated users in non-production when products are empty
        val fallbackResult = parentProductToken?.let { token ->
            getFallbackBrandProductsIfEmpty(
                products = products,
                parentProductToken = token,
                paginationData = searchPaginationData,
                sessionData = sessionData,
            )
        }
        if (fallbackResult != null) {
            products = fallbackResult.products
            responsePaginationData = fallbackResult.paginationData
        }
        val postSlottingCandidateSetId = searchResult.postSlottingCandidateSetId.takeIf { fallbackResult == null }

        // Handle empty results case - still record impression request with 0 products
        if (products.isEmpty()) {
            recordRequestAndProductImpressions(
                request = request,
                dataFetchIdentifiers = dataFetchIdentifiers,
                cachedRequestId = searchResult.cachedRequestId,
                leanProductTiles = listOf(),
                brandsByToken = mapOf(),
                productSurfaceContainer = productSurfaceContainer,
                paginationData = searchPaginationData,
                imageAnchorFingerprint = imageAnchorFingerprint,
                postSlottingCandidateSetId = postSlottingCandidateSetId,
            )
            return buildEmptyPageResponse(
                requestId = requestId,
                paginationData = responsePaginationData,
            )
        }

        val disableFindSimilarAction = shouldDisableFindSimilarAction(sessionData, request.imageBase64)
        val context = SearchPageTileEnrichmentContext(
            retrievalAndRankingDebugInfo = searchResult.retrievalAndRankingDebugInfo,
            sessionData = sessionData,
            pageNumber = pageNumber,
            requestInformation = requestInformation,
            disableFindSimilarAction = disableFindSimilarAction,
        )
        // Create tile data and enrich products through the standard enrichment pipeline
        // Note: We don't pass originalQuery/englishQuery to avoid setting findSimilarMetadata on tiles
        val tileData = SearchPageTileData.FindSimilarProductPageTileData(
            products = products.map { ProductForEnrichment.fromProto(it) },
            searchPageTileEnrichmentContext = context,
            getSimilarProductsRequest = request,
            primaryContainer = productSurfaceContainer,
        )
        val enrichedData = searchPageProductEnricher.enrichProducts(
            tileData = tileData,
            displayPage = ComponentDisplayPage.FIND_SIMILAR_PAGE,
        )

        // Consume settings recorded during enrichment and merge with search response settings
        val layoutSettings = productTileGridSettings.consume().mapToSet { it.name }
        val combinedSettingsToAssignOnView = searchResult.settingsToAssignOnView.toSet() + layoutSettings

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        val leanProductTiles = enrichedData.leanProductTileByContainer[ContainerName.MAIN_SEARCH].orEmpty()
        val brandsByToken = enrichedData.brandByContainer[ContainerName.MAIN_SEARCH].orEmpty()

        val tileComponents = searchPageSDUIComponentHelpers.buildProductTileComponents(
            renderableTileAdaptor = searchPageSDUIComponentHelpers.getRenderableTileAdaptorOrNull(),
            leanProductTiles = leanProductTiles,
            brandsByToken = brandsByToken,
            numTilesRequiredForInteractivity = searchPageSDUIComponentHelpers.getNumTilesRequiredForInteractivity(
                requestInformation = requestInformation,
                isBrandSearchPresent = false,
            ),
            settingsToAssignOnFirstProductView = combinedSettingsToAssignOnView,
            requestId = requestId,
            urlFactory = urlFactory,
            container = productSurfaceContainer,
            startIndex = 0,
            isFirstPage = pageNumber == 1L,
        )

        val isGridImmersionEnabled = sessionData?.let { RetailerSessionData.fromSessionData(it) }?.let { data ->
            settings.get(data, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        } ?: false

        // Build header components for page 1 (above-filter layout from template)
        val headerResult = if (pageNumber == 1L && parentProductToken != null) {
            buildFindSimilarHeaderComponents(
                request = request,
                parentProductToken = parentProductToken,
                requestId = requestId,
                isMobileApp = requestInformation.isMobileApp,
                isGridImmersionEnabled = isGridImmersionEnabled,
            )
        } else {
            FindSimilarHeaderComponentsResult(
                components = listOf(),
                headerProductTileForImpressions = null,
                headerBrandForImpressions = null,
            )
        }
        val headerComponents = headerResult.components

        val pageLayoutConfig = pageTemplate.template.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = headerComponents.ifEmpty { null },
            components = tileComponents,
        )
        val aboveFilterLayoutConfig = pageLayoutConfig.aboveFilterLayoutConfig

        // Record request and product tile impressions
        recordRequestAndProductImpressions(
            request = request,
            dataFetchIdentifiers = dataFetchIdentifiers,
            cachedRequestId = searchResult.cachedRequestId,
            leanProductTiles = leanProductTiles,
            brandsByToken = brandsByToken.mapKeys { it.key.id },
            productSurfaceContainer = productSurfaceContainer,
            paginationData = searchPaginationData,
            headerProductTile = headerResult.headerProductTileForImpressions,
            headerBrand = headerResult.headerBrandForImpressions,
            imageAnchorFingerprint = imageAnchorFingerprint,
            postSlottingCandidateSetId = postSlottingCandidateSetId,
        )

        val aboveFilterBarLayoutComponents = if (headerComponents.isNotEmpty() && aboveFilterLayoutConfig != null) {
            LayoutComponents(
                components = headerComponents,
                layout = SDUISectionFactory.createFlowLayout(
                    columnSpacing = ProductListingGridStyleResolver.columnSpacing(isGridImmersionEnabled),
                    rowSpacing = ResponsiveSpacing.none,
                    responsiveComponentLayoutConfigs = aboveFilterLayoutConfig,
                ),
            )
        } else {
            null
        }

        return GetSimilarProductsResponse(
            paginationData = responsePaginationData,
            layoutComponents = LayoutComponents(
                components = tileComponents,
                layout = SDUISectionFactory.createFlowLayout(
                    columnSpacing = ProductListingGridStyleResolver.columnSpacing(isGridImmersionEnabled),
                    rowSpacing = ProductListingGridStyleResolver.rowSpacing(isGridImmersionEnabled),
                    responsiveComponentLayoutConfigs = pageLayoutConfig.layoutConfig,
                ),
            ),
            aboveFilterBarLayoutComponents = aboveFilterBarLayoutComponents,
            retrievalDebugInfoQueries = searchResult.retrievalAndRankingDebugInfo
                ?.retrievalDebugInfo
                ?.queries
                .orEmpty(),
        )
    }

    private fun recordRequestAndProductImpressions(
        request: GetSimilarProductsRequest,
        dataFetchIdentifiers: DataFetchIdentifiers,
        cachedRequestId: String?,
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<String, LeanProductTile.Brand>,
        productSurfaceContainer: ProductSurfaceContainer,
        paginationData: RequestPaginationData,
        headerProductTile: LeanProductTile? = null,
        headerBrand: LeanProductTile.Brand? = null,
        imageAnchorFingerprint: String? = null,
        postSlottingCandidateSetId: String? = null,
    ) {
        val headerProductSurfaceContainer = FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER
        // No variant for this container
        val productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY

        val componentContainerData = if (headerProductTile != null) {
            listOf(
                ComponentContainerData.forProduct(productSurfaceContainer, productContainerVariant),
                ComponentContainerData.forProduct(headerProductSurfaceContainer, productContainerVariant),
            )
        } else {
            listOf(ComponentContainerData.forProduct(productSurfaceContainer, productContainerVariant))
        }

        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = requestForImpressionRecording(request, imageAnchorFingerprint, paginationData),
            path = FIND_SIMILAR_IMPRESSION_PATH,
            requestId = dataFetchIdentifiers.rootDataFetchId,
            cachedRequestId = cachedRequestId,
            componentContainerData = componentContainerData,
            rootDataFetchId = dataFetchIdentifiers.rootDataFetchId,
            serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
        )

        // Primary results
        val postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetId
            ?.let { candidateSetId ->
                leanProductTiles.mapNotNull { it.product?.impressionId }.associateWith { candidateSetId }
            }
            .orEmpty()

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = productSurfaceContainer.name,
            tiles = leanProductTiles,
            brandsByToken = brandsByToken,
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
        )

        // Header tile (if present) - use a dedicated product tile container name, with empty variant.
        if (headerProductTile != null) {
            val headerBrandsByTokenForImpressions = headerBrand?.let { brand ->
                mapOf(brand.token.toString() to brand)
            } ?: mapOf()
            val headerImpressionId = headerProductTile.product?.impressionId
            val headerPostSlottingCandidateSetIdByImpressionId =
                if (headerImpressionId != null && postSlottingCandidateSetId != null) {
                    mapOf(headerImpressionId to postSlottingCandidateSetId)
                } else {
                    mapOf()
                }

            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = impressionRequest,
                containerName = headerProductSurfaceContainer.name,
                tiles = listOf(headerProductTile),
                brandsByToken = headerBrandsByTokenForImpressions,
                productSurfaceContainer = headerProductSurfaceContainer,
                productContainerVariant = productContainerVariant,
                postSlottingCandidateSetIdByImpressionId = headerPostSlottingCandidateSetIdByImpressionId,
            )
        }
    }

    /**
     * Replaces [GetSimilarProductsRequest.imageBase64] with the Murmur3 fingerprint (S3 key) before
     * persisting the request on impression records, avoiding large payloads in logging pipelines
     * while still retaining a stable identifier for the image.
     *
     * Also stamps the server-resolved [RequestPaginationData] on the recorded request: page size is
     * server defined and absent from the inbound request, and downstream impression analytics needs
     * it to derive absolute position across pages.
     */
    private fun requestForImpressionRecording(
        request: GetSimilarProductsRequest,
        imageAnchorFingerprint: String?,
        paginationData: RequestPaginationData,
    ): GetSimilarProductsRequest {
        val requestWithPaginationData = request.copy(paginationData = paginationData)
        return if (request.imageBase64 != null) {
            requestWithPaginationData.copy(imageBase64 = imageAnchorFingerprint)
        } else {
            requestWithPaginationData
        }
    }

    /**
     * Builds the header components for the find similar page.
     *
     * For web: Returns both a HeaderComponent ("Similar products") and a header-style product tile (parent product info)
     * For mobile: Returns only the header-style product tile (parent product info)
     */
    private fun buildFindSimilarHeaderComponents(
        request: GetSimilarProductsRequest,
        parentProductToken: Token<PRODUCT>,
        requestId: String,
        isMobileApp: Boolean,
        isGridImmersionEnabled: Boolean,
    ): FindSimilarHeaderComponentsResult {
        // Fetch the parent product data as a LeanProductTile
        val parentProductTilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTilesFromTokens(
            productTokens = listOf(parentProductToken),
            renderingConfig = LegacyRenderingConfig.DISCOVER,
            displayPage = ComponentDisplayPage.FIND_SIMILAR_PAGE,
        )
        val parentProductTile = parentProductTilesWithBrands.products[LegacyRenderingConfig.DISCOVER].orEmpty().firstOrNull()
            ?: return FindSimilarHeaderComponentsResult(
                components = listOf(),
                headerProductTileForImpressions = null,
                headerBrandForImpressions = null,
            )
        val parentBrand = parentProductTile.product?.brandToken?.let { parentProductTilesWithBrands.brands[it] }

        val components = mutableListOf<Component>()

        // Web clients: Add "Similar products" header
        if (!isMobileApp) {
            val headerComponent = if (searchPageSDUIComponentHelpers.shouldUseHeaderCommunityComponent()) {
                Component(
                    id = generateLayoutID(),
                    style = ComponentStyle(
                        topSpacing = Spacing.L,
                        contentWidth = ContentWidth.DESKTOP_XLARGE,
                    ),
                    isRequiredForInteractivity = false,
                    headerCommunityComponent = SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                        title = SDUITextFactory.createSDUIText(
                            content = stringTranslator.get(FIND_SIMILAR_HEADER_TRANSLATION_KEY),
                            type = TextStyleType.PAGE_HEADER,
                            color = ColorTokenKey.CORE_TEXT_PRIMARY,
                        ),
                    ),
                    loggingData = ComponentLoggingData(
                        componentType = HeaderCommunityComponent::class.jvmName,
                        componentName = FIND_SIMILAR_HEADER_COMPONENT_NAME,
                        requestId = requestId,
                        componentContainerDefinition = null,
                    ),
                )
            } else {
                SDUIHeaderComponentFactory.buildComponent(
                    componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                        verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                            topSpacing = Spacing.L,
                        ),
                        contentWidth = ContentWidth.DESKTOP_XLARGE,
                    ),
                    titleElement = SDUITextFactory.createSDUIText(
                        content = stringTranslator.get(FIND_SIMILAR_HEADER_TRANSLATION_KEY),
                        type = TextStyleType.PAGE_HEADER,
                        color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    ),
                    loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                        componentName = FIND_SIMILAR_HEADER_COMPONENT_NAME,
                        requestId = requestId,
                        requiredForPageLoadAnalytics = false,
                        componentContainerData = null,
                        componentInstanceIdentifier = null,
                    ),
                )
            }
            components.add(headerComponent)
        }

        // Both web and mobile: Add parent product banner
        val banner = similarProductsBannerBuilder.build(
            leanProductTile = parentProductTile,
            brand = parentBrand,
            requestId = requestId,
            isMobileApp = isMobileApp,
            impressionId = request.parentImpressionId,
            parentQuery = request.parentQuery,
            renderableTileAdaptor = searchPageSDUIComponentHelpers.getRenderableTileAdaptorOrNull(),
        )
            ?: return FindSimilarHeaderComponentsResult(
                components = components,
                headerProductTileForImpressions = null,
                headerBrandForImpressions = null,
            )
        val bannerWrapper = SDUIComponentContainerFactory.createContainer(
            componentType = TileWrapperComponent::class.java.simpleName,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(
                        tabletAndAbove = if (!isMobileApp) Spacing.XS else Spacing.S,
                        mobileAndAbove = Spacing.S,
                    ),
                    responsiveBottomSpacing = ResponsiveSpacing(
                        mobileAndAbove = Spacing.S,
                        tabletAndAbove = Spacing.R,
                        desktopAndAbove = Spacing.L,
                    ),
                ),
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    responsiveHorizontalSpacing = if (isGridImmersionEnabled) {
                        ResponsiveSpacing(mobileAndAbove = Spacing.R)
                    } else {
                        ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
                    },
                ),
                contentWidth = ContentWidth.DESKTOP_XLARGE,
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = FIND_SIMILAR_BANNER_COMPONENT_NAME,
                requestId = requestId,
                requiredForPageLoadAnalytics = false,
                componentContainerData = ComponentContainerData.forProduct(
                    productSurfaceContainer = FIND_SIMILAR_RESULTS_PARENT_PRODUCT_BANNER,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
                componentInstanceIdentifier = parentProductToken.id,
            ),
        ).copy(tileWrapperComponent = banner)
        components.add(bannerWrapper)

        return FindSimilarHeaderComponentsResult(
            components = components,
            headerProductTileForImpressions = parentProductTile,
            headerBrandForImpressions = parentBrand,
        )
    }

    private fun shouldDisableFindSimilarAction(sessionData: SessionData?, imageBase64: String?): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return true

        return if (imageBase64 != null) {
            false
        } else {
            !settings.getAndRecordAssignment(retailerSessionData, FIND_SIMILAR_ON_FIND_SIMILAR_PAGE_260203)
        }
    }

    /**
     * Builds a response for empty results with just a simple message.
     * No header title or product info banner is shown.
     */
    private fun buildEmptyPageResponse(
        requestId: String,
        paginationData: PaginationData?,
    ): GetSimilarProductsResponse {
        val emptyPageComponent = buildEmptyPageComponent(requestId)
        val emptyPageTemplate = pageTemplateSelector.getEmptyTemplate(pageNumber = 1)
        val pageLayoutConfig = emptyPageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = listOf(emptyPageComponent),
        )

        return GetSimilarProductsResponse(
            paginationData = paginationData,
            layoutComponents = LayoutComponents(
                components = listOf(emptyPageComponent),
                layout = SDUISectionFactory.createFlowLayout(
                    columnSpacing = ProductListingGridStyleResolver.columnSpacing(isGridImmersionEnabled = false),
                    responsiveComponentLayoutConfigs = pageLayoutConfig.layoutConfig,
                ),
            ),
        )
    }

    /**
     * Builds an empty page header component using NoResultsHeaderComponentBuilder.
     */
    private fun buildEmptyPageComponent(requestId: String): Component {
        return NoResultsHeaderComponentBuilder.buildNoResultsHeader(
            titleText = stringTranslator.get(FIND_SIMILAR_EMPTY_PAGE_TITLE_TRANSLATION_KEY),
            subTitleText = stringTranslator.get(FIND_SIMILAR_EMPTY_PAGE_SUBTITLE_TRANSLATION_KEY),
            requestId = requestId,
            settingsToAssignOnNoResults = setOf(),
            useHeaderCommunityComponent = searchPageSDUIComponentHelpers.shouldUseHeaderCommunityComponent(),
            sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
        )
    }

    /**
     * Fallback to return all products from the parent product's brand when similar products is empty.
     * Only activates for impersonated users in non-production environments.
     *
     * @return FallbackResult with products and pagination data, or null if no fallback is needed
     */
    private fun getFallbackBrandProductsIfEmpty(
        products: List<RpcProductProto>,
        parentProductToken: Token<PRODUCT>,
        paginationData: RequestPaginationData,
        sessionData: SessionData?,
    ): FallbackResult? {
        // Enable fallback only for impersonated users in non-production
        if (env.isProduction || sessionData?.isEmployeeImpersonating != true) {
            return null
        }
        if (products.isNotEmpty()) {
            return null
        }

        // Get the brand token from the parent product
        val layoutProduct = layoutEntitiesProvider.getLayoutProduct(parentProductToken)
        val brandToken = layoutProduct.brandToken?.toToken<BRAND>() ?: return null

        // Fetch products from the brand with proper pagination
        val brandProductsResponse = searchBrandProductsClient.searchBrandProducts(
            caller = Caller.FIND_SIMILAR_PAGE,
            brandToken = brandToken,
            paginationData = SearchRequestPaginationData(
                pageNumber = paginationData.pageNumber!!,
                pageSize = paginationData.pageSize!!,
            ),
        )

        val brandProductTokens = brandProductsResponse.productTokens
        if (brandProductTokens.isEmpty()) {
            return null
        }

        return FallbackResult(
            products = brandProductTokens.map { token ->
                RpcProductProto(token = token.id)
            },
            paginationData = brandProductsResponse.paginationData.toPaginationData(),
        )
    }

    private data class FallbackResult(
        val products: List<RpcProductProto>,
        val paginationData: PaginationData?,
    )
}
