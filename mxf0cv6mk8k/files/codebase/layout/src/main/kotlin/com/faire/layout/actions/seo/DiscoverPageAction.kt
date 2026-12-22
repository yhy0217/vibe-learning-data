package com.faire.layout.actions.seo

import com.faire.address.Country
import com.faire.api.DarkReads
import com.faire.common.toMap
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.session.UserSessionLocation
import com.faire.events.ComponentContainerData
import com.faire.events.DataFetchIdentifiers
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandTokenSearchQueryResolver
import com.faire.layout.discover_page.DiscoverPageLayoutCompiler
import com.faire.layout.discover_page.LoggedOutDiscoverLayoutRenderableProductTiles
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Companion.GLOBAL
import com.faire.localization.LocaleKey
import com.faire.misk.PathParamUrlDecoded
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.DiscoverPageFilteredSectionsRequest
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.proto.languages.Language
import com.faire.proto.layout.DiscoverPageAiContent
import com.faire.proto.seo.DiscoverPageAIContentResponse
import com.faire.proto.seo.GetDiscoverPageAiDescriptionResponse
import com.faire.seo.SeoKeywordService
import com.faire.seo.SeoUrlUtilities
import com.faire.seo.producers.FilteredProductGridsProducerGraph
import com.faire.seo.support.CanonicalUrlConstants.Companion.PAGE_PARAM
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import com.google.common.net.HttpHeaders
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

