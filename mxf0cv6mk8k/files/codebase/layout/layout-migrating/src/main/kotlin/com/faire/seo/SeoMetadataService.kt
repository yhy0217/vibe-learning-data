package com.faire.seo

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.ApiException.Companion.notFound
import com.faire.attribute_name_pages.CategoryAttributeNameResolver
import com.faire.capabilities.CapabilitiesClient
import com.faire.category.CategoryNames.ALL_BRANDS
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.common.containsIgnoreCase
import com.faire.common.toToken
import com.faire.core.home.OpenGraphMetadataClass.Companion.DEFAULT_DESCRIPTION_KEY
import com.faire.core.home.OpenGraphMetadataClass.Companion.DEFAULT_TITLE_KEY
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.QueryParameters
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.useragent.UserAgent
import com.faire.direct.FaireDirectLinkValidator
import com.faire.home.seo.CanonicalUrlCommonUtils
import com.faire.home.seo.CategoryPageUrlData
import com.faire.home.seo.CoreHtmlHrefLangsFetcher
import com.faire.home.seo.RobotsMetaTagFetcher
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.machineTranslatedEnglishDescription
import com.faire.layout.machineTranslatedEnglishName
import com.faire.layout.seo.Alternate
import com.faire.layout.seo.OpenGraphMetaData
import com.faire.layout.seo.OpenGraphMetaDataImage
import com.faire.layout.seo.RobotMetaTag
import com.faire.layout.seo.SEOMetaDataResponse
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.languages.Language
import com.faire.proto.languages.Language.ENG
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.seo.GetCategoryMetaTagsResponse
import com.faire.recommendations.data_providers.TopBrandCategoryPathIdentifiersProvider
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.search.filters.SearchFilterKeys.PRODUCT_ATTRIBUTE_KEY_PREFIX
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.lowercaseWhenNotGerman
import com.faire.seo.faire_direct.FaireDirectOgMetaDataFetcher
import com.faire.seo.metrics.MetadataEndpointSurface
import com.faire.seo.metrics.RobotMetaTagIndexMetric
import com.faire.seo.metrics.RobotMetaTagIndexMetric.Labels.FOLLOW
import com.faire.seo.metrics.RobotMetaTagIndexMetric.Labels.INDEXED
import com.faire.seo.metrics.RobotMetaTagIndexMetric.Labels.PAGE_TYPE
import com.faire.seo.metrics.RobotMetaTagNoIndexMetric
import com.faire.seo.metrics.RobotMetaTagNoIndexMetric.NoIndexReason
import com.faire.seo.metrics.RobotMetaTagPageType
import com.faire.seo.metrics.SeoMetricUtils
import com.faire.seo.schema.SeoProductImageSelector
import com.faire.seo.support.CanonicalUrlConstants.Companion.DEEP_CATEGORY_NODE_MIN_DEPTH
import com.faire.seo.support.HtmlTemplateConstants.INDEX_FOLLOW_TAG
import com.faire.seo.support.HtmlTemplateConstants.NONE_TAG
import com.faire.seo.support.HtmlTemplateConstants.NO_INDEX_TAG
import com.faire.seo.support.OgImageUtils
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val logger = Logger.getLogger(ProductArea.SEO)

private val slowLogger = SlowLogger(logger)

private const val FILTERS_QUERY_PARAM_KEY = "filters"

private const val NAVIGATION_PATH_DELIMITER = "|"

private val SEO_RELEVANT_BOT_SUBSTRINGS = listOf(
    "AdsBot-Google",
    "Google-Extended",
    "Google-InspectionTool",
    "googlebot",
    "GoogleOther",
    "Storebot-Google",
    "bingbot",
    "BingPreview",
    "ChatGPT-User",
    "Claude-User",
    "ClaudeBot",
    "Claude-SearchBot",
    "GPTBot",
    "OAI-SearchBot",
)

private fun UserAgent?.isSeoRelevantBot(): Boolean {
    val ua = this?.value ?: return false
    return SEO_RELEVANT_BOT_SUBSTRINGS.any { ua.contains(it, ignoreCase = true) }
}

