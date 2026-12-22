package com.faire.layout.actions.seo

import com.faire.LocaleKeyUtils
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.content.GetArticleMetadataPageByCategoryRequest
import com.faire.layout.content.GetArticleMetadataPageRequest
import com.faire.layout.content.GetArticleMetadataPageResponse
import com.faire.layout.content.GetArticleRequest
import com.faire.layout.content.GetArticleResponse
import com.faire.layout.content.GetCategoryContentModulesRequest
import com.faire.layout.content.GetCategoryContentModulesResponse
import com.faire.layout.content_modules.AeoContentService
import com.faire.seo.support.NormalizedLocaleStringResolver
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.SEO)
@OpenForTesting
internal class AeoContentAction @Inject constructor(
    private val localeKeyUtils: LocaleKeyUtils,
    private val aeoContentService: AeoContentService,
) : WebAction {
    @Post("/api/v3/layout/aeo/category/content-modules")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowPublic = true)
    @LogRequest
    /**
     * [GetCategoryContentModulesRequest.navigationPathIdentifier] is the category navigation tree key
     * (pipe-delimited segments), not the same as other "path" identifiers elsewhere in the API.
     */
    fun getCategoryContentModules(
        @RequestBody request: GetCategoryContentModulesRequest,
    ): GetCategoryContentModulesResponse {
        val navigationPathIdentifier = requireRequestNotNull(request.navigationPathIdentifier) {
            "Missing navigationPathIdentifier"
        }

        return GetCategoryContentModulesResponse(
            contentModules = aeoContentService.getContentModules(
                categoryPathIdentifier = navigationPathIdentifier,
                localeKey = localeKeyUtils.getSEOLocaleKey(),
            ),
        )
    }

    @Post("/api/v3/layout/aeo/article/content-modules")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowPublic = true)
    @LogRequest
    /**
     * [GetArticleRequest.urlIdentifier] is the path suffix of the article URL after `/hub`, e.g.
     * `/home-decor/bath/candle-colors/buying-guide-trends` for
     * `https://www.faire.com/hub/home-decor/bath/candle-colors/buying-guide-trends`.
     */
    fun getArticle(
        @RequestBody request: GetArticleRequest,
    ): GetArticleResponse {
        val urlIdentifier = requireRequestNotNull(request.urlIdentifier) {
            "Missing urlIdentifier"
        }
        val localeKey = localeKeyUtils.getSEOLocaleKey()

        val article = aeoContentService.getArticle(
            urlIdentifier = urlIdentifier,
            localeKey = localeKey,
        ) ?: throw notFound(
            message = "No article found for urlIdentifier=$urlIdentifier, " +
                "localeKey=${localeKey.toLocaleId()} (fallback ${NormalizedLocaleStringResolver.DEFAULT_LOCALE})",
        )

        return GetArticleResponse(article = article)
    }

    @Post("/api/v3/layout/aeo/article-metadata/page")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowPublic = true)
    @LogRequest
    /**
     * Returns a page of [com.faire.layout.content.ArticleMetadata] for every article available at the caller's SEO
     * locale, alongside the largest page number that the backend can serve for the same query.
     */
    fun getArticleMetadataPage(
        @RequestBody request: GetArticleMetadataPageRequest,
    ): GetArticleMetadataPageResponse {
        val pageNumber = requireRequestNotNull(request.pageNumber) {
            "Missing pageNumber"
        }
        requireRequest(pageNumber >= 1) {
            "pageNumber must be >= 1, got $pageNumber"
        }

        val pageOfArticleMetadata = aeoContentService.getArticleMetadataPage(
            pageNumber = pageNumber,
            localeKey = localeKeyUtils.getSEOLocaleKey(),
        )
        return GetArticleMetadataPageResponse(
            articleMetadata = pageOfArticleMetadata.articleMetadata,
            maxPageNumber = pageOfArticleMetadata.maxPageNumber,
        )
    }

    @Post("/api/v3/layout/aeo/article-metadata/page-by-category")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowPublic = true)
    @LogRequest
    /**
     * Returns a page of [com.faire.layout.content.ArticleMetadata] filtered by [GetArticleMetadataPageByCategoryRequest.category]
     * at the caller's SEO locale, alongside the largest page number that the backend can serve for the same query.
     */
    fun getArticleMetadataPageByCategory(
        @RequestBody request: GetArticleMetadataPageByCategoryRequest,
    ): GetArticleMetadataPageResponse {
        val pageNumber = requireRequestNotNull(request.pageNumber) {
            "Missing pageNumber"
        }
        requireRequest(pageNumber >= 1) {
            "pageNumber must be >= 1, got $pageNumber"
        }
        val category = requireRequestNotNull(request.category) {
            "Missing category"
        }

        val pageOfArticleMetadata = aeoContentService.getArticleMetadataPageByCategory(
            pageNumber = pageNumber,
            category = category,
            localeKey = localeKeyUtils.getSEOLocaleKey(),
        )
        return GetArticleMetadataPageResponse(
            articleMetadata = pageOfArticleMetadata.articleMetadata,
            maxPageNumber = pageOfArticleMetadata.maxPageNumber,
        )
    }
}