@Singleton
@TagProductArea(ProductArea.SEO)
@OpenForTesting
internal class DiscoverPageAction @Inject constructor(
    @CurrentUser private val actionScopedLocaleKey: ActionScoped<LocaleKey>,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    private val seoUrlUtilities: SeoUrlUtilities,
    private val seoKeywordService: SeoKeywordService,
    private val discoverPageLayoutCompiler: DiscoverPageLayoutCompiler,
    private val brandTokenSearchQueryResolver: BrandTokenSearchQueryResolver,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val filteredProductGridsProducerGraph: FilteredProductGridsProducerGraph,
    private val impressionsRecorder: ImpressionsRecorder,
    private val sessionDataProvider: SessionDataProvider,
    private val loggedOutDiscoverLayoutRenderableProductTiles: LoggedOutDiscoverLayoutRenderableProductTiles,
) : WebAction {
    @Get("/api/v3/layout/discover-page-ai-content/{query}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    fun discoverPageAIContent(
        @PathParamUrlDecoded("query") query: String,
    ): DiscoverPageAIContentResponse {
        // Decode percent-encoded query parameters (e.g., "candy%20candle" -> "candy candle")
        val decodedQuery = URLDecoder.decode(query, StandardCharsets.UTF_8)
        val normalizedQuery = seoUrlUtilities.normalizeSearchTerm(decodedQuery)

        val country = userSessionLocationProvider.get().country ?: Country.USA
        val language = actionScopedLocaleKey.get().language

        // Starting with english first.
        if (language != Language.ENG) {
            return DiscoverPageAIContentResponse()
        }

        // Fetch AI content from table - try both decoded and normalized query
        val content = fetchAiContent(normalizedQuery, decodedQuery)
        val additionalContent = fetchAiDescriptionContent(
            country = country,
            normalizedQuery = normalizedQuery,
            decodedQuery = decodedQuery,
        )

        if (content.isNotEmpty() || additionalContent.isNotEmpty()) {
            // First match by the country
            // otherwise fall back to whatever we have if we have AI content for a given query.
            // Sort fallback by country for consistent results.
            val matchedAiContent = content.firstOrNull {
                it.country == country.toString()
            } ?: content.sortedBy { it.country }.firstOrNull()
            val matchedAiDescriptionContent = additionalContent.firstOrNull()

            return DiscoverPageAIContentResponse(
                subCopy = matchedAiContent?.subCopy,
                relatedSearchesIntro = removeTrailingPeriod(matchedAiContent?.relatedSearchesIntro),
                featuredBrandsIntro = removeTrailingPeriod(matchedAiContent?.featuredBrandsIntro),
                moreToExploreIntro = removeTrailingPeriod(matchedAiContent?.moreToExploreIntro),
                filteredSectionHeader1 = removeTrailingPeriod(matchedAiContent?.filteredSectionHeader1),
                filteredSectionHeader2 = removeTrailingPeriod(matchedAiContent?.filteredSectionHeader2),
                filteredKey1 = matchedAiContent?.filteredKey1,
                filteredKey2 = matchedAiContent?.filteredKey2,
                simpleDescription = matchedAiDescriptionContent?.simpleDescription,
                valueProps1 = matchedAiDescriptionContent?.valueProps1,
                valueProps2 = matchedAiDescriptionContent?.valueProps2,
                valueProps3 = matchedAiDescriptionContent?.valueProps3,
            )
        }

        return DiscoverPageAIContentResponse()
    }

    private fun fetchAiContent(normalizedQuery: String, decodedQuery: String): List<DiscoverPageAiContent> {
        val localeKey = LocaleKey(Country.USA, Language.ENG)
        val result = seoKeywordService.getDiscoverPageAiContent(localeKey, normalizedQuery)
            ?: seoKeywordService.getDiscoverPageAiContent(localeKey, decodedQuery)

        return result?.let { content ->
            listOf(
                DiscoverPageAiContent(
                    subCopy = content.subCopy,
                    relatedSearchesIntro = content.relatedSearchesIntro,
                    featuredBrandsIntro = content.featuredBrandsIntro,
                    moreToExploreIntro = content.moreToExploreIntro,
                    filteredSectionHeader1 = content.filteredSectionHeader1,
                    filteredSectionHeader2 = content.filteredSectionHeader2,
                    filteredKey1 = content.filteredKey1,
                    filteredKey2 = content.filteredKey2,
                    country = Country.USA.toString(),
                ),
            )
        } ?: listOf()
    }

    private fun fetchAiDescriptionContent(
        country: Country,
        normalizedQuery: String,
        decodedQuery: String,
    ): List<GetDiscoverPageAiDescriptionResponse> {
        val localeKey = LocaleKey(country, Language.ENG)
        val result = seoKeywordService.getDiscoverPageAiDescription(localeKey = localeKey, query = normalizedQuery)
            ?: seoKeywordService.getDiscoverPageAiDescription(localeKey = localeKey, query = decodedQuery)
        return listOfNotNull(result)
    }

    private fun removeTrailingPeriod(text: String?): String? {
        return text?.removeSuffix(".")
    }

    private fun resolveDiscoverPageRequest(request: DiscoverPageLayoutRequest): DiscoverPageLayoutRequest {
        val brandToken = request.brandToken ?: return request
        if (request.query != null) return request
        return request.copy(query = brandTokenSearchQueryResolver.getQuery(brandToken))
    }

    @Get("/api/v3/layout/discover-page")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DarkReads
    @DoNotLogRequest
    fun apiGetDiscoverPageSDUI(
        @QueryParam("query") query: String?,
        @QueryParam("featuredProductToken") featuredProductToken: String?,
        @QueryParam("filter_keys") filterKeys: List<String>?,
        @QueryParam("layoutElementsDataLimit") layoutElementsDataLimit: Int?,
        @QueryParam("brandToken") brandToken: String?,
    ): ViewLayout {
        val request = resolveDiscoverPageRequest(
            DiscoverPageLayoutRequest(
                query = query,
                featuredProductToken = featuredProductToken,
                filterKeys = filterKeys ?: listOf(),
                layoutElementsDataLimit = layoutElementsDataLimit,
                brandToken = brandToken,
            ),
        )
        val dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest()
        return discoverPageLayoutCompiler.getSDUIPage(
            identifier = GLOBAL,
            request = request,
            requestId = dataFetchIdentifiers.rootDataFetchId,
            dataFetchIdentifiers = dataFetchIdentifiers,
        )
    }

    @Post("/api/v3/layout/discover-page")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    fun apiGetDiscoverPageLayout(
        @RequestBody request: DiscoverPageLayoutRequest,
    ): DiscoverPageLayoutResponse {
        val resolvedRequest = resolveDiscoverPageRequest(request)
        val dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest()
        val requestId = dataFetchIdentifiers.rootDataFetchId
        val layoutElements = discoverPageLayoutCompiler.getLayoutElements(
            requestId = requestId,
            request = resolvedRequest,
            dataFetchIdentifiers = dataFetchIdentifiers,
        )
        val response = DiscoverPageLayoutResponse(
            layoutElements = layoutElements,
            requestId = requestId,
        )
        if (request.includeRenderableProductTiles != true) return response
        val sessionData = sessionDataProvider.get() ?: return response
        return response.copy(
            layoutElements = loggedOutDiscoverLayoutRenderableProductTiles.withRenderableProductTiles(
                layoutElements = layoutElements,
                sessionData = sessionData,
            ),
        )
    }

    @Post("/api/v3/layout/discover-page/filtered-sections")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    fun apiGetDiscoverPageFilteredSections(
        @RequestBody request: DiscoverPageFilteredSectionsRequest,
    ): DiscoverPageFilteredSectionsResponse {
        if (!request.filters.isNullOrEmpty()) {
            return DiscoverPageFilteredSectionsResponse()
        }

        val referrer = requestInformationProvider.getIfInScope()?.getHeader(HttpHeaders.REFERER)
        if (referrer != null && getPageQueryFromUrl(referrer) != null) {
            return DiscoverPageFilteredSectionsResponse()
        }

        val query = request.query
        if (query == null) {
            return DiscoverPageFilteredSectionsResponse()
        }

        val filterSections = seoKeywordService.getFilterSections(query)
        if (filterSections == null) {
            return DiscoverPageFilteredSectionsResponse()
        }

        val dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest()
        val filteredProductGrids = filteredProductGridsProducerGraph.produce(
            query = query,
            relatedFilterKeys = listOf(filterSections.firstRelatedFilterKey, filterSections.secondRelatedFilterKey),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        val impressionsPath = "/api/v3/layout/discover-page/filtered-sections"
        val requestId = dataFetchIdentifiers.rootDataFetchId

        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = null,
            path = impressionsPath,
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = request.productContainerDefinition?.productSurfaceContainer,
                    productContainerVariant = request.productContainerDefinition?.productContainerVariant,
                ),
            ),
            rootDataFetchId = dataFetchIdentifiers.rootDataFetchId,
            serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
        )

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = null,
            tiles = filteredProductGrids.flatMap { it.productTiles },
            brandsByToken = filteredProductGrids.flatMap { it.brandByToken.entries }.toMap(),
            productSurfaceContainer = request.productContainerDefinition?.productSurfaceContainer,
            productContainerVariant = request.productContainerDefinition?.productContainerVariant,
        )

        val response = DiscoverPageFilteredSectionsResponse(
            filteredProductGrids = filteredProductGrids,
            requestId = requestId,
        )
        if (request.includeRenderableProductTiles != true) return response
        val sessionData = sessionDataProvider.get() ?: return response
        return loggedOutDiscoverLayoutRenderableProductTiles.withRenderableProductTiles(
            response = response,
            sessionData = sessionData,
        )
    }

    private fun getPageQueryFromUrl(url: String): String? {
        // Extract query parameters regardless of URL scheme (http, https, android-app, etc.)
        val queryStart = url.indexOf('?')
        if (queryStart == -1) return null

        val queryString = url.substring(queryStart + 1)
        return queryString.split('&')
            .firstOrNull { it.startsWith("$PAGE_PARAM=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotEmpty() }
    }
}