/**
 * Service for retrieving SEO metadata.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
@Suppress("UNUSED_PARAMETER")
class SeoMetadataService @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val canonicalUrlCommonUtils: CanonicalUrlCommonUtils,
    private val topBrandCategoryPathIdentifiersProvider: TopBrandCategoryPathIdentifiersProvider,
    private val navigationTreeService: NavigationTreeService,
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val robotsMetaTagFetcher: RobotsMetaTagFetcher,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val productPageIndexableChecker: ProductPageIndexableChecker,
    private val robotsHeaderSetter: RobotsHeaderSetter,
    private val seoUrlUtilities: SeoUrlUtilities,
    private val coreHtmlHrefLangsFetcher: CoreHtmlHrefLangsFetcher,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val seoKeywordService: SeoKeywordService,
    private val sessionDataProvider: SessionDataProvider,
    private val capabilitiesClient: CapabilitiesClient,
    private val ogImageDimensionResolver: OgImageDimensionResolver,
    private val productTypeFilterKeyResolver: ProductTypeFilterKeyResolver,
    private val categoryAttributeNameResolver: CategoryAttributeNameResolver,
    private val c4CategoryTreeNodesVisibilityResolver: C4CategoryTreeNodesVisibilityResolver,
    private val faireDirectLinkValidator: FaireDirectLinkValidator,
    private val faireDirectOgMetaDataFetcher: FaireDirectOgMetaDataFetcher,
    private val transactor: Transactor,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val seoAllowedKeywordValidator: SeoAllowedKeywordValidator,
    private val productLocalizedDataFetcher: ProductLocalizedDataFetcher,
    private val categoryRedirectChecker: CategoryRedirectChecker,
) {
    fun getProductMetaData(productToken: Token<TokenType.PRODUCT>): SEOMetaDataResponse {
        val robotMetaTag = getPdpRobotMetaTag(productToken)
        val canonicalUrl = canonicalUrlCommonUtils.productCanonicalUrl(productToken.id)
        val hrefLangs = if (robotMetaTag != NONE_TAG) {
            coreHtmlHrefLangsFetcher.getProductHrefLangs(productToken, canonicalUrl)
        } else {
            mapOf()
        }

        val product = layoutEntitiesProvider.getLayoutProduct(productToken)

        checkProductLifecycleAccess(product.lifecycleState, productToken, product.brandToken?.toToken())

        val productImage = SeoProductImageSelector.selectProductImage(product)
        val metadataLocaleKey = localeKeyProvider.get()
        val isEnglishLocale = metadataLocaleKey.language == Language.ENG
        val localizedData = productLocalizedDataFetcher.getLocalizedMetadata(
            productToken = productToken,
            localeKey = metadataLocaleKey,
        )
        val productName = localizedData?.name?.takeIf { it.isNotBlank() }
            ?: if (isEnglishLocale) {
                product.machineTranslatedEnglishName()?.takeIf { it.isNotBlank() }
            } else {
                null
            }
        val productDescription = localizedData?.description?.takeIf { it.isNotBlank() }
            ?: if (isEnglishLocale) {
                product.machineTranslatedEnglishDescription()
            } else {
                null
            }
        val title = productName?.let { name ->
            stringTranslator.get("meta_tags.product_page.title", mapOf("productName" to name))
        } ?: stringTranslator.get(DEFAULT_TITLE_KEY)
        val description = ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag(productDescription)
            ?: stringTranslator.get(DEFAULT_DESCRIPTION_KEY)

        val openGraphMetaData = getDefaultOGMetaData(canonicalUrl).copy(
            title = productName?.let { name ->
                stringTranslator.get("meta_tags.product_page.og_title", mapOf("productName" to name))
            } ?: stringTranslator.get(DEFAULT_TITLE_KEY),
            description = productName?.let { name ->
                stringTranslator.get("meta_tags.product_page.og_description", mapOf("productName" to name))
            } ?: stringTranslator.get(DEFAULT_DESCRIPTION_KEY),
            openGraphMetaDataImage = listOf(
                OpenGraphMetaDataImage(url = OgImageUtils.optimizeImageForOg(productImage?.url)),
            ),
        )

        return globalSeoMetaDataResponse(
            pageType = RobotMetaTagPageType.PRODUCT,
            defaultRobotTag = robotMetaTag,
            openGraphMetaData = openGraphMetaData,
        ).copy(
            title = title,
            description = description,
            alternate = Alternate(
                canonical = canonicalUrl,
                languages = hrefLangs,
            ),
        )
    }

    fun getBrandMetaData(brandToken: Token<BRAND>, brand: LayoutBrand): SEOMetaDataResponse {
        val robotTag = if (!productPageIndexableChecker.shouldIndexBrand(brand)) {
            NO_INDEX_TAG
        } else {
            null
        }

        val canonicalUrl = canonicalUrlCommonUtils.brandCanonicalUrl(brandToken.id)
        val hrefLangs = coreHtmlHrefLangsFetcher.getBrandHrefLangs(brandToken, canonicalUrl)
        val openGraphMetaData = getDefaultOGMetaData(canonicalUrl)

        val brandName = brand.name
        val title = brandName?.let { stringTranslator.get("meta_tags.brand_page.title", it) }

        val globalMetadata = globalSeoMetaDataResponse(
            pageType = RobotMetaTagPageType.BRAND,
            defaultRobotTag = robotTag,
        ).copy(
            alternate = Alternate(
                canonical = canonicalUrl,
                languages = hrefLangs,
            ),
        )

        val description = generateBrandDescription(brandToken, brandName)

        return globalMetadata.copy(
            title = title ?: globalMetadata.title,
            description = description ?: globalMetadata.description,
            openGraphMetaData = openGraphMetaData.copy(
                title = title ?: openGraphMetaData.title,
                description = description ?: openGraphMetaData.description,
                openGraphMetaDataImage = listOf(OpenGraphMetaDataImage(url = OgImageUtils.optimizeImageForOg(brand.profileImage?.url))),
            ),
        )
    }

    fun getBrandMetaData(brandToken: Token<TokenType.BRAND>): SEOMetaDataResponse {
        // TODO: Implement brand metadata logic
        return SEOMetaDataResponse()
    }

    fun getDiscoverMetaData(query: String): SEOMetaDataResponse {
        val canonicalUrl = canonicalUrlCommonUtils.discoverCanonicalUrl(query)
        val hrefLangs = coreHtmlHrefLangsFetcher.getDiscoverHrefLangs(query, canonicalUrl)
        val normalizedQuery = seoUrlUtilities.normalizeSearchTerm(query).lowercase()

        val isCompanyNameOrIpTerm = seoAllowedKeywordValidator.isCompanyNameOrIpTerm(query)
        val title = if (isCompanyNameOrIpTerm) {
            stringTranslator.get(
                "discover_page.hero_banner.title.search_results",
                mapOf("searchQuery" to normalizedQuery),
            )
        } else {
            stringTranslator.get("discover_page.hero_banner.title.default", normalizedQuery)
        }
        val description = maybeGetAiTag(normalizedQuery)?.takeIf { it.isNotBlank() }
            ?: if (isCompanyNameOrIpTerm) {
                stringTranslator.get(
                    "discover_page.meta_description.search_results",
                    mapOf("searchQuery" to normalizedQuery),
                )
            } else {
                stringTranslator.get("discover_page.meta_description.default", normalizedQuery)
            }

        val openGraphMetaData = getDefaultOGMetaData(canonicalUrl).copy(
            title = title,
            description = description,
        )
        val response = globalSeoMetaDataResponse(
            pageType = RobotMetaTagPageType.DISCOVER,
            defaultRobotTag = if (isPopularInternalOrExternalQuery(query)) INDEX_FOLLOW_TAG else NO_INDEX_TAG,
            openGraphMetaData = openGraphMetaData,
        )

        return response.copy(
            alternate = Alternate(
                canonical = canonicalUrl,
                languages = hrefLangs,
            ),
            title = title,
            description = description,
            isCompanyNameOrIpTerm = isCompanyNameOrIpTerm,
        )
    }

    private fun isPopularInternalOrExternalQuery(query: String): Boolean {
        return seoKeywordService.isInternalPopularKeyword(query) ||
            seoKeywordService.isExternalPopularKeyword(query)
    }

    fun getCategoryMetaData(
        navigationPath: String,
        brandValue: String?,
        productType: String? = null,
        attributeName: String? = null,
    ): SEOMetaDataResponse {
        // Trim surrounding whitespace (and treat blank as absent) so a padded query param like
        // "?productType=%20fitted-sheet%20" still matches a real slug and produces a clean canonical URL.
        val normalizedProductType = productType?.trim()?.takeIf { it.isNotBlank() }
        val normalizedAttributeName = attributeName?.trim()?.takeIf { it.isNotBlank() }

        if (normalizedAttributeName != null) {
            return getAttributeNamePageMetaData(navigationPath, normalizedAttributeName)
        }

        val categoryUrlIds = getCategoryUrlIds(navigationPath)
        val c1 = categoryUrlIds.getOrNull(0) ?: return recordMetadataTitleSignal(
            response = SEOMetaDataResponse(),
            pageType = RobotMetaTagPageType.CATEGORY,
        )

        // C1-C3 category pages are always available. C4 and deeper ("deep") category-tree nodes are gated behind
        // C4CategoryTreeNodesVisibilityResolver and must resolve to a real node in the navigation tree. When the
        // gate is off, or the path does not exist in the tree, we throw not-found rather than emit indexable
        // metadata for a URL that should not yet be surfaced.
        if (categoryUrlIds.size >= DEEP_CATEGORY_NODE_MIN_DEPTH) {
            if (!c4CategoryTreeNodesVisibilityResolver.isEnabled()) {
                throw notFound()
            }
            if (navigationTreeService.getTree().findCategoryByNavigationPath(navigationPath) == null) {
                throw notFound()
            }
        }

        val categoryPageUrlData = CategoryPageUrlData(
            c1 = c1,
            c2 = categoryUrlIds.getOrNull(1),
            c3 = categoryUrlIds.getOrNull(2),
            c4 = categoryUrlIds.getOrNull(3),
            c5 = categoryUrlIds.getOrNull(4),
            c6 = categoryUrlIds.getOrNull(5),
            brandValue = brandValue,
            productType = normalizedProductType,
        )

        val productTypeFilterKey = resolveProductTypeFilterKey(navigationPath, normalizedProductType)
        val filterKeys = SeoFilterKeyBuilder.buildFilterKeys(navigationPath, brandValue, productTypeFilterKey)

        val categoryMetaTags = try {
            categoryMetaTagsFetcher.get(filterKeys)
        } catch (e: Exception) {
            slowLogger.warn(
                key = "category_meta_tags_fetch_failure",
                throwable = e,
                messageSupplier = { "Failed to fetch category meta tags" },
                metadataSupplier = {
                    mapOf(
                        "navigationPath" to navigationPath,
                        "brandValue" to (brandValue ?: "null"),
                        "productType" to (productType ?: "null"),
                    )
                },
            )
            null
        }

        val response = buildCategoryMetaDataResponse(categoryPageUrlData, categoryMetaTags)
        val suppliersMetaDescription = suppliersMetaDescriptionForNonProductBasedCategory(
            filterKeys = filterKeys,
            navigationPath = navigationPath,
            brandValue = brandValue,
        )

        return recordCategoryMetaDataResult(
            response = suppliersMetaDescription?.let { response.copy(description = it) } ?: response,
            categoryPageUrlData = categoryPageUrlData,
        )
    }

    /**
     * Builds SEO metadata for a C4 attribute-name category page, e.g.
     * `/category/.../{c4}/attribute-name/green-fitted-sheet`. The attribute-name resolver validates that the
     * (C4, attributeName) pair maps to a real attribute-name page. The title/description reuse the apparel-aware
     * meta-tag templates with the attribute display name substituted in.
     *
     * Throws not-found when C4 nodes are disabled or when the attribute-name page is invalid, mirroring the page
     * route — we must never emit indexable metadata for a URL the app would 404.
     */
    private fun getAttributeNamePageMetaData(
        c4NavigationPath: String,
        attributeName: String,
    ): SEOMetaDataResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        if (!capabilitiesClient.isLoggedOutOrRobotOrFaireWorker(sessionData)) {
            throw notFound()
        }
        // Attribute-name pages hang off a real C4 node, which is gated behind the C4 tree-node visibility resolver.
        if (!c4CategoryTreeNodesVisibilityResolver.isEnabled()) {
            throw notFound()
        }

        val categoryUrlIds = getCategoryUrlIds(c4NavigationPath)
        val c1 = categoryUrlIds.getOrNull(0) ?: throw notFound()

        // Resolving the display name doubles as validation: a null result means the (C4, attributeName) pair is not
        // a real attribute-name page.
        val attributeDisplayName = categoryAttributeNameResolver.resolveAttributeDisplayName(
            c4NavigationPath = c4NavigationPath,
            attributeNameSlug = attributeName,
        ) ?: throw notFound()

        val categoryPageUrlData = CategoryPageUrlData(
            c1 = c1,
            c2 = categoryUrlIds.getOrNull(1),
            c3 = categoryUrlIds.getOrNull(2),
            c4 = categoryUrlIds.getOrNull(3),
            c5 = categoryUrlIds.getOrNull(4),
            c6 = categoryUrlIds.getOrNull(5),
            attributeNameSlug = attributeName,
        )

        // Render the apparel-aware meta-tag templates ("Wholesale {0} ...") with the resolved attribute display name.
        // getMetaTagsForAttributeNameC4 derives the C4's apparel flag / C1 name from its ancestors. Failures fall
        // back to the generic title/description.
        val categoryMetaTags = try {
            categoryMetaTagsFetcher.getMetaTagsForAttributeNameC4(
                c4FilterKeys = listOf("$NAVIGATION_PATH_PREFIX$c4NavigationPath"),
                attributeDisplayName = attributeDisplayName,
            )
        } catch (e: Exception) {
            slowLogger.warn(
                key = "c5_category_meta_tags_fetch_failure",
                throwable = e,
                messageSupplier = { "Failed to fetch C5 category meta tags" },
                metadataSupplier = {
                    mapOf(
                        "navigationPath" to c4NavigationPath,
                        "attributeDisplayName" to attributeDisplayName,
                    )
                },
            )
            null
        }

        return recordCategoryMetaDataResult(
            response = buildCategoryMetaDataResponse(categoryPageUrlData, categoryMetaTags),
            categoryPageUrlData = categoryPageUrlData,
        )
    }

    private fun recordCategoryMetaDataResult(
        response: SEOMetaDataResponse,
        categoryPageUrlData: CategoryPageUrlData,
    ): SEOMetaDataResponse {
        val willRedirect = sessionDataProvider.get()?.isLoggedIn != true &&
            categoryRedirectChecker.willRedirect(categoryPageUrlData)
        return recordMetadataTitleSignal(
            response = response,
            pageType = RobotMetaTagPageType.CATEGORY,
            willRedirect = willRedirect,
        )
    }

    private fun recordMetadataTitleSignal(
        response: SEOMetaDataResponse,
        pageType: RobotMetaTagPageType,
        debugContext: Map<String, Any?> = mapOf(),
        willRedirect: Boolean = false,
    ): SEOMetaDataResponse {
        return SeoMetricUtils.recordMetadataTitleSignal(
            translatedGenericTitle = stringTranslator.get(DEFAULT_TITLE_KEY),
            endpointSurface = MetadataEndpointSurface.LAYOUT,
            response = response,
            pageType = pageType,
            requestLanguage = localeKeyProvider.get().language,
            isEnglish = localeKeyProvider.get().language == ENG,
            isLoggedIn = sessionDataProvider.get()?.isLoggedIn == true,
            willRedirect = willRedirect,
            debugContext = debugContext,
        )
    }

    /**
     * Assembles the common category-page SEO response (robots, canonical, hreflangs, Open Graph, and the
     * title/description with generic fallbacks) shared by the category, product-type, and C5 paths. The page-type
     * specific differences are captured by the supplied [categoryPageUrlData] (which drives the canonical/hreflang
     * shape) and [categoryMetaTags] (the resolved title/description, or null to fall back to generic copy).
     */
    private fun buildCategoryMetaDataResponse(
        categoryPageUrlData: CategoryPageUrlData,
        categoryMetaTags: GetCategoryMetaTagsResponse?,
    ): SEOMetaDataResponse {
        val robotTag = if (hasProductAttributeQueryParam()) NO_INDEX_TAG else null

        val canonicalUrlForHreflangs = canonicalUrlCommonUtils.categoryCanonicalUrl(
            categoryPageUrlData,
            skipMappingUpdates = true,
        )
        val canonicalUrl = canonicalUrlCommonUtils.categoryCanonicalUrl(categoryPageUrlData)
        val openGraphMetaData = getDefaultOGMetaData(canonicalUrl)

        val baseResponse = globalSeoMetaDataResponse(
            pageType = RobotMetaTagPageType.CATEGORY,
            defaultRobotTag = robotTag,
            openGraphMetaData = openGraphMetaData,
        )

        return baseResponse.copy(
            title = categoryMetaTags?.title ?: baseResponse.title,
            description = categoryMetaTags?.metaDescription ?: baseResponse.description,
            alternate = Alternate(
                canonical = canonicalUrl,
                languages = coreHtmlHrefLangsFetcher.getCategoryHrefLangs(
                    categoryPageUrlData,
                    canonicalUrlForHreflangs,
                ),
            ),
        )
    }

    private fun suppliersMetaDescriptionForNonProductBasedCategory(
        filterKeys: List<String>,
        navigationPath: String,
        brandValue: String?,
    ): String? {
        val category = navigationTreeService.getTree().findCategoryByNavigationPath(navigationPath)
        if (category?.isProductBased == true) {
            return null
        }

        return try {
            categoryMetaTagsFetcher.getSuppliersPageMetaTags(filterKeys).metaDescription?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            slowLogger.warn(
                key = "suppliers_meta_description_fetch_failure",
                throwable = e,
                messageSupplier = { "Failed to fetch suppliers meta description for category page" },
                metadataSupplier = {
                    mapOf(
                        "navigationPath" to navigationPath,
                        "brandValue" to (brandValue ?: "null"),
                    )
                },
            )
            null
        }
    }

    fun getSuppliersMetaData(navigationPath: String, brandValue: String?): SEOMetaDataResponse {
        val categoryUrlIds = getCategoryUrlIds(navigationPath)
        val c1 = categoryUrlIds.getOrNull(0) ?: return SEOMetaDataResponse()

        val effectiveCategoryUrlIds = (if (c1 == ALL_BRANDS) categoryUrlIds.drop(1) else categoryUrlIds)
            .filterNotNull()
        if (effectiveCategoryUrlIds.size >= DEEP_CATEGORY_NODE_MIN_DEPTH) {
            if (!c4CategoryTreeNodesVisibilityResolver.isEnabled()) {
                throw notFound()
            }
            if (navigationTreeService.getTree().findGeneralCategoryByUrlIds(effectiveCategoryUrlIds) == null) {
                throw notFound()
            }
        }

        val categoryPageUrlData = CategoryPageUrlData(
            c1 = c1,
            c2 = categoryUrlIds.getOrNull(1),
            c3 = categoryUrlIds.getOrNull(2),
            c4 = categoryUrlIds.getOrNull(3),
            c5 = categoryUrlIds.getOrNull(4),
            c6 = categoryUrlIds.getOrNull(5),
            brandValue = brandValue,
        )

        val filterKeys = SeoFilterKeyBuilder.buildFilterKeys(navigationPath, brandValue)

        val supplierMetaTags = try {
            categoryMetaTagsFetcher.getSuppliersPageMetaTags(filterKeys)
        } catch (e: Exception) {
            slowLogger.warn(
                key = "suppliers_meta_tags_fetch_failure",
                throwable = e,
                messageSupplier = { "Failed to fetch supplier meta tags" },
                metadataSupplier = {
                    mapOf(
                        "navigationPath" to navigationPath,
                        "brandValue" to (brandValue ?: "null"),
                    )
                },
            )
            null
        }

        val canonicalUrl = canonicalUrlCommonUtils.suppliersCanonicalUrl(categoryPageUrlData)
        val openGraphMetaData = getDefaultOGMetaData(canonicalUrl)

        val baseResponse = globalSeoMetaDataResponse(
            pageType = RobotMetaTagPageType.SUPPLIERS,
            openGraphMetaData = openGraphMetaData,
        )

        return baseResponse.copy(
            title = supplierMetaTags?.title ?: baseResponse.title,
            description = supplierMetaTags?.metaDescription ?: baseResponse.description,
            alternate = Alternate(
                canonical = canonicalUrl,
                languages = coreHtmlHrefLangsFetcher.getCategoryHrefLangs(categoryPageUrlData, canonicalUrl),
            ),
        )
    }

    fun getAeoArticleMetaData(
        urlIdentifier: String,
        metaTitle: String?,
        metaDescription: String?,
        imageUrl: String?,
    ): SEOMetaDataResponse {
        val canonicalUrl = canonicalUrlCommonUtils.hubArticleCanonicalUrl(urlIdentifier.trim())
        val hrefLangs = coreHtmlHrefLangsFetcher.getBaseHrefLangs(canonicalUrl)
        val baseOpenGraphMetaData = getDefaultOGMetaData(canonicalUrl)
        val baseResponse = globalSeoMetaDataResponse(
            pageType = RobotMetaTagPageType.HUB,
            openGraphMetaData = baseOpenGraphMetaData,
        )
        val resolvedTitle = metaTitle?.takeIf { it.isNotBlank() }
        val resolvedDescription = metaDescription?.takeIf { it.isNotBlank() }

        return baseResponse.copy(
            title = resolvedTitle ?: baseResponse.title,
            description = resolvedDescription ?: baseResponse.description,
            alternate = Alternate(
                canonical = canonicalUrl,
                languages = hrefLangs,
            ),
            openGraphMetaData = baseOpenGraphMetaData.copy(
                title = resolvedTitle ?: baseOpenGraphMetaData.title,
                description = resolvedDescription ?: baseOpenGraphMetaData.description,
                type = "article",
                openGraphMetaDataImage = imageUrl?.takeIf { it.isNotBlank() }
                    ?.let { listOf(OpenGraphMetaDataImage(url = OgImageUtils.optimizeImageForOg(it))) }
                    ?: baseOpenGraphMetaData.openGraphMetaDataImage,
            ),
        )
    }

    fun getFaireDirectMetaData(brandAlias: String): SEOMetaDataResponse {
        val brandToken = faireDirectLinkValidator.maybeGetValidFaireDirectBrandToken(brandAlias)
            ?: return SEOMetaDataResponse()

        val ogMetaData = faireDirectOgMetaDataFetcher.getFaireDirectOgMetaData(
            brandToken = brandToken,
            brandAlias = brandAlias,
        )

        return globalSeoMetaDataResponse(
            pageType = RobotMetaTagPageType.FAIRE_DIRECT,
            defaultRobotTag = NO_INDEX_TAG,
            openGraphMetaData = ogMetaData,
        ).copy(
            alternate = Alternate(
                canonical = canonicalUrlCommonUtils.faireDirectCanonicalUrl(brandToken.id),
                languages = mapOf(),
            ),
        )
    }

    fun getGeneralMetadata(page: String): SEOMetaDataResponse {
        // TODO: Implement general metadata logic
        return SEOMetaDataResponse()
    }

    fun getStoreTypeMetaData(storeTypeSlug: String, storeTypeDisplayName: String): SEOMetaDataResponse {
        val canonicalUrl = canonicalUrlCommonUtils.storeTypeCanonicalUrl(storeTypeSlug)
        val hrefLangs = coreHtmlHrefLangsFetcher.getBaseHrefLangs(canonicalUrl)
        val openGraphMetaData = getDefaultOGMetaData(canonicalUrl)

        // The only indexable store-type URL is the bare /store-type/{slug}; the canonical never
        // includes query params. Any parameterized variant (filters, pagination, etc.) is a
        // non-canonical duplicate, so noindex it — the default RobotsMetaTagResolver doesn't catch
        // arbitrary filter/param query strings on its own.
        val robotTag = if (!canonicalUrlCommonUtils.isValidQueryParams()) NO_INDEX_TAG else null
        val baseResponse = globalSeoMetaDataResponse(
            pageType = RobotMetaTagPageType.STORE_TYPE,
            defaultRobotTag = robotTag,
            openGraphMetaData = openGraphMetaData,
        )

        // The meta_tags.store_type_page.* strings substitute the name mid-sentence, so it is
        // lowercased except in German, where nouns keep their capitalization.
        val storeTypeName = storeTypeDisplayName.lowercaseWhenNotGerman(localeKeyProvider.get())
        val title = stringTranslator.get(
            "meta_tags.store_type_page.title",
            mapOf("storeTypeName" to storeTypeName),
        )
        val description = stringTranslator.get(
            "meta_tags.store_type_page.description",
            mapOf("storeTypeName" to storeTypeName),
        )

        return baseResponse.copy(
            title = title,
            description = description,
            alternate = Alternate(
                canonical = canonicalUrl,
                languages = hrefLangs,
            ),
            openGraphMetaData = openGraphMetaData.copy(
                title = title,
                description = description,
            ),
        )
    }

    fun getDefaultOGMetaData(url: String? = null): OpenGraphMetaData {
        val imageUrl = "https://cdn.faire.com/fastly/b688fcd4de4b04e533ef4a3c0eb1bac92bdf60327e726815fa73235999eea959.jpeg"
        return OpenGraphMetaData(
            title = stringTranslator.get(DEFAULT_TITLE_KEY),
            description = stringTranslator.get(DEFAULT_DESCRIPTION_KEY),
            url = url ?: canonicalUrlCommonUtils.localizedSitePrefix(),
            openGraphMetaDataImage = listOf(buildOgImage(imageUrl)),
        )
    }

    /**
     * SEO meta data response that is common between all pages.
     *
     * @param pageType The explicit page type for metrics tracking. Must be provided by the caller.
     * @param defaultRobotTag Optional robot meta tag to use as default: [INDEX_FOLLOW_TAG], [NO_INDEX_TAG] or
     * [NONE_TAG]. Null is equivalent to [INDEX_FOLLOW_TAG].
     * @param openGraphMetaData Optional Open Graph metadata to include.
     * @return SEOMetaDataResponse with common SEO data populated.
     */
    fun globalSeoMetaDataResponse(
        pageType: RobotMetaTagPageType,
        defaultRobotTag: String? = null,
        openGraphMetaData: OpenGraphMetaData? = null,
    ): SEOMetaDataResponse {
        val requestInfo = actionScopedRequestInformation.getIfInScope()
        val queryParams = requestInfo?.decodedQueryParams
        val robotTag = robotsMetaTagFetcher.getRobotsMetaTag(defaultRobotTag, queryParams)

        if (robotTag == NONE_TAG) {
            robotsHeaderSetter.disallowRobotIndexAndFollow()
        }
        val index = robotTag.isNullOrBlank() || robotTag == INDEX_FOLLOW_TAG
        val follow = robotTag != NONE_TAG

        val isRobot = sessionDataProvider.get()?.isRobot ?: false
        val isSeoRelevantBot = isRobot && requestInfo?.userAgent.isSeoRelevantBot()
        if (isSeoRelevantBot) {
            RobotMetaTagIndexMetric.increment(
                INDEXED withValue index,
                FOLLOW withValue follow,
                PAGE_TYPE withValue pageType,
            )

            if (!index) {
                recordNoIndexReason(pageType, defaultRobotTag, queryParams, requestInfo)
            }
        }

        return SEOMetaDataResponse(
            title = stringTranslator.get(DEFAULT_TITLE_KEY),
            description = stringTranslator.get(DEFAULT_DESCRIPTION_KEY),
            keywords = stringTranslator.get("meta_tags.index.keywords"),
            robotMetaTag = RobotMetaTag(
                index = index,
                follow = follow,
            ),
            baseUrl = canonicalUrlCommonUtils.localizedSitePrefix(),
            openGraphMetaData = openGraphMetaData,
        )
    }

    private fun resolveProductTypeFilterKey(navigationPath: String, productType: String?): String? {
        if (productType == null) return null
        val sessionData = sessionDataProvider.getOrThrow()
        if (!capabilitiesClient.isLoggedOutOrRobotOrFaireWorker(sessionData)) return null
        return productTypeFilterKeyResolver.resolveFilterKeyForCategory(navigationPath, productType)
    }

    private fun getCategoryUrlIds(navigationPath: String): List<String?> {
        return navigationPath.split(NAVIGATION_PATH_DELIMITER)
    }

    private fun hasProductAttributeQueryParam(): Boolean {
        val filterParamValues = actionScopedRequestInformation.getIfInScope()
            ?.decodedQueryParams
            ?.getAll(FILTERS_QUERY_PARAM_KEY)
            ?: return false
        return filterParamValues
            .flatMap { it.split(',') }
            .any { it.startsWith(PRODUCT_ATTRIBUTE_KEY_PREFIX) }
    }

    /**
     * Mirrors the decision tree in [RobotsMetaTagFetcher] to identify which condition caused noindex.
     * If [RobotsMetaTagFetcher] conditions change, this must be updated to match.
     */
    private fun recordNoIndexReason(
        pageType: RobotMetaTagPageType,
        defaultRobotTag: String?,
        queryParams: QueryParameters?,
        requestInfo: RequestInformation?,
    ) {
        val queryParamKeys = queryParams?.names ?: setOf()

        val reason = when {
            queryParamKeys.containsIgnoreCase("signIn") || queryParamKeys.containsIgnoreCase("signUp") ->
                NoIndexReason.SIGN_IN_OR_SIGN_UP_PARAM
            queryParamKeys.containsIgnoreCase(UrlFactory.FAIRE_DIRECT_BRAND_QUERY_PARAM) ->
                NoIndexReason.FAIRE_DIRECT_BRAND_PARAM
            requestInfo?.currentUrl?.host?.split(".")?.let { it.size == 3 && it[0] != "www" } == true ->
                NoIndexReason.NON_WWW_SUBDOMAIN
            defaultRobotTag == NO_INDEX_TAG || defaultRobotTag == NONE_TAG ->
                NoIndexReason.DEFAULT_TAG
            else ->
                NoIndexReason.UNKNOWN
        }

        RobotMetaTagNoIndexMetric.increment(
            RobotMetaTagNoIndexMetric.Labels.PAGE_TYPE withValue pageType,
            RobotMetaTagNoIndexMetric.Labels.NO_INDEX_REASON withValue reason,
        )
    }

    private fun maybeGetAiTag(searchTerm: String): String? {
        val requestLocale = localeKeyProvider.get()
        val localeKey = LocaleKey(
            country = requestLocale.inferredCountry(),
            language = requestLocale.language,
        )
        return seoKeywordService.getDiscoverPageAiContent(localeKey, searchTerm)
            ?.metaDescriptionAiText
            ?.takeIf { it.isNotBlank() }
    }

    private fun generateBrandDescription(brandToken: Token<BRAND>, brandName: String?): String? {
        if (brandName == null) {
            return null
        }

        val topCategories =
            topBrandCategoryPathIdentifiersProvider.get(listOf(brandToken)).getOrDefault(brandToken, null) ?: return stringTranslator.get(
                "meta_tags.brand_page.description_without_categories",
                brandName,
            )

        val categoryTree = navigationTreeService.getTree()
        val navigationPath = categoryTree.findNavigationPath(topCategories.c1PathIdentifier)

        val filters = listOf("${NAVIGATION_PATH_PREFIX}$navigationPath")
        val categorySEOName = categoryMetaTagsFetcher.get(filters).categoryName
            ?: return stringTranslator.get("meta_tags.brand_page.description_without_categories", brandName)

        return stringTranslator.get(
            "meta_tags.brand_page.description_with_categories",
            brandName,
            categorySEOName,
        )
    }

    fun buildOgImage(imageUrl: String): OpenGraphMetaDataImage {
        val dimensions = ogImageDimensionResolver.resolve(imageUrl)
        return OpenGraphMetaDataImage(
            url = imageUrl,
            width = dimensions?.width?.toString(),
            height = dimensions?.height?.toString(),
        )
    }

    private fun getPdpRobotMetaTag(
        productToken: Token<PRODUCT>,
    ): String? {
        val productBrandPair = transactor.callReplicaReadOnly { _ ->
            val product = layoutEntitiesProvider.getLayoutProduct(productToken)
            val brandToken = product.brandToken?.toToken<BRAND>() ?: return@callReplicaReadOnly null
            val brand = layoutEntitiesProvider.getLayoutBrand(brandToken)

            product to brand
        } ?: return null

        return productPageIndexableChecker.getPdpRobotMetaTag(productBrandPair.first, productBrandPair.second)
    }

    private fun checkProductLifecycleAccess(
        lifecycleState: LifecycleState?,
        productToken: Token<PRODUCT>,
        productBrandToken: Token<BRAND>?,
    ) {
        val sessionData = sessionDataProvider.getOrThrow()
        val state = lifecycleState ?: LifecycleState.SOFT_DELETED

        val forbiddenLifecycleStates = if (!sessionData.isFaireWorker && sessionData.brandToken != productBrandToken) {
            setOf(LifecycleState.UNPUBLISHED, LifecycleState.DRAFT)
        } else {
            setOf()
        }

        if (state in forbiddenLifecycleStates) {
            throw forbidden("It looks like you don't have access to view this product.")
        }

        val eligibleLifecycleStates = if (sessionData.isBrand || sessionData.isFaireWorker) {
            setOf(LifecycleState.DRAFT, LifecycleState.PUBLISHED, LifecycleState.UNPUBLISHED)
        } else {
            setOf(LifecycleState.PUBLISHED)
        }

        if (state !in eligibleLifecycleStates) {
            throw notFound(productToken)
        }
    }
}
