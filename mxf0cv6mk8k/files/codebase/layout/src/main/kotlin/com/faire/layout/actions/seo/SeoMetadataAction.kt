package com.faire.layout.actions.seo

import com.faire.LocaleKeyUtils
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.NotFoundException
import com.faire.api.QueryParamSpec
import com.faire.api.QueryParams
import com.faire.api.requireRequest
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toTokenOrNull
import com.faire.core.cache.WireAdapter
import com.faire.core.home.OpenGraphMetadataClass.Companion.DEFAULT_TITLE_KEY
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.content_modules.AeoContentService
import com.faire.layout.logged_out_store_type_page.GoogleStoreTypeSlugResolver
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.seo.SEOMetaDataResponse
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.languages.Language.ENG
import com.faire.seo.SeoMetadataService
import com.faire.seo.metrics.MetadataEndpointSurface
import com.faire.seo.metrics.RobotMetaTagPageType
import com.faire.seo.metrics.SeoMetricUtils
import com.faire.seo.support.CoreSeoSettings.ENABLE_STORE_TYPE_PAGES_260428
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val MAX_STORE_TYPE_SLUG_LENGTH = 128

@Singleton
@TagProductArea(ProductArea.SEO)
@OpenForTesting
internal class SeoMetadataAction @Inject constructor(
    private val seoMetadataService: SeoMetadataService,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val stringTranslator: StringTranslator,
    private val sessionDataProvider: SessionDataProvider,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val aeoContentService: AeoContentService,
    private val localeKeyUtils: LocaleKeyUtils,
    private val googleStoreTypeSlugResolver: GoogleStoreTypeSlugResolver,
    private val settings: Settings,
) : WebAction {
    @Get("/api/v3/layout/product/metadata/{productToken}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getProductMetaData(
        @PathParam("productToken") rawProductToken: String,
    ): SEOMetaDataResponse {
        val productToken = rawProductToken.toTokenOrNull<PRODUCT>() ?: throw badRequest("Invalid productToken format")
        val response = seoMetadataService.getProductMetaData(productToken)
        return recordMetadataTitleSignal(
            response,
            RobotMetaTagPageType.PRODUCT,
            mapOf(
                LogMetadataKeys.PRODUCT_TOKEN to productToken.id,
                CustomLogDetails.key("localeKey") to localeKeyProvider.get().toLocaleId(),
            ),
        )
    }

    @Get("/api/v3/layout/brand/metadata/{brandToken}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getBrandMetaData(
        @PathParam("brandToken") rawBrandToken: String,
    ): SEOMetaDataResponse {
        val brandToken = rawBrandToken.toTokenOrNull<BRAND>() ?: throw badRequest("Invalid brandToken format")
        val brand = try {
            transactor.callReplicaReadOnly { session ->
                wireAdapter.toWire(BrandQueries.findByToken(session, brandToken))
            }
        } catch (_: NotFoundException) {
            throw notFound(brandToken)
        }
        val response = seoMetadataService.getBrandMetaData(brandToken, brand)
        return recordMetadataTitleSignal(response, RobotMetaTagPageType.BRAND)
    }

    @Get("/api/v3/layout/search/metadata/{query}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getDiscoverMetaData(
        @PathParam("query") query: String,
    ): SEOMetaDataResponse {
        val response = seoMetadataService.getDiscoverMetaData(query)
        return recordMetadataTitleSignal(response, RobotMetaTagPageType.DISCOVER)
    }

    @Get("/api/v3/layout/category/metadata")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getCategoryMetaData(
        @QueryParam("navigationPath") navigationPath: String,
        @QueryParam("brandValue") brandValue: String?,
        @QueryParam("productType") productType: String?,
        @QueryParam("attributeName") attributeName: String?,
    ): SEOMetaDataResponse {
        return seoMetadataService.getCategoryMetaData(
            navigationPath = navigationPath,
            brandValue = brandValue,
            productType = productType,
            attributeName = attributeName,
        )
    }

    @Get("/api/v3/layout/aeo/article/metadata")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getAeoArticleMetaData(
        @QueryParam("urlIdentifier") urlIdentifier: String,
    ): SEOMetaDataResponse {
        requireRequest(urlIdentifier.isNotBlank()) { "urlIdentifier must not be blank" }
        requireRequest(urlIdentifier.startsWith("/")) { "urlIdentifier must start with '/'" }

        val metadata = aeoContentService.getArticleMetadata(urlIdentifier, localeKeyUtils.getSEOLocaleKey())
            ?: throw notFound(message = "No article metadata found for urlIdentifier=$urlIdentifier")

        val response = seoMetadataService.getAeoArticleMetaData(
            urlIdentifier = urlIdentifier,
            metaTitle = metadata.metaTitle,
            metaDescription = metadata.metaDescription,
            imageUrl = metadata.image?.url,
        )
        return recordMetadataTitleSignal(response, RobotMetaTagPageType.HUB)
    }

    @Get("/api/v3/layout/suppliers/metadata")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getSuppliersMetaData(
        @QueryParam("navigationPath") navigationPath: String,
        @QueryParam("brandValue") brandValue: String?,
    ): SEOMetaDataResponse {
        val response = seoMetadataService.getSuppliersMetaData(navigationPath, brandValue)
        return recordMetadataTitleSignal(response, RobotMetaTagPageType.SUPPLIERS)
    }

    @Get("/api/v3/layout/direct/metadata/{brandAlias}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getFaireDirectMetaData(
        @PathParam("brandAlias") brandAlias: String,
    ): SEOMetaDataResponse {
        val response = seoMetadataService.getFaireDirectMetaData(brandAlias)
        return recordMetadataTitleSignal(response, RobotMetaTagPageType.FAIRE_DIRECT)
    }

    @Get("/api/v3/layout/store-type/metadata/{storeTypeSlug}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getStoreTypeMetaData(
        @PathParam("storeTypeSlug") storeTypeSlug: String,
    ): SEOMetaDataResponse {
        // Gate behind the same feature toggle as the page route (RealStoreTypeHomeResource) so we
        // never serve indexable metadata for a URL the app would 404 while the feature is off.
        if (!settings.get(sessionDataProvider.getOrThrow(), ENABLE_STORE_TYPE_PAGES_260428)) {
            throw notFound()
        }

        // Normalize before validating so trailing whitespace doesn't trip the length check for a
        // slug the resolver would otherwise accept.
        val normalizedSlug = storeTypeSlug.trim().lowercase()
        requireRequest(normalizedSlug.isNotBlank()) { "storeTypeSlug must not be blank" }
        requireRequest(normalizedSlug.length <= MAX_STORE_TYPE_SLUG_LENGTH) {
            "storeTypeSlug exceeds maximum length"
        }

        val storeTypeDisplayName = googleStoreTypeSlugResolver.findLocalizedDisplayName(
            slug = normalizedSlug,
            localeKey = localeKeyProvider.get(),
        ) ?: throw notFound(message = "No store type found for slug=$storeTypeSlug")

        val response = seoMetadataService.getStoreTypeMetaData(
            storeTypeSlug = normalizedSlug,
            storeTypeDisplayName = storeTypeDisplayName,
        )
        return recordMetadataTitleSignal(response, RobotMetaTagPageType.STORE_TYPE)
    }

    @Get("/api/v3/layout/metadata/{page:.*}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getGeneralMetadata(
        @PathParam("page") page: String,
    ): SEOMetaDataResponse {
        val response = seoMetadataService.getGeneralMetadata(page)
        val isHomepage = page.isEmpty() || page == "/"
        return if (isHomepage) {
            response
        } else {
            recordMetadataTitleSignal(
                response,
                RobotMetaTagPageType.GENERAL,
                mapOf("page" to page),
            )
        }
    }

    private fun recordMetadataTitleSignal(
        response: SEOMetaDataResponse,
        pageType: RobotMetaTagPageType,
        debugContext: Map<String, Any?> = mapOf(),
    ): SEOMetaDataResponse {
        return SeoMetricUtils.recordMetadataTitleSignal(
            translatedGenericTitle = stringTranslator.get(DEFAULT_TITLE_KEY),
            endpointSurface = MetadataEndpointSurface.LAYOUT,
            response = response,
            pageType = pageType,
            requestLanguage = localeKeyProvider.get().language,
            isEnglish = localeKeyProvider.get().language == ENG,
            isLoggedIn = sessionDataProvider.get()?.isLoggedIn == true,
            debugContext = debugContext,
        )
    }
}
