package com.faire.seo

import com.faire.address.Country
import com.faire.api.isNotFound
import com.faire.attribute_name_pages.CategoryAttributeNameResolver
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.home.OpenGraphMetadataClass.Companion.DEFAULT_DESCRIPTION_KEY
import com.faire.core.home.OpenGraphMetadataClass.Companion.DEFAULT_TITLE_KEY
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.requests.QueryParameters
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.useragent.UserAgent
import com.faire.direct.FaireDirectLinkValidator
import com.faire.home.seo.CanonicalUrlCommonUtils
import com.faire.home.seo.CategoryPageUrlData
import com.faire.home.seo.CoreHtmlHrefLangsFetcher
import com.faire.home.seo.RobotsMetaTagFetcher
import com.faire.layout.seo.Alternate
import com.faire.layout.seo.OpenGraphMetaData
import com.faire.layout.seo.RobotMetaTag
import com.faire.layout.seo.SEOMetaDataResponse
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.seo.GetDiscoverPageAiContentResponse
import com.faire.recommendations.data_providers.TopBrandCategoryPathIdentifiersProvider
import com.faire.search.filters.SearchFilterKeys.ECO_FRIENDLY_PRODUCT_ATTRIBUTE_KEY_PREFIX
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.search.filters.SearchFilterKeys.PRODUCT_ATTRIBUTE_KEY_PREFIX
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.faire_direct.FaireDirectOgMetaDataFetcher
import com.faire.seo.metrics.RobotMetaTagNoIndexMetric
import com.faire.seo.metrics.RobotMetaTagNoIndexMetric.NoIndexReason
import com.faire.seo.metrics.RobotMetaTagPageType
import com.faire.seo.support.HtmlTemplateConstants.INDEX_FOLLOW_TAG
import com.faire.seo.support.HtmlTemplateConstants.NONE_TAG
import com.faire.seo.support.HtmlTemplateConstants.NO_INDEX_TAG
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource

private const val C4_ATTR_NAVIGATION_PATH = "Home Decor|Bedding|Sheets|Fitted Sheets"
private const val C4_ATTRIBUTE_NAME = "green-fitted-sheet"
private const val C4_ATTRIBUTE_DISPLAY_NAME = "green fitted sheet"
private const val C4_ATTR_TITLE = "Wholesale green fitted sheet for your store - Faire Canada"
private const val C4_ATTR_DESCRIPTION = "Shop wholesale green fitted sheet and more for your store."

@TagProductArea(ProductArea.SEO)
@ExtendWith(TestMetricsExtension::class)
internal class SeoMetadataServiceTest {
    private val productPageIndexableChecker = mockk<ProductPageIndexableChecker>()
    private val robotsMetaTagFetcher = mockk<RobotsMetaTagFetcher>().apply {
        every { getRobotsMetaTag(any(), any()) } returns null
        every { getRobotsMetaTag(isNull(), any()) } returns null
    }
    private val stringTranslator = mockk<StringTranslator>(relaxed = true).apply {
        every { get(key = DEFAULT_TITLE_KEY) } returns "Default Faire Title"
        every { get(key = DEFAULT_DESCRIPTION_KEY) } returns "Default Faire Description"
    }
    private val canonicalUrlCommonUtils = mockk<CanonicalUrlCommonUtils>(relaxed = true).apply {
        every { brandCanonicalUrl(any()) } returns "https://www.faire.com/brand/b_123"
        every { localizedSitePrefix() } returns "https://www.faire.com"
        every { categoryCanonicalUrl(any(), any()) } returns "https://www.faire.com/category/jewelry"
        every { categoryCanonicalUrl(any()) } returns "https://www.faire.com/category/jewelry"
        every { suppliersCanonicalUrl(any()) } returns "https://www.faire.com/suppliers/jewelry"
    }
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>().apply {
        every { getIfInScope() } returns null
    }
    private val defaultSessionData = mockk<SessionData>(relaxed = true)
    private val sessionDataProvider = mockk<SessionDataProvider>().apply {
        every { get() } returns null
        every { getOrThrow() } returns defaultSessionData
    }
    private val categoryMetaTagsFetcher = mockk<CategoryMetaTagsFetcher>(relaxed = true)
    private val navigationTree = mockk<CategoryTree>(relaxed = true)
    private val navigationTreeService = mockk<NavigationTreeService>(relaxed = true).apply {
        every { getTree() } returns navigationTree
    }
    private val productTypeFilterKeyResolver = mockk<ProductTypeFilterKeyResolver> {
        every { resolveFilterKeyForCategory(any(), any()) } returns null
    }
    private val categoryAttributeNameResolver = mockk<CategoryAttributeNameResolver> {
        every { resolveAttributeDisplayName(any(), any()) } returns null
    }
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>> {
        every { get() } returns LocaleKey.ENGLISH
    }
    private val c4CategoryTreeNodesVisibilityResolver = mockk<C4CategoryTreeNodesVisibilityResolver>()
    private val faireDirectLinkValidator = mockk<FaireDirectLinkValidator>()
    private val faireDirectOgMetaDataFetcher = mockk<FaireDirectOgMetaDataFetcher>()
    private val seoUrlUtilities = mockk<SeoUrlUtilities>(relaxed = true)
    private val seoKeywordService = mockk<SeoKeywordService>(relaxed = true)
    private val seoAllowedKeywordValidator = mockk<SeoAllowedKeywordValidator>(relaxed = true)
    private val categoryRedirectChecker = mockk<CategoryRedirectChecker> {
        every { willRedirect(any()) } returns false
    }
    private val capabilitiesClient = FakeCapabilitiesClient()

