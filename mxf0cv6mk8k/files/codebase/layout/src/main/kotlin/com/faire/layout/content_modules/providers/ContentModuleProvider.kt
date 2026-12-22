package com.faire.layout.content_modules.providers

import com.faire.api.BadRequestException
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.UrlFactory
import com.faire.core.protos.getAllImages
import com.faire.layout.content.Article
import com.faire.layout.content.ArticleMetadata
import com.faire.layout.content.Module
import com.faire.layout.content.RelatedCategory
import com.faire.layout.content_modules.ContentModuleParser
import com.faire.layout.content_modules.ModuleContentMutator
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.recommendations.search_terms.ImageQueriesProvider
import com.faire.seo.C4AndC5TopImagesDynamoProvider
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.CategoryNameConfiguration
import com.faire.seo.category_meta_tags.lowercaseWhenNotGerman
import com.faire.seo.providers.content_modules.AeoArticleUrlIdentifierToCategoryResolver
import com.faire.seo.providers.content_modules.AeoCategoryPageModuleItem
import com.faire.seo.providers.content_modules.AeoModulesForArticlesProvider
import com.faire.seo.providers.content_modules.AeoModulesForCategoryPagesProvider
import com.faire.seo.providers.content_modules.ArticleMetadataItem
import com.faire.seo.providers.content_modules.ArticleMetadataProvider
import com.faire.seo.support.NormalizedLocaleStringResolver
import com.faire.seo.support.NormalizedLocaleStringResolver.DEFAULT_LOCALE
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val HUB_PATH_PREFIX = "/hub"

// C1-C3 category nodes carry curated category images directly; C4/C5 nodes do not, so their
// representative image comes from the c4_c5_top_images table instead. Depths beyond C5 are not
// modeled and get no image.
private const val CURATED_CATEGORY_IMAGE_MAX_DEPTH = 3
private const val TOP_PRODUCT_IMAGE_MAX_DEPTH = 5

private const val RELATED_CATEGORY_CTA_STRING_KEY = "layout.aeo.related_category.cta"
private const val RELATED_CATEGORY_CTA_PLACEHOLDER = "category"

internal data class ArticleIdAndMetadata(
    val articleId: String,
    val metadata: ArticleMetadata,
    val effectiveLocaleKey: LocaleKey,
)

/**
 * Reads AEO module data from DynamoDB and assembles it into the proto messages defined in
 * `faire/layout/content_modules.proto`.
 *
 * Delegates all table access to per-table providers:
 *  - [ArticleMetadataProvider] for `layout.article_metadata`.
 *  - [AeoModulesForArticlesProvider] for `layout.aeo_modules_for_articles`.
 *  - [AeoModulesForCategoryPagesProvider] for `layout.aeo_modules_for_category_pages`.
 *
 * Parsing is performed via [ContentModuleParser]; any [com.faire.layout.content_modules.ContentModuleParseException]
 * it throws is not caught here and propagates to the caller.
 */
