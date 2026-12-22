package com.faire.layout.actions.trends

import com.faire.api.ApiException.Companion.notFound
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.persistence.FaireForecastQueries
import com.faire.layout.product_tiles.presentation.LegacyProductTileConverter
import com.faire.layout.server_driven_ui_converters.utils.fromLeanProductTileBrandForProductTile
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_FAIRE_FORECAST_261202
import com.faire.proto.data.BrandTile
import com.faire.proto.data.FaireForecast
import com.faire.proto.data.GetFaireForecastRequest
import com.faire.proto.data.GetFaireForecastResponse
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile
import com.faire.proto.data.Trend
import com.faire.proto.data.TrendProduct
import com.faire.proto.data.UserRole
import com.faire.proto.languages.Language
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val IMPRESSION_BASE_PATH: String = "/api/faire-forecasts/"

@Singleton
@TagProductArea(ProductArea.TRENDS)
@OpenForTesting
internal class FaireForecastApi @Inject constructor(
    @CurrentUser private val actionScopedLocaleKey: ActionScoped<LocaleKey>,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val tileService: TileService,
    private val impressionsRecorder: ImpressionsRecorder,
    private val sessionDataProvider: SessionDataProvider,
    private val legacyProductTileConverter: LegacyProductTileConverter,
) : WebAction {
    @Get("/api/faire-forecasts/{edition}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.LOW)
    @UserSession(allowedRoles = [UserRole.ALL])
    fun getForecast(
        @PathParam("edition") edition: String,
    ): GetFaireForecastResponse {
        val language = actionScopedLocaleKey.get().language

        val localizedEdition = when (language) {
            Language.FRA -> "${edition}_fr"
            Language.DEU -> "${edition}_de"
            else -> edition
        }

        // Build the request proto for impression tracking
        val request = GetFaireForecastRequest(edition = edition)

        // Step 1: Read the forecast inside a Hibernate transaction and materialize everything
        // we need (Hibernate lazy collections become unavailable after the transaction closes).
        // We build the proto with each TrendProduct.product = null and weave tiles in below.
        val (baseForecast, productTokens) = transactor.callReplicaReadOnly { session ->
            val dbForecast = FaireForecastQueries.singleByEdition(session, localizedEdition)
                ?: FaireForecastQueries.singleByEdition(session, edition)
                ?: throw notFound()

            val productTokensFromDb = dbForecast.trends.flatMap { trend ->
                trend.products.mapNotNull { it.productToken }
            }

            val forecastWithoutTiles = FaireForecast(
                title = dbForecast.title,
                token = dbForecast.token.id,
                edition = dbForecast.edition,
                forecastDescription = dbForecast.forecastDescription,
                forecastBody = dbForecast.forecastBody,
                trends = dbForecast.trends.map { dbTrend ->
                    Trend(
                        token = dbTrend.token.id,
                        title = dbTrend.title,
                        description = dbTrend.description,
                        headerImage = if (dbTrend.headerImageUrl != null) {
                            Image(
                                url = dbTrend.headerImageUrl,
                                width = dbTrend.headerImageWidth,
                                height = dbTrend.headerImageHeight,
                            )
                        } else {
                            null
                        },
                        imageCaption = dbTrend.imageCaption,
                        descriptionTitle = dbTrend.descriptionTitle,
                        descriptionBody = dbTrend.descriptionBody,
                        headlineDataTitle = dbTrend.headlineDataTitle,
                        headlineDataBody = dbTrend.headlineDataBody,
                        isActive = dbTrend.isActive,
                        quotes = dbTrend.quotes.map { wireAdapter.toWire(it) },
                        stats = dbTrend.stats.map { wireAdapter.toWire(it) },
                        images = dbTrend.images.map { wireAdapter.toWire(it) },
                        products = dbTrend.products.map { dbProduct ->
                            TrendProduct(
                                productToken = dbProduct.productToken?.id,
                                product = null,
                            )
                        },
                        statsSource = dbTrend.statsSource,
                    )
                },
            )

            forecastWithoutTiles to productTokensFromDb
        }

        // Step 2: Fetch tiles outside the transaction. TileService reads from DynamoDB for
        // PLQ content suggestions; running that inside a Hibernate transaction is blocked
        // by TransactionCheckDynamoWrapper.
        val requestId = if (productTokens.isNotEmpty()) {
            ImpressionsRecorder.generateRequestId()
        } else {
            null
        }

        val tiles = if (requestId == null) {
            ForecastTiles(legacyByToken = mapOf(), renderableByToken = mapOf())
        } else {
            fetchTiles(
                edition = edition,
                request = request,
                requestId = requestId,
                productTokens = productTokens.map { it.id },
            )
        }

        // Step 3: Inject tiles into the forecast.
        val forecast = baseForecast.copy(
            trends = baseForecast.trends.map { trend ->
                trend.copy(
                    products = trend.products.map { trendProduct ->
                        val productToken = trendProduct.productToken
                        trendProduct.copy(
                            product = productToken?.let { tiles.legacyByToken[it] },
                            renderableProduct = productToken?.let { tiles.renderableByToken[it] },
                        )
                    },
                )
            },
        )

        return GetFaireForecastResponse(
            forecast = forecast,
            requestId = requestId,
        )
    }

    private fun fetchTiles(
        edition: String,
        request: GetFaireForecastRequest,
        requestId: String,
        productTokens: List<String>,
    ): ForecastTiles {
        val results = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = productTokens,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )

        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            request = request,
            path = "$IMPRESSION_BASE_PATH$edition",
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_FORECAST_PAGE_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
        )

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = recordedImpressionRequest,
            containerName = null,
            tiles = results.productTiles,
            brandsByToken = results.brands,
            productSurfaceContainer = ProductSurfaceContainer.FAIRE_FORECAST_PAGE_PRODUCTS,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )

        val renderableTiles = legacyProductTileConverter.convertForSessionOrNull(
            tiles = results.productTiles,
            sessionData = sessionDataProvider.get(),
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_FAIRE_FORECAST_261202,
            variant = Tile.ProductTileVariant.EVALUATE_TILE,
            brand = { tile ->
                BrandTile.fromLeanProductTileBrandForProductTile(
                    brand = tile.product?.brandToken?.let { results.brands[it] },
                )
            },
        )

        val renderableByToken = renderableTiles
            ?.let { results.productTiles.map { tile -> tile.product?.token }.zip(it) }
            ?.toMap()
            .orEmpty()

        return ForecastTiles(
            legacyByToken = results.productTiles.associateBy { it.product?.token },
            renderableByToken = renderableByToken,
        )
    }

    private class ForecastTiles(
        val legacyByToken: Map<String?, LeanProductTile>,
        val renderableByToken: Map<String?, RenderableProductTile>,
    )
}