    private val service = SeoMetadataService(
        stringTranslator = stringTranslator,
        canonicalUrlCommonUtils = canonicalUrlCommonUtils,
        topBrandCategoryPathIdentifiersProvider = mockk<TopBrandCategoryPathIdentifiersProvider>(relaxed = true),
        navigationTreeService = navigationTreeService,
        categoryMetaTagsFetcher = categoryMetaTagsFetcher,
        robotsMetaTagFetcher = robotsMetaTagFetcher,
        actionScopedRequestInformation = actionScopedRequestInformation,
        productPageIndexableChecker = productPageIndexableChecker,
        robotsHeaderSetter = mockk<RobotsHeaderSetter>(relaxed = true),
        seoUrlUtilities = seoUrlUtilities,
        coreHtmlHrefLangsFetcher = mockk<CoreHtmlHrefLangsFetcher>(relaxed = true),
        localeKeyProvider = localeKeyProvider,
        seoKeywordService = seoKeywordService,
        sessionDataProvider = sessionDataProvider,
        capabilitiesClient = capabilitiesClient,
        ogImageDimensionResolver = mockk<OgImageDimensionResolver>(relaxed = true),
        productTypeFilterKeyResolver = productTypeFilterKeyResolver,
        categoryAttributeNameResolver = categoryAttributeNameResolver,
        c4CategoryTreeNodesVisibilityResolver = c4CategoryTreeNodesVisibilityResolver,
        faireDirectLinkValidator = faireDirectLinkValidator,
        faireDirectOgMetaDataFetcher = faireDirectOgMetaDataFetcher,
        transactor = mockk(),
        layoutEntitiesProvider = mockk(),
        seoAllowedKeywordValidator = seoAllowedKeywordValidator,
        productLocalizedDataFetcher = mockk(),
        categoryRedirectChecker = categoryRedirectChecker,
    )

    private val brandToken: Token<BRAND> = "b_123".toToken()
    private val brand = LayoutBrand(token = "b_123", name = "Test brand")

    @BeforeEach
    fun setUpRequestInformation() {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
    }

    @Test
    fun `getFaireDirectMetaData returns empty response when brand alias is invalid`() {
        every { faireDirectLinkValidator.maybeGetValidFaireDirectBrandToken("invalid") } returns null

        assertThat(service.getFaireDirectMetaData("invalid")).isEqualTo(SEOMetaDataResponse())
    }

    @Test
    fun `getFaireDirectMetaData returns noindex metadata with canonical and open graph`() {
        val ogMetaData = OpenGraphMetaData(
            title = "Coffee Wholesale via Faire",
            description = "Sub Domain Description",
            url = "https://www.faire.com/direct/coffee",
        )
        every { faireDirectLinkValidator.maybeGetValidFaireDirectBrandToken("coffee") } returns brandToken
        every {
            faireDirectOgMetaDataFetcher.getFaireDirectOgMetaData(
                brandToken = brandToken,
                brandAlias = "coffee",
            )
        } returns ogMetaData
        every { canonicalUrlCommonUtils.faireDirectCanonicalUrl(brandToken.id) } returns "https://www.faire.com/brand/b_123"
        every { robotsMetaTagFetcher.getRobotsMetaTag(NO_INDEX_TAG, any()) } returns NO_INDEX_TAG

        val response = service.getFaireDirectMetaData("coffee")

        assertThat(response.robotMetaTag?.index).isFalse()
        assertThat(response.robotMetaTag?.follow).isTrue()
        assertThat(response.alternate).isEqualTo(
            Alternate(
                canonical = "https://www.faire.com/brand/b_123",
                languages = mapOf(),
            ),
        )
        assertThat(response.openGraphMetaData).isEqualTo(ogMetaData)
    }

    @Test
    fun `getBrandMetaData wires shouldIndexBrand=false to robotMetaTag index=false`() {
        every { productPageIndexableChecker.shouldIndexBrand(brand) } returns false
        every { robotsMetaTagFetcher.getRobotsMetaTag(NO_INDEX_TAG, any()) } returns NO_INDEX_TAG

        val result = service.getBrandMetaData(brandToken, brand)

        assertThat(result.robotMetaTag?.index).isFalse()
    }

    @Test
    fun `getBrandMetaData wires shouldIndexBrand=true to robotMetaTag index=true`() {
        every { productPageIndexableChecker.shouldIndexBrand(brand) } returns true
        every { robotsMetaTagFetcher.getRobotsMetaTag(null, any()) } returns null

        val result = service.getBrandMetaData(brandToken, brand)

        assertThat(result.robotMetaTag?.index).isTrue()
    }

    @Test
    fun `getCategoryMetaData populates title and description from category meta tags`() {
        every {
            categoryMetaTagsFetcher.get(any())
        } returns mockk(relaxed = true) {
            every { title } returns "Jewelry & Rings | Faire"
            every { metaDescription } returns "Shop wholesale jewelry and rings"
        }

        val result = service.getCategoryMetaData("Jewelry|Rings", brandValue = null)

        assertThat(result.title).isEqualTo("Jewelry & Rings | Faire")
        assertThat(result.description).isEqualTo("Shop wholesale jewelry and rings")
    }

