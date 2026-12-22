package com.faire.layout.content_modules

import com.faire.api.ApiException
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.content.Article
import com.faire.layout.content.ArticleMetadata
import com.faire.layout.content.Module
import com.faire.layout.content_modules.providers.ArticleIdAndMetadata
import com.faire.layout.content_modules.providers.ContentModuleProvider
import com.faire.layout.content_modules.providers.IncompleteContentModuleException
import com.faire.localization.LocaleKey
import com.faire.seo.support.NormalizedLocaleStringResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.ceil

private val EMPTY_CONTENT_MODULES: List<Module> = listOf()

private val logger = Logger.getLogger(ProductArea.SEO)

// This defines the number of articles we show on any given page of the AEO hub homepage (used for offset pagination)
private const val ARTICLE_METADATA_PAGE_SIZE = 15

internal data class ArticleMetadataPage(
    val articleMetadata: List<ArticleMetadata>,
    val maxPageNumber: Int,
)

@Singleton
internal class AeoContentService @Inject constructor(
    private val contentModuleProvider: ContentModuleProvider,
) {
    fun getContentModules(categoryPathIdentifier: String, localeKey: LocaleKey): List<Module> {
        if (categoryPathIdentifier.isBlank()) {
            return EMPTY_CONTENT_MODULES
        }

        val contentIdentifier = "navigationPathIdentifier=$categoryPathIdentifier;locale=${localeKey.toLocaleId()}"
        return try {
            contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
                categoryPathIdentifier = categoryPathIdentifier,
                localeKey = localeKey,
            )
        } catch (e: IncompleteContentModuleException) {
            throw logAndWrapAsServerError(
                cause = e,
                message = "Failed to load category content modules for " +
                    "categoryPathIdentifier=$categoryPathIdentifier, ${localeKeyDescription(localeKey)}",
                methodName = "getContentModules",
                contentIdentifier = contentIdentifier,
            )
        } catch (e: ContentModuleParseException) {
            throw logAndWrapAsServerError(
                cause = e,
                message = "Failed to load category content modules for " +
                    "categoryPathIdentifier=$categoryPathIdentifier, ${localeKeyDescription(localeKey)}",
                methodName = "getContentModules",
                contentIdentifier = contentIdentifier,
            )
        }
    }

    fun getArticle(urlIdentifier: String, localeKey: LocaleKey): Article? {
        if (urlIdentifier.isBlank()) {
            return null
        }

        val contentIdentifier = "urlIdentifier=$urlIdentifier;locale=${localeKey.toLocaleId()}"
        return try {
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(
                urlIdentifier = urlIdentifier,
                localeKey = localeKey,
            )
        } catch (e: IncompleteContentModuleException) {
            throw logAndWrapAsServerError(
                cause = e,
                message = "Failed to load article for urlIdentifier=$urlIdentifier, " +
                    localeKeyDescription(localeKey),
                methodName = "getArticle",
                contentIdentifier = contentIdentifier,
            )
        } catch (e: ContentModuleParseException) {
            throw logAndWrapAsServerError(
                cause = e,
                message = "Failed to load article for urlIdentifier=$urlIdentifier, " +
                    localeKeyDescription(localeKey),
                methodName = "getArticle",
                contentIdentifier = contentIdentifier,
            )
        }
    }

    fun getArticleMetadata(urlIdentifier: String, localeKey: LocaleKey): ArticleMetadata? =
        loadArticleMetadata(urlIdentifier, localeKey, methodName = "getArticleMetadata")?.metadata

    /**
     * Like [getArticleMetadata], but also returns [ArticleIdAndMetadata.effectiveLocaleKey]: the locale the article is
     * actually served at, which is [LocaleKey.ENGLISH] when the article falls back to English content.
     */
    fun getArticleMetadataWithEffectiveLocale(urlIdentifier: String, localeKey: LocaleKey): ArticleIdAndMetadata? =
        loadArticleMetadata(urlIdentifier, localeKey, methodName = "getArticleMetadataWithEffectiveLocale")

    private fun loadArticleMetadata(
        urlIdentifier: String,
        localeKey: LocaleKey,
        methodName: String,
    ): ArticleIdAndMetadata? {
        if (urlIdentifier.isBlank()) {
            return null
        }

        val contentIdentifier = "urlIdentifier=$urlIdentifier;locale=${localeKey.toLocaleId()}"
        return try {
            contentModuleProvider.getArticleMetadataByUrlIdentifierAndLocale(
                urlIdentifier = urlIdentifier,
                localeKey = localeKey,
            )
        } catch (e: IncompleteContentModuleException) {
            throw logAndWrapAsServerError(
                cause = e,
                message = "Failed to load article metadata for urlIdentifier=$urlIdentifier, " +
                    localeKeyDescription(localeKey),
                methodName = methodName,
                contentIdentifier = contentIdentifier,
            )
        } catch (e: ContentModuleParseException) {
            throw logAndWrapAsServerError(
                cause = e,
                message = "Failed to load article metadata for urlIdentifier=$urlIdentifier, " +
                    localeKeyDescription(localeKey),
                methodName = methodName,
                contentIdentifier = contentIdentifier,
            )
        }
    }

    fun getArticleMetadataPage(pageNumber: Int, localeKey: LocaleKey): ArticleMetadataPage =
        fetchAndPaginateArticleMetadata(
            pageNumber = pageNumber,
            errorDescription = "pageNumber=$pageNumber, ${localeKeyDescription(localeKey)}",
            methodName = "getArticleMetadataPage",
            contentIdentifier = "page=$pageNumber;locale=${localeKey.toLocaleId()}",
            fetch = { contentModuleProvider.getArticleMetadataByLocale(localeKey = localeKey) },
        )

    fun getArticleMetadataPageByCategory(
        pageNumber: Int,
        category: String,
        localeKey: LocaleKey,
    ): ArticleMetadataPage =
        fetchAndPaginateArticleMetadata(
            pageNumber = pageNumber,
            errorDescription = "pageNumber=$pageNumber, category=$category, ${localeKeyDescription(localeKey)}",
            methodName = "getArticleMetadataPageByCategory",
            contentIdentifier = "category=$category;page=$pageNumber;locale=${localeKey.toLocaleId()}",
            fetch = {
                contentModuleProvider.getArticleMetadataByCategoryAndLocale(
                    category = category,
                    localeKey = localeKey,
                )
            },
        )

    private fun fetchAndPaginateArticleMetadata(
        pageNumber: Int,
        errorDescription: String,
        methodName: String,
        contentIdentifier: String,
        fetch: () -> List<ArticleMetadata>,
    ): ArticleMetadataPage {
        val articleMetadata = try {
            fetch()
        } catch (e: IncompleteContentModuleException) {
            throw logAndWrapAsServerError(
                cause = e,
                message = "Failed to load article metadata for $errorDescription",
                methodName = methodName,
                contentIdentifier = contentIdentifier,
            )
        } catch (e: ContentModuleParseException) {
            throw logAndWrapAsServerError(
                cause = e,
                message = "Failed to load article metadata for $errorDescription",
                methodName = methodName,
                contentIdentifier = contentIdentifier,
            )
        }
        val maxPageNumber = ceil(articleMetadata.size.toDouble() / ARTICLE_METADATA_PAGE_SIZE).toInt()
        if (pageNumber > maxPageNumber) {
            throw ApiException.notFound(
                message = "No article metadata found for pageNumber=$pageNumber " +
                    "(maxPageNumber=$maxPageNumber, $errorDescription)",
            )
        }
        val startIndex = (pageNumber - 1) * ARTICLE_METADATA_PAGE_SIZE
        val endIndex = (startIndex + ARTICLE_METADATA_PAGE_SIZE).coerceAtMost(articleMetadata.size)
        return ArticleMetadataPage(
            articleMetadata = articleMetadata.subList(startIndex, endIndex)
                .map { contentModuleProvider.withResolvedImageAndSubCategory(it) },
            maxPageNumber = maxPageNumber,
        )
    }

    private fun logAndWrapAsServerError(
        cause: Throwable,
        message: String,
        methodName: String,
        contentIdentifier: String,
    ): ApiException {
        val apiException = ApiException.serverError(message)
        logger.error(
            cause,
            message,
            mapOf(
                "aeo.service.methodName" to methodName,
                "aeo.content.identifier" to contentIdentifier,
            ),
        )
        return apiException
    }

    private fun localeKeyDescription(localeKey: LocaleKey): String =
        "localeKey=${localeKey.toLocaleId()} (fallback ${NormalizedLocaleStringResolver.DEFAULT_LOCALE})"
}