@Singleton
internal class ContentModuleProvider @Inject constructor(
    private val articleMetadataProvider: ArticleMetadataProvider,
    private val aeoModulesForArticlesProvider: AeoModulesForArticlesProvider,
    private val aeoModulesForCategoryPagesProvider: AeoModulesForCategoryPagesProvider,
    private val moduleContentMutator: ModuleContentMutator,
    private val categoryTreeService: CategoryTreeService,
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val c4AndC5TopImagesDynamoProvider: C4AndC5TopImagesDynamoProvider,
    private val imageQueriesProvider: ImageQueriesProvider,
    private val transactor: Transactor,
) {
    /**
     * Returns the [Article] for the given URL identifier and caller's locale, falling back to
     * [DEFAULT_LOCALE] (`en-us`) content if no metadata row exists at the caller's locale.
     */
    fun getArticleByUrlIdentifierAndLocale(urlIdentifier: String, localeKey: LocaleKey): Article? {
        // Calling getArticleMetadataByUrlIdentifierAndLocale will also validate that the urlIdentifier corresponds to
        // a valid category; returning null if not valid.
        val (articleId, metadata, effectiveLocaleKey) =
            getArticleMetadataByUrlIdentifierAndLocale(urlIdentifier, localeKey) ?: return null
        return getArticleByArticleId(
            articleId = articleId,
            metadata = metadata,
            localeKey = effectiveLocaleKey,
        )
    }

    /**
     * Returns the article id, decorated [ArticleMetadata] and the locale the article is effectively served at for the
     * given URL identifier and caller's locale, falling back to [DEFAULT_LOCALE] (`en-us`) content if no metadata row
     * exists at the caller's locale. Unlike [getArticleByUrlIdentifierAndLocale], this does not fetch the article's
     * content modules, so callers that only need metadata (e.g. SEO meta tags) avoid that extra read.
     */
    fun getArticleMetadataByUrlIdentifierAndLocale(
        urlIdentifier: String,
        localeKey: LocaleKey,
    ): ArticleIdAndMetadata? {
        val normalizedUrlIdentifier = urlIdentifier.trim()
        // An article is only served when every category segment of its urlIdentifier maps to an active
        // category node, at any depth. The unfiltered tree is used so the article is served to every
        // caller, whether or not that caller can visit the category page.
        if (!AeoArticleUrlIdentifierToCategoryResolver.isCategoryValidForUrlIdentifier(
                articleCategoryTree(),
                normalizedUrlIdentifier,
            )
        ) {
            return null
        }

        var locale = NormalizedLocaleStringResolver.toNormalizedLocaleString(localeKey)
        // Track the locale we're effectively serving the article at, so that downstream metadata
        // (e.g. the related-category CTA) renders at the same locale as the article body when we
        // fall back to en-us content.
        var effectiveLocaleKey = localeKey
        val articleMetadataItem = articleMetadataProvider.getMetadataByUrlIdentifierAndLocale(normalizedUrlIdentifier, locale)
            ?: if (locale == DEFAULT_LOCALE) {
                return null
            } else {
                locale = DEFAULT_LOCALE
                effectiveLocaleKey = LocaleKey.ENGLISH
                articleMetadataProvider.getMetadataByUrlIdentifierAndLocale(normalizedUrlIdentifier, locale)
                    ?: return null
            }
        val rowDescription = "Article metadata row for urlIdentifier $normalizedUrlIdentifier and locale $locale"
        val articleId = articleMetadataItem.articleId
            ?: throw IncompleteContentModuleException(
                "$rowDescription is missing required attribute 'article_id'.",
            )
        val rawMetadata = articleMetadataItem.metadata
            ?: throw IncompleteContentModuleException(
                "$rowDescription is missing required attribute 'metadata'.",
            )
        val metadata = withRelatedCategories(
            withArticleLinkSuffix(
                withResolvedImageAndSubCategory(ContentModuleParser.parseRawArticleMetadata(rawMetadata)),
            ),
            articleId,
            effectiveLocaleKey,
        )
        return ArticleIdAndMetadata(
            articleId = articleId,
            metadata = metadata,
            effectiveLocaleKey = effectiveLocaleKey,
        )
    }

    /**
     * Returns the parsed [ArticleMetadata] for every row at the caller's locale, falling back to
     * [DEFAULT_LOCALE] (`en-us`) if no rows exist at the caller's locale.
     */
    fun getArticleMetadataByLocale(localeKey: LocaleKey): List<ArticleMetadata> {
        return fetchAndParseArticleMetadataForAeoHubHomepage(localeKey, articleMetadataProvider::getAllMetadataByLocaleWithMax)
    }

    /**
     * Returns the parsed [ArticleMetadata] for every row matching the given [category] at the
     * caller's locale, falling back to [DEFAULT_LOCALE] (`en-us`) if no rows exist at the
     * caller's locale.
     */
    fun getArticleMetadataByCategoryAndLocale(
        category: String,
        localeKey: LocaleKey,
    ): List<ArticleMetadata> {
        val normalizedCategory = category.trim()
        return fetchAndParseArticleMetadataForAeoHubHomepage(localeKey) { locale ->
            articleMetadataProvider.getAllMetadataByCategoryAndLocaleWithMax(normalizedCategory, locale)
        }
    }

    /**
     * Returns the unique [AeoCategoryPageModuleItem.categoryPathIdentifier]s of every module in
     * `layout.aeo_modules_for_category_pages` that references the given [articleId].
     *
     * The underlying GSI uses a KEYS_ONLY projection, so only the row's primary key fields are
     * available. That is sufficient here because we only need the partition key.
     */
    fun getCategoryPathIdentifiersForArticleId(articleId: String): List<String> {
        val normalizedArticleId = articleId.trim()
        return aeoModulesForCategoryPagesProvider.getModulesByArticleId(normalizedArticleId)
            .asSequence()
            .map { item ->
                val categoryPathIdentifier = item.categoryPathIdentifier
                if (categoryPathIdentifier.isEmpty()) {
                    throw IncompleteContentModuleException(
                        "Module ${item.moduleId} for article $normalizedArticleId" +
                            " is missing required attribute 'category_path_identifier'.",
                    )
                }
                categoryPathIdentifier
            }
            .distinct()
            .toList()
    }

    /**
     * Returns the [Module]s for the given category path and caller's locale, falling back to
     * [DEFAULT_LOCALE] (`en-us`) content if no rows exist at the caller's locale. No need to validate that
     * categoryPathIdentifier corresponds to a real category since the fetch for content on that identifier is in
     * itself a check for validity. If no content is found then the categoryPathIdentifier is not valid and this
     * method returns an empty list.
     */
    fun getCategoryPageModulesByCategoryPathIdAndLocale(
        categoryPathIdentifier: String,
        localeKey: LocaleKey,
    ): List<Module> {
        val normalizedCategoryPathIdentifier = categoryPathIdentifier.trim().lowercase()
        var locale = NormalizedLocaleStringResolver.toNormalizedLocaleString(localeKey)
        var effectiveLocaleKey = localeKey
        val rawItems = aeoModulesForCategoryPagesProvider
            .getModulesByCategoryAndLocale(normalizedCategoryPathIdentifier, locale)
            .ifEmpty {
                if (locale == DEFAULT_LOCALE) {
                    return listOf()
                }
                locale = DEFAULT_LOCALE
                effectiveLocaleKey = LocaleKey.ENGLISH
                aeoModulesForCategoryPagesProvider
                    .getModulesByCategoryAndLocale(normalizedCategoryPathIdentifier, DEFAULT_LOCALE)
            }
        if (rawItems.isEmpty()) return listOf()

        val articleIdToMetadata = rawItems
            .asSequence()
            .mapNotNull { it.articleId }
            .distinct()
            .mapNotNull { articleId ->
                getArticleMetadataByArticleId(articleId)?.let { articleId to withArticleLinkSuffix(it) }
            }
            .toMap()

        return rawItems
            .asSequence()
            .map { item ->
                val rowDescription =
                    "Module ${item.moduleId} for category $normalizedCategoryPathIdentifier and locale $locale"
                val articleId = item.articleId
                    ?: throw IncompleteContentModuleException(
                        "$rowDescription is missing required attribute 'article_id'.",
                    )
                val content = item.content
                    ?: throw IncompleteContentModuleException(
                        "$rowDescription is missing required attribute 'content'.",
                    )
                val ordering = item.ordering
                    ?: throw IncompleteContentModuleException(
                        "$rowDescription is missing required attribute 'ordering'.",
                    )
                val metadata = articleIdToMetadata[articleId]
                    ?: throw IncompleteContentModuleException(
                        "$rowDescription references articleId $articleId but no metadata could be resolved for it.",
                    )
                ordering to Module(
                    articleLinkSuffix = metadata.articleLinkSuffix,
                    articleTitle = metadata.title,
                    content = ContentModuleParser.parseRawModuleContents(
                        moduleContentMutator.applyApplicableMutations(
                            content = content,
                            moduleType = item.moduleType,
                            localeKey = effectiveLocaleKey,
                        ),
                    ),
                )
            }
            .sortedBy { it.first }
            .map { it.second }
            .toList()
    }

    private fun getArticleMetadataByArticleId(articleId: String): ArticleMetadata? {
        val item = articleMetadataProvider.getMetadataByArticleId(articleId) ?: return null
        val rawMetadata = item.metadata
            ?: throw IncompleteContentModuleException(
                "Article metadata row for articleId $articleId is missing required attribute 'metadata'.",
            )
        return ContentModuleParser.parseRawArticleMetadata(rawMetadata)
    }

    private fun withArticleLinkSuffix(metadata: ArticleMetadata): ArticleMetadata {
        val urlIdentifier = metadata.urlIdentifier ?: return metadata
        return metadata.copy(articleLinkSuffix = "$HUB_PATH_PREFIX$urlIdentifier")
    }

    private fun withRelatedCategories(
        metadata: ArticleMetadata,
        articleId: String,
        localeKey: LocaleKey,
    ): ArticleMetadata {
        val categoryPathIdentifiers = getCategoryPathIdentifiersForArticleId(articleId)
        val relatedCategories = categoryPathIdentifiers.map { categoryPathIdentifier ->
            val categoryPageUrlSuffix = resolveCategoryPageUrlSuffix(categoryPathIdentifier)
            RelatedCategory(
                categoryPathIdentifier = categoryPathIdentifier,
                categoryPageUrlSuffix = categoryPageUrlSuffix,
                categoryPageUrlCta = categoryPageUrlSuffix?.let {
                    resolveCategoryPageUrlCta(categoryPathIdentifier, localeKey)
                },
            )
        }
        return metadata.copy(relatedCategories = relatedCategories)
    }

    private fun resolveCategoryPageUrlCta(
        categoryPathIdentifier: String,
        localeKey: LocaleKey,
    ): String? {
        val name = try {
            categoryMetaTagsFetcher.getCategoryName(
                pathIdentifier = categoryPathIdentifier,
                categoryNameConfig = CategoryNameConfiguration.STANDARD_OVERRIDE,
                navigationTree = callerCategoryTree(localeKey),
            )
        } catch (_: BadRequestException) {
            return null
        }
        return stringTranslator.get(
            localeKey,
            RELATED_CATEGORY_CTA_STRING_KEY,
            mapOf(RELATED_CATEGORY_CTA_PLACEHOLDER to name.lowercaseWhenNotGerman(localeKey)),
        )
    }

    private fun resolveCategoryPageUrlSuffix(categoryPathIdentifier: String): String? {
        // We only read locale-invariant fields (urlId) and AEO URLs use English slugs, so the
        // English tree is always the right input regardless of the caller's locale. The caller's own
        // tree is used so a category page the caller cannot visit gets no URL.
        val categoryUrlIds = callerCategoryTree(LocaleKey.ENGLISH)
            .findPathCategoriesByPathIdentifier(categoryPathIdentifier)
            .mapNotNull { it.urlId }
        val baseUrl = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
            .getCategoryPageUrl(categoryUrlIds)
            ?: return null
        return baseUrl.encodedPath
    }

    fun withResolvedImageAndSubCategory(metadata: ArticleMetadata): ArticleMetadata {
        val urlIdentifier = metadata.urlIdentifier ?: return metadata
        // The resolver matches every segment to any depth, so a real C4/C5 resolves to its full path
        // while a segment that is not a category simply fails to match.
        val matchedCategories = AeoArticleUrlIdentifierToCategoryResolver
            .resolveCategoryPathForUrlIdentifier(articleCategoryTree(), urlIdentifier)
            .ifEmpty { return metadata }

        val subCategory = matchedCategories.takeIf { it.size >= 3 }
            ?.getOrNull(matchedCategories.lastIndex - 1)
            ?.name
            ?.takeIf { it.isNotBlank() }

        return metadata.copy(
            image = resolveArticleImage(matchedCategories) ?: metadata.image,
            subCategory = subCategory ?: metadata.subCategory,
        )
    }

    private fun articleCategoryTree(): CategoryTree {
        return categoryTreeService.getDefaultUnfilteredTree(localeKey = LocaleKey.ENGLISH)
    }

    private fun callerCategoryTree(localeKey: LocaleKey): CategoryTree {
        val callerUserGroup = categoryTreeService.getRetailerTreeTypeAndUserGroup().userGroup
        return categoryTreeService.getTree(userGroup = callerUserGroup, localeKey = localeKey)
    }

    /**
     * Selects the representative [Image] for an article from its matched category path. C1-C3 nodes
     * carry curated category images, so we pick the best of those. C4/C5 nodes have none, so we fall
     * back to the representative product image stored for the category in the `c4_c5_top_images`
     * table. Paths deeper than C5 are not modeled and get no image.
     */
    private fun resolveArticleImage(matchedCategories: List<Category>): Image? {
        val deepestCategory = matchedCategories.last()
        return when (matchedCategories.size) {
            in 1..CURATED_CATEGORY_IMAGE_MAX_DEPTH ->
                AeoArticleImageResolver.resolveImage(deepestCategory.getAllImages())
            in (CURATED_CATEGORY_IMAGE_MAX_DEPTH + 1)..TOP_PRODUCT_IMAGE_MAX_DEPTH ->
                deepestCategory.pathIdentifier?.let { resolveTopProductImage(it) }
            else -> null
        }
    }

    /**
     * Resolves the first representative product-image token stored for a C4/C5 category in the
     * `c4_c5_top_images` table into an [Image] with a fresh URL. [ImageQueriesProvider.findByTokens]
     * is unordered and drops since-deleted tokens, so we match by id and treat a miss as no image.
     */
    private fun resolveTopProductImage(categoryPathIdentifier: String): Image? {
        val firstImageToken = c4AndC5TopImagesDynamoProvider.get(listOf(categoryPathIdentifier))[categoryPathIdentifier]
            ?.firstOrNull()
            ?: return null
        return transactor.callReplicaReadOnly { session ->
            imageQueriesProvider.findByTokens(session, listOf(firstImageToken.id))
        }.firstOrNull { it.token == firstImageToken.id }
    }

    private fun fetchAndParseArticleMetadataForAeoHubHomepage(
        localeKey: LocaleKey,
        fetch: (locale: String) -> List<ArticleMetadataItem>,
    ): List<ArticleMetadata> {
        val locale = NormalizedLocaleStringResolver.toNormalizedLocaleString(localeKey)
        val items = fetch(locale).ifEmpty {
            if (locale == DEFAULT_LOCALE) {
                return listOf()
            }
            fetch(DEFAULT_LOCALE)
        }
        return items.map { item ->
            val rawMetadata = item.metadata
                ?: throw IncompleteContentModuleException(
                    "Article metadata row for urlIdentifier ${item.urlIdentifier} and locale ${item.locale}" +
                        " is missing required attribute 'metadata'.",
                )
            withArticleLinkSuffix(ContentModuleParser.parseRawArticleMetadata(rawMetadata))
        }
    }

    private fun getArticleByArticleId(
        articleId: String,
        metadata: ArticleMetadata,
        localeKey: LocaleKey,
    ): Article? {
        val normalizedArticleId = articleId.trim()
        val rawModules = aeoModulesForArticlesProvider.getModulesForArticleId(normalizedArticleId)
        if (rawModules.isEmpty()) return null

        val modules = rawModules
            .asSequence()
            .map { rawModule ->
                val rowDescription = "Module ${rawModule.moduleId} for article $normalizedArticleId"
                val content = rawModule.content
                    ?: throw IncompleteContentModuleException(
                        "$rowDescription is missing required attribute 'content'.",
                    )
                val ordering = rawModule.ordering
                    ?: throw IncompleteContentModuleException(
                        "$rowDescription is missing required attribute 'ordering'.",
                    )

                // articleLinkSuffix and articleTitle are null since we will attach metadata which contains both the link and title.
                ordering to Module(
                    articleLinkSuffix = null,
                    articleTitle = null,
                    content = ContentModuleParser.parseRawModuleContents(
                        moduleContentMutator.applyApplicableMutations(
                            content = content,
                            moduleType = rawModule.moduleType,
                            localeKey = localeKey,
                        ),
                    ),
                )
            }
            .sortedBy { it.first }
            .map { it.second }
            .toList()

        return Article(metadata = metadata, modules = modules)
    }
}