    @Test
    fun `getCategoryMetaData overrides description with suppliers description for non-product-based category`() {
        every {
            categoryMetaTagsFetcher.get(any())
        } returns mockk(relaxed = true) {
            every { title } returns "Wholesale halloween for your store - Faire Canada"
            every { metaDescription } returns "Stock up on brands your customers will love."
        }
        every {
            navigationTree.findCategoryByNavigationPath("Halloween", any())
        } returns Category(isProductBased = null)
        every {
            categoryMetaTagsFetcher.getSuppliersPageMetaTags(any())
        } returns mockk(relaxed = true) {
            every { metaDescription } returns "Discover wholesale Halloween suppliers for your store."
        }
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(any()) } returns "https://www.faire.com/category/halloween"
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(any(), any()) } returns "https://www.faire.com/category/halloween"

        val result = service.getCategoryMetaData("Halloween", brandValue = null)

        assertThat(result.title).isEqualTo("Wholesale halloween for your store - Faire Canada")
        assertThat(result.description).isEqualTo("Discover wholesale Halloween suppliers for your store.")
        assertThat(result.alternate?.canonical).isEqualTo("https://www.faire.com/category/halloween")
    }

    @Test
    fun `getCategoryMetaData keeps category description for product-based category`() {
        every {
            categoryMetaTagsFetcher.get(any())
        } returns mockk(relaxed = true) {
            every { title } returns "Wholesale jewelry | Faire"
            every { metaDescription } returns "Shop wholesale jewelry and more for your store."
        }
        every {
            navigationTree.findCategoryByNavigationPath("Jewelry", any())
        } returns Category(isProductBased = true)
        every {
            categoryMetaTagsFetcher.getSuppliersPageMetaTags(any())
        } returns mockk(relaxed = true) {
            every { metaDescription } returns "Suppliers description that must not be used"
        }

        val result = service.getCategoryMetaData("Jewelry", brandValue = null)

        assertThat(result.description).isEqualTo("Shop wholesale jewelry and more for your store.")
    }

    @Test
    fun `getCategoryMetaData throws not found for C4 path when deep category nodes are disabled`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns false

        assertThatThrownBy {
            service.getCategoryMetaData("Home Decor|Bath|Towels|Hand Towels", brandValue = null)
        }.isNotFound()
    }

    @Test
    fun `getCategoryMetaData throws not found for C4 path that is not in the tree`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
        every { navigationTree.findCategoryByNavigationPath(any(), any()) } returns null

        assertThatThrownBy {
            service.getCategoryMetaData("Home Decor|Bath|Towels|Not Real", brandValue = null)
        }.isNotFound()
    }

    @Test
    fun `getCategoryMetaData builds metadata for a valid C4 node when deep category nodes are enabled`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
        every {
            navigationTree.findCategoryByNavigationPath("Home Decor|Bath|Towels|Hand Towels", any())
        } returns Category(isProductBased = true)
        every {
            categoryMetaTagsFetcher.get(any())
        } returns mockk(relaxed = true) {
            every { title } returns "Wholesale hand towels | Faire"
            every { metaDescription } returns "Shop wholesale hand towels"
        }
        val urlDataSlot = mutableListOf<CategoryPageUrlData>()
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(capture(urlDataSlot), any()) } returns "x"
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(capture(urlDataSlot)) } returns "x"

        val result = service.getCategoryMetaData("Home Decor|Bath|Towels|Hand Towels", brandValue = null)

        assertThat(result.title).isEqualTo("Wholesale hand towels | Faire")
        assertThat(result.description).isEqualTo("Shop wholesale hand towels")
        val urlData = urlDataSlot.first()
        assertThat(urlData.c1).isEqualTo("Home Decor")
        assertThat(urlData.c2).isEqualTo("Bath")
        assertThat(urlData.c3).isEqualTo("Towels")
        assertThat(urlData.c4).isEqualTo("Hand Towels")
    }

    @Test
    fun `getCategoryMetaData builds C4 attribute-name metadata from resolved attribute display name`() {
        enableC4AttributeNamePages()
        stubValidC4AttributeNamePage()

        val result = service.getCategoryMetaData(
            navigationPath = C4_ATTR_NAVIGATION_PATH,
            brandValue = null,
            attributeName = C4_ATTRIBUTE_NAME,
        )

        assertThat(result.title).isEqualTo(C4_ATTR_TITLE)
        assertThat(result.description).isEqualTo(C4_ATTR_DESCRIPTION)
    }

    @Test
    fun `getCategoryMetaData trims whitespace from C4 attributeName`() {
        enableC4AttributeNamePages()
        // Stubs are keyed on the trimmed slug, so the call only resolves if the service trims its input.
        stubValidC4AttributeNamePage()

        val result = service.getCategoryMetaData(
            navigationPath = C4_ATTR_NAVIGATION_PATH,
            brandValue = null,
            attributeName = " $C4_ATTRIBUTE_NAME ",
        )

        assertThat(result.title).isEqualTo(C4_ATTR_TITLE)
    }

    @Test
    fun `getCategoryMetaData passes attributeNameSlug into CategoryPageUrlData for a C4 attribute-name page`() {
        enableC4AttributeNamePages()
        stubValidC4AttributeNamePage()

        val urlDataSlot = mutableListOf<CategoryPageUrlData>()
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(capture(urlDataSlot), any()) } returns "x"
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(capture(urlDataSlot)) } returns "x"

        service.getCategoryMetaData(
            navigationPath = C4_ATTR_NAVIGATION_PATH,
            brandValue = null,
            attributeName = C4_ATTRIBUTE_NAME,
        )

        assertThat(urlDataSlot).isNotEmpty()
        val urlData = urlDataSlot.first()
        assertThat(urlData.attributeNameSlug).isEqualTo(C4_ATTRIBUTE_NAME)
        assertThat(urlData.productType).isNull()
        assertThat(urlData.c1).isEqualTo("Home Decor")
        assertThat(urlData.c2).isEqualTo("Bedding")
        assertThat(urlData.c3).isEqualTo("Sheets")
        assertThat(urlData.c4).isEqualTo("Fitted Sheets")
    }

    @Test
    fun `getCategoryMetaData keys C4 attribute-name meta tags on the C4 navigation path`() {
        enableC4AttributeNamePages()
        stubValidC4AttributeNamePage()
        // The apparel template is derived from the C4's ancestors, so the fetcher must receive the C4 navigation path.
        val filterKeysSlot = mutableListOf<List<String>>()
        every {
            categoryMetaTagsFetcher.getMetaTagsForAttributeNameC4(capture(filterKeysSlot), C4_ATTRIBUTE_DISPLAY_NAME)
        } returns mockk(relaxed = true)

        service.getCategoryMetaData(
            navigationPath = C4_ATTR_NAVIGATION_PATH,
            brandValue = null,
            attributeName = C4_ATTRIBUTE_NAME,
        )

        assertThat(filterKeysSlot.single()).containsExactly("$NAVIGATION_PATH_PREFIX$C4_ATTR_NAVIGATION_PATH")
    }

    @Test
    fun `getCategoryMetaData throws not found for a C4 attribute-name page for logged-in users`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
        every { sessionDataProvider.getOrThrow() } returns FakeRetailerSessionData(Token.generate())

        assertThatThrownBy {
            service.getCategoryMetaData(
                navigationPath = C4_ATTR_NAVIGATION_PATH,
                brandValue = null,
                attributeName = C4_ATTRIBUTE_NAME,
            )
        }.isNotFound()
    }

    @Test
    fun `getCategoryMetaData throws not found for a C4 attribute-name page when deep category nodes are disabled`() {
        every { defaultSessionData.isLoggedOut } returns true
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns false

        assertThatThrownBy {
            service.getCategoryMetaData(
                navigationPath = C4_ATTR_NAVIGATION_PATH,
                brandValue = null,
                attributeName = C4_ATTRIBUTE_NAME,
            )
        }.isNotFound()
    }

    @Test
    fun `getCategoryMetaData throws not found for a C4 attribute-name page when the attribute is invalid`() {
        enableC4AttributeNamePages()
        every { categoryAttributeNameResolver.resolveAttributeDisplayName(any(), any()) } returns null

        assertThatThrownBy {
            service.getCategoryMetaData(
                navigationPath = C4_ATTR_NAVIGATION_PATH,
                brandValue = null,
                attributeName = "not-a-real-attribute",
            )
        }.isNotFound()
    }

    @Test
    fun `getCategoryMetaData applies NO_INDEX when filters query has product_attribute prefix`() {
        withFiltersQueryParam("${PRODUCT_ATTRIBUTE_KEY_PREFIX}Size:King")
        every { robotsMetaTagFetcher.getRobotsMetaTag(NO_INDEX_TAG, any()) } returns NO_INDEX_TAG

        val result = service.getCategoryMetaData("Jewelry|Rings", brandValue = null)

        assertThat(result.robotMetaTag?.index).isFalse()
    }

    @Test
    fun `getCategoryMetaData does not apply NO_INDEX for eco_friendly_product_attribute only`() {
        withFiltersQueryParam("${ECO_FRIENDLY_PRODUCT_ATTRIBUTE_KEY_PREFIX}material:organic")

        val result = service.getCategoryMetaData("Jewelry|Rings", brandValue = null)

        assertThat(result.robotMetaTag?.index).isTrue()
    }

    @Test
    fun `getCategoryMetaData skips productType filter and resolver for logged-in users`() {
        every { sessionDataProvider.getOrThrow() } returns FakeRetailerSessionData(Token.generate())

        val resolverInvocations = mutableListOf<String>()
        every {
            productTypeFilterKeyResolver.resolveFilterKeyForCategory(any(), capture(resolverInvocations))
        } returns "taxonomy_type:DIAMOND_RING"

        val filterKeysSlot = mutableListOf<List<String>>()
        every { categoryMetaTagsFetcher.get(capture(filterKeysSlot)) } returns mockk(relaxed = true)

        service.getCategoryMetaData("Jewelry|Rings", brandValue = null, productType = "diamond-rings")

        assertThat(resolverInvocations).isEmpty()
        assertThat(filterKeysSlot.single()).noneMatch { it.startsWith("taxonomy_type:") }
    }

    @Test
    fun `getCategoryMetaData uses productType filter for logged-out users`() {
        val sessionData = mockk<SessionData>()
        every { sessionDataProvider.getOrThrow() } returns sessionData
        every { sessionData.isLoggedOut } returns true
        every {
            productTypeFilterKeyResolver.resolveFilterKeyForCategory("Jewelry|Rings", "diamond-rings")
        } returns "taxonomy_type:DIAMOND_RING"

        val filterKeysSlot = mutableListOf<List<String>>()
        every { categoryMetaTagsFetcher.get(capture(filterKeysSlot)) } returns mockk(relaxed = true)

        service.getCategoryMetaData("Jewelry|Rings", brandValue = null, productType = "diamond-rings")

        assertThat(filterKeysSlot.single()).contains("taxonomy_type:DIAMOND_RING")
    }

    @Test
    fun `getCategoryMetaData falls back to defaults when fetcher throws`() {
        every { categoryMetaTagsFetcher.get(any()) } throws RuntimeException("boom")

        val urlDataSlot = mutableListOf<CategoryPageUrlData>()
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(capture(urlDataSlot), any()) } returns "x"
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(capture(urlDataSlot)) } returns "x"

        val result = service.getCategoryMetaData("Jewelry|Rings", brandValue = null)

        assertThat(result.title).isEqualTo("Default Faire Title")
        assertThat(result.description).isEqualTo("Default Faire Description")
        assertThat(urlDataSlot).isNotEmpty()
        assertThat(urlDataSlot.first().c1).isEqualTo("Jewelry")
        assertThat(urlDataSlot.first().c2).isEqualTo("Rings")
    }

    private fun withFiltersQueryParam(filtersValue: String) {
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.decodedQueryParams } returns QueryParameters.of("filters" to filtersValue)
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
    }

    @Test
    fun `getSuppliersMetaData populates title from supplier meta tags`() {
        every {
            categoryMetaTagsFetcher.getSuppliersPageMetaTags(any())
        } returns mockk(relaxed = true) {
            every { title } returns "Jewelry suppliers | Faire"
            every { metaDescription } returns "Wholesale jewelry suppliers"
        }

        val result = service.getSuppliersMetaData("Jewelry|Rings", brandValue = null)

        assertThat(result.title).isEqualTo("Jewelry suppliers | Faire")
        assertThat(result.description).isEqualTo("Wholesale jewelry suppliers")
        assertThat(result.alternate?.canonical).isEqualTo("https://www.faire.com/suppliers/jewelry")
    }

    @Test
    fun `getSuppliersMetaData includes brandValue in filter keys`() {
        val filterKeysSlot = mutableListOf<List<String>>()
        every { categoryMetaTagsFetcher.getSuppliersPageMetaTags(capture(filterKeysSlot)) } returns mockk(relaxed = true)

        service.getSuppliersMetaData("Jewelry|Rings", brandValue = "women-owned")

        assertThat(filterKeysSlot.single())
            .contains("navigation_path:Jewelry|Rings")
            .contains("maker_value:women_owned")
    }

    @Test
    fun `getSuppliersMetaData falls back to defaults when fetcher throws`() {
        every { categoryMetaTagsFetcher.getSuppliersPageMetaTags(any()) } throws RuntimeException("boom")

        val result = service.getSuppliersMetaData("Jewelry|Rings", brandValue = null)

        assertThat(result.title).isEqualTo("Default Faire Title")
        assertThat(result.description).isEqualTo("Default Faire Description")
        assertThat(result.alternate?.canonical).isEqualTo("https://www.faire.com/suppliers/jewelry")
    }

    @Test
    fun `suppliersCanonicalUrl receives CategoryPageUrlData parsed from navigation path`() {
        val urlDataSlot = mutableListOf<CategoryPageUrlData>()
        every { canonicalUrlCommonUtils.suppliersCanonicalUrl(capture(urlDataSlot)) } returns "x"

        service.getSuppliersMetaData(
            navigationPath = "Jewelry|Rings|Diamond Rings",
            brandValue = "women-owned",
        )

        assertThat(urlDataSlot).isNotEmpty()
        val urlData = urlDataSlot.first()
        assertThat(urlData.c1).isEqualTo("Jewelry")
        assertThat(urlData.c2).isEqualTo("Rings")
        assertThat(urlData.c3).isEqualTo("Diamond Rings")
        assertThat(urlData.brandValue).isEqualTo("women-owned")
    }

    @Test
    fun `getSuppliersMetaData throws not found for C4 path when C4 category tree nodes are disabled`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns false

        assertThatThrownBy {
            service.getSuppliersMetaData("Home Decor|Bath|Towels|Hand Towels", brandValue = null)
        }.isNotFound()
    }

    @Test
    fun `getSuppliersMetaData throws not found for C4 path that is not in the tree`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
        every { navigationTree.findGeneralCategoryByUrlIds(any()) } returns null

        assertThatThrownBy {
            service.getSuppliersMetaData("Home Decor|Bath|Towels|Not Real", brandValue = null)
        }.isNotFound()
    }

    @Test
    fun `getSuppliersMetaData builds metadata for a valid C4 node when C4 category tree nodes are enabled`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
        every {
            navigationTree.findGeneralCategoryByUrlIds(listOf("Home Decor", "Bath", "Towels", "Hand Towels"))
        } returns mockk()
        every {
            categoryMetaTagsFetcher.getSuppliersPageMetaTags(any())
        } returns mockk(relaxed = true) {
            every { title } returns "Wholesale hand towel suppliers | Faire"
            every { metaDescription } returns "Shop wholesale hand towel suppliers"
        }

        val result = service.getSuppliersMetaData("Home Decor|Bath|Towels|Hand Towels", brandValue = null)

        assertThat(result.title).isEqualTo("Wholesale hand towel suppliers | Faire")
        assertThat(result.description).isEqualTo("Shop wholesale hand towel suppliers")
    }

    @Test
    fun `getSuppliersMetaData does not gate an All Brands path whose effective depth is C3`() {
        every {
            categoryMetaTagsFetcher.getSuppliersPageMetaTags(any())
        } returns mockk(relaxed = true) {
            every { title } returns "All Brands home decor suppliers | Faire"
            every { metaDescription } returns "Shop wholesale home decor suppliers"
        }

        val result = service.getSuppliersMetaData("All Brands|Home Decor|Bath|Towels", brandValue = null)

        assertThat(result.title).isEqualTo("All Brands home decor suppliers | Faire")
    }

    @Test
    fun `categoryCanonicalUrl receives CategoryPageUrlData with productType`() {
        val urlDataSlot = mutableListOf<CategoryPageUrlData>()
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(capture(urlDataSlot), any()) } returns "x"
        every { canonicalUrlCommonUtils.categoryCanonicalUrl(capture(urlDataSlot)) } returns "x"

        service.getCategoryMetaData("Jewelry|Rings", brandValue = "women-owned", productType = "diamond-rings")

        assertThat(urlDataSlot).isNotEmpty()
        assertThat(urlDataSlot.first().productType).isEqualTo("diamond-rings")
        assertThat(urlDataSlot.first().brandValue).isEqualTo("women-owned")
        assertThat(urlDataSlot.first().c1).isEqualTo("Jewelry")
        assertThat(urlDataSlot.first().c2).isEqualTo("Rings")
    }

    @Test
    fun `getDiscoverMetaData falls back to templated title and query-specific description without AI content`() {
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "candles")
        } returns "Shop wholesale candles and more for your store on Faire."
        every { seoKeywordService.getDiscoverPageAiContent(any(), "candles") } returns null

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.title).isEqualTo("Wholesale candles for your store")
        assertThat(result.description).isEqualTo("Shop wholesale candles and more for your store on Faire.")
        assertThat(result.openGraphMetaData?.title).isEqualTo("Wholesale candles for your store")
        assertThat(result.openGraphMetaData?.description)
            .isEqualTo("Shop wholesale candles and more for your store on Faire.")
    }

    @Test
    fun `getDiscoverMetaData uses AI description when present`() {
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            seoKeywordService.getDiscoverPageAiContent(any(), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Discover wholesale candles from top independent brands on Faire.",
            query = "candles",
        )

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.title).isEqualTo("Wholesale candles for your store")
        assertThat(result.description).isEqualTo("Discover wholesale candles from top independent brands on Faire.")
        assertThat(result.openGraphMetaData?.title).isEqualTo("Wholesale candles for your store")
        assertThat(result.openGraphMetaData?.description)
            .isEqualTo("Discover wholesale candles from top independent brands on Faire.")
    }

    @Test
    fun `getDiscoverMetaData ignores blank AI description and uses templated fallback`() {
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "candles")
        } returns "Shop wholesale candles and more for your store on Faire."
        every {
            seoKeywordService.getDiscoverPageAiContent(any(), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "",
            query = "candles",
        )

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.title).isEqualTo("Wholesale candles for your store")
        assertThat(result.description).isEqualTo("Shop wholesale candles and more for your store on Faire.")
    }

    @Test
    fun `getDiscoverMetaData uses templated description fallback for company name or IP terms`() {
        every { seoUrlUtilities.normalizeSearchTerm("chanel") } returns "chanel"
        every { seoAllowedKeywordValidator.isCompanyNameOrIpTerm("chanel") } returns true
        every {
            stringTranslator.get("discover_page.hero_banner.title.search_results", mapOf("searchQuery" to "chanel"))
        } returns "Search results for chanel"
        every {
            stringTranslator.get("discover_page.meta_description.search_results", mapOf("searchQuery" to "chanel"))
        } returns "Shop wholesale search results for chanel and more."
        every { seoKeywordService.getDiscoverPageAiContent(any(), "chanel") } returns null

        val result = service.getDiscoverMetaData("chanel")

        assertThat(result.title).isEqualTo("Search results for chanel")
        assertThat(result.description).isEqualTo("Shop wholesale search results for chanel and more.")
        assertThat(result.openGraphMetaData?.description)
            .isEqualTo("Shop wholesale search results for chanel and more.")
    }

    @Test
    fun `getDiscoverMetaData uses country-specific AI description`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH_CA
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.CAN, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Shop wholesale candles from independent brands in Canada.",
            query = "candles",
        )
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.USA, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Shop wholesale candles from independent brands in the USA.",
            query = "candles",
        )

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.description)
            .isEqualTo("Shop wholesale candles from independent brands in Canada.")
        assertThat(result.openGraphMetaData?.description)
            .isEqualTo("Shop wholesale candles from independent brands in Canada.")
    }

    @Test
    fun `getDiscoverMetaData uses USA AI description for default English locale`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.CAN, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Shop wholesale candles from independent brands in Canada.",
            query = "candles",
        )
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.USA, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Shop wholesale candles from independent brands in the USA.",
            query = "candles",
        )

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.description)
            .isEqualTo("Shop wholesale candles from independent brands in the USA.")
    }

    @Test
    fun `getDiscoverMetaData uses templated description when country has no AI row`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH_GB
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "candles")
        } returns "Shop wholesale candles and more for your store on Faire."
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.GBR, Language.ENG), "candles")
        } returns null
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.USA, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Shop wholesale candles from independent brands in the USA.",
            query = "candles",
        )

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.description).isEqualTo("Shop wholesale candles and more for your store on Faire.")
    }

    @Test
    fun `getDiscoverMetaData uses templated description when country AI row is blank`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH_CA
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "candles")
        } returns "Shop wholesale candles and more for your store on Faire."
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.CAN, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "",
            query = "candles",
        )
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.USA, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Shop wholesale candles from independent brands in the USA.",
            query = "candles",
        )

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.description).isEqualTo("Shop wholesale candles and more for your store on Faire.")
    }

    @Test
    fun `getDiscoverMetaData uses language-specific AI description`() {
        every { localeKeyProvider.get() } returns LocaleKey.FRENCH
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.FRA, Language.FRA), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Découvrez des bougies en gros de marques indépendantes.",
            query = "candles",
        )
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.USA, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Shop wholesale candles from independent brands in the USA.",
            query = "candles",
        )

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.description)
            .isEqualTo("Découvrez des bougies en gros de marques indépendantes.")
    }

    @Test
    fun `getDiscoverMetaData uses templated description when locale has no AI row`() {
        every { localeKeyProvider.get() } returns LocaleKey.FRENCH
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "candles")
        } returns "Shop wholesale candles and more for your store on Faire."
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.FRA, Language.FRA), "candles")
        } returns null
        every {
            seoKeywordService.getDiscoverPageAiContent(LocaleKey(Country.USA, Language.ENG), "candles")
        } returns GetDiscoverPageAiContentResponse(
            metaDescriptionAiText = "Shop wholesale candles from independent brands in the USA.",
            query = "candles",
        )

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.description).isEqualTo("Shop wholesale candles and more for your store on Faire.")
    }

    @Test
    fun `getDiscoverMetaData indexes pages whose query is in the internal keyword pipeline`() {
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every { seoKeywordService.isInternalPopularKeyword("candles", any()) } returns true
        every { seoKeywordService.getDiscoverPageAiContent(any(), "candles") } returns null
        every { robotsMetaTagFetcher.getRobotsMetaTag(INDEX_FOLLOW_TAG, any()) } returns INDEX_FOLLOW_TAG
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "candles")
        } returns "Shop wholesale candles and more for your store on Faire."

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.robotMetaTag).isEqualTo(RobotMetaTag(index = true, follow = true))
    }

    @Test
    fun `getDiscoverMetaData indexes pages whose query is only in the external keyword pipeline`() {
        every { seoUrlUtilities.normalizeSearchTerm("dfs-keyword") } returns "dfs keyword"
        every { seoKeywordService.isExternalPopularKeyword("dfs-keyword", any()) } returns true
        every { seoKeywordService.getDiscoverPageAiContent(any(), "dfs keyword") } returns null
        every { robotsMetaTagFetcher.getRobotsMetaTag(INDEX_FOLLOW_TAG, any()) } returns INDEX_FOLLOW_TAG
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "dfs keyword")
        } returns "Wholesale dfs keyword for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "dfs keyword")
        } returns "Shop wholesale dfs keyword and more for your store on Faire."

        val result = service.getDiscoverMetaData("dfs-keyword")

        assertThat(result.robotMetaTag).isEqualTo(RobotMetaTag(index = true, follow = true))
    }

    @Test
    fun `getDiscoverMetaData keeps fetcher noindex when a pipeline query has restricted request params`() {
        every { seoUrlUtilities.normalizeSearchTerm("candles") } returns "candles"
        every { seoKeywordService.isInternalPopularKeyword("candles", any()) } returns true
        every { seoKeywordService.getDiscoverPageAiContent(any(), "candles") } returns null
        every { robotsMetaTagFetcher.getRobotsMetaTag(INDEX_FOLLOW_TAG, any()) } returns NONE_TAG
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "candles")
        } returns "Wholesale candles for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "candles")
        } returns "Shop wholesale candles and more for your store on Faire."

        val result = service.getDiscoverMetaData("candles")

        assertThat(result.robotMetaTag).isEqualTo(RobotMetaTag(index = false, follow = false))
    }

    @Test
    fun `getDiscoverMetaData noindexes pages whose query is not in the keyword pipeline`() {
        every { seoUrlUtilities.normalizeSearchTerm("unpopular-term") } returns "unpopular term"
        every { seoKeywordService.isInternalPopularKeyword("unpopular-term", any()) } returns false
        every { seoKeywordService.isExternalPopularKeyword("unpopular-term", any()) } returns false
        every { seoKeywordService.getDiscoverPageAiContent(any(), "unpopular term") } returns null
        every { robotsMetaTagFetcher.getRobotsMetaTag(NO_INDEX_TAG, any()) } returns NO_INDEX_TAG
        every {
            stringTranslator.get("discover_page.hero_banner.title.default", "unpopular term")
        } returns "Wholesale unpopular term for your store"
        every {
            stringTranslator.get("discover_page.meta_description.default", "unpopular term")
        } returns "Shop wholesale unpopular term and more for your store on Faire."

        val result = service.getDiscoverMetaData("unpopular-term")

        assertThat(result.robotMetaTag).isEqualTo(RobotMetaTag(index = false, follow = true))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "CATEGORY | noindex | signIn | www.faire.com | SIGN_IN_OR_SIGN_UP_PARAM | false",
            "SEARCH | noindex | SIGNUP | direct.faire.com | SIGN_IN_OR_SIGN_UP_PARAM | false",
            "FAIRE_DIRECT | none | fdb | direct.faire.com | FAIRE_DIRECT_BRAND_PARAM | true",
            "BRAND | none | | direct.faire.com | NON_WWW_SUBDOMAIN | true",
            "DISCOVER | noindex | | www.faire.com | DEFAULT_TAG | true",
            "PRODUCT | none | | www.faire.com | DEFAULT_TAG | false",
        ],
    )
    fun `noindex responses count the page type and highest priority reason without changing robots tags`(
        pageType: RobotMetaTagPageType,
        defaultTag: String,
        queryParam: String?,
        host: String,
        reason: NoIndexReason,
        follow: Boolean,
    ) {
        givenSeoRequest(host = host, queryParam = queryParam)
        every { robotsMetaTagFetcher.getRobotsMetaTag(any(), any()) } returns if (follow) NO_INDEX_TAG else NONE_TAG

        val response = service.globalSeoMetaDataResponse(pageType, defaultTag)

        assertThat(response.robotMetaTag).isEqualTo(RobotMetaTag(index = false, follow = follow))
        assertThatMetric(RobotMetaTagNoIndexMetric)
            .withLabels(
                RobotMetaTagNoIndexMetric.Labels.PAGE_TYPE withValue pageType,
                RobotMetaTagNoIndexMetric.Labels.NO_INDEX_REASON withValue reason,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `unrecognized noindex decision counts the unknown reason`() {
        givenSeoRequest()
        every { robotsMetaTagFetcher.getRobotsMetaTag(any(), any()) } returns NO_INDEX_TAG

        val response = service.globalSeoMetaDataResponse(RobotMetaTagPageType.GENERAL)

        assertThat(response.robotMetaTag).isEqualTo(RobotMetaTag(index = false, follow = true))
        assertThatMetric(RobotMetaTagNoIndexMetric)
            .withLabels(
                RobotMetaTagNoIndexMetric.Labels.PAGE_TYPE withValue RobotMetaTagPageType.GENERAL,
                RobotMetaTagNoIndexMetric.Labels.NO_INDEX_REASON withValue NoIndexReason.UNKNOWN,
            )
            .hasCountOf(1)
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = [INDEX_FOLLOW_TAG])
    fun `indexable responses do not count a noindex decision`(robotTag: String?) {
        givenSeoRequest()
        every { robotsMetaTagFetcher.getRobotsMetaTag(any(), any()) } returns robotTag

        val response = service.globalSeoMetaDataResponse(RobotMetaTagPageType.CATEGORY)

        assertThat(response.robotMetaTag).isEqualTo(RobotMetaTag(index = true, follow = true))
        assertThatMetric(RobotMetaTagNoIndexMetric).withAnyLabels().recordedNoMetrics()
    }

    @ParameterizedTest
    @CsvSource("false, Googlebot", "true, unrelated-crawler")
    fun `noindex responses outside SEO bot traffic do not count a decision`(isRobot: Boolean, userAgent: String) {
        givenSeoRequest(isRobot = isRobot, userAgentValue = userAgent)
        every { robotsMetaTagFetcher.getRobotsMetaTag(any(), any()) } returns NO_INDEX_TAG

        val response = service.globalSeoMetaDataResponse(RobotMetaTagPageType.CATEGORY, NO_INDEX_TAG)

        assertThat(response.robotMetaTag).isEqualTo(RobotMetaTag(index = false, follow = true))
        assertThatMetric(RobotMetaTagNoIndexMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun givenSeoRequest(
        host: String = "www.faire.com",
        queryParam: String? = null,
        isRobot: Boolean = true,
        userAgentValue: String = "Googlebot",
    ) {
        val requestInformation = mockk<RequestInformation> {
            every { decodedQueryParams } returns if (queryParam == null) {
                QueryParameters.EMPTY
            } else {
                QueryParameters.of(queryParam to "value")
            }
            every { currentUrl } returns "https://$host/".toHttpUrl()
            every { userAgent } returns UserAgent.from(userAgentValue)
        }
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
        every { defaultSessionData.isRobot } returns isRobot
        every { sessionDataProvider.get() } returns defaultSessionData
    }

    private fun enableC4AttributeNamePages() {
        every { defaultSessionData.isLoggedOut } returns true
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
    }

    /**
     * Stubs the resolvers for a valid C4 attribute-name page so the (c4NavigationPath, attributeName) pair resolves
     * to [C4_ATTRIBUTE_DISPLAY_NAME] and renders [C4_ATTR_TITLE] / [C4_ATTR_DESCRIPTION].
     */
    private fun stubValidC4AttributeNamePage(
        c4NavigationPath: String = C4_ATTR_NAVIGATION_PATH,
        attributeName: String = C4_ATTRIBUTE_NAME,
    ) {
        every {
            categoryAttributeNameResolver.resolveAttributeDisplayName(c4NavigationPath, attributeName)
        } returns C4_ATTRIBUTE_DISPLAY_NAME
        every {
            categoryMetaTagsFetcher.getMetaTagsForAttributeNameC4(any(), C4_ATTRIBUTE_DISPLAY_NAME)
        } returns mockk(relaxed = true) {
            every { title } returns C4_ATTR_TITLE
            every { metaDescription } returns C4_ATTR_DESCRIPTION
        }
    }
}
