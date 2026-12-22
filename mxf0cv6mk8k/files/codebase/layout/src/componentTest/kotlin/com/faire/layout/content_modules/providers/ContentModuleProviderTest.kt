package com.faire.layout.content_modules.providers

import com.faire.api.ApiException.Companion.badRequest
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.category.TreeTypeAndUserGroup
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.images.ImageTags.CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.images.ImageTags.LOGGED_OUT_SQUARE_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.TestActionScopedLayoutRetailerModule
import com.faire.layout.content.RelatedCategory
import com.faire.layout.content_modules.ContentModuleParseException
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTreeType
import com.faire.proto.data.Image
import com.faire.proto.data.UserGroup
import com.faire.recommendations.search_terms.ImageQueriesProvider
import com.faire.seo.C4AndC5TopImagesDynamoProvider
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.CategoryNameConfiguration
import com.faire.seo.providers.content_modules.ContentModuleProvidersTestHelper.createAeoModulesForArticlesTable
import com.faire.seo.providers.content_modules.ContentModuleProvidersTestHelper.createAeoModulesForCategoryPagesTable
import com.faire.seo.providers.content_modules.ContentModuleProvidersTestHelper.createArticleMetadataTable
import com.faire.seo.providers.content_modules.ContentModuleProvidersTestHelper.putAeoModuleForArticle
import com.faire.seo.providers.content_modules.ContentModuleProvidersTestHelper.putAeoModuleForCategoryPage
import com.faire.seo.providers.content_modules.ContentModuleProvidersTestHelper.putArticleMetadata
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// LocaleKey.ENGLISH (country = null, language = ENG) is what the API layer passes for visitors
// whose (session country, ENG) overlay falls outside the SEO subfolder whitelist; the resolver
// converts that to "en-us".
private val LOCALE_KEY = LocaleKey.ENGLISH
private const val LOCALE = "en-us"

// LocaleKey.GERMAN maps to "de" via the resolver — used to drive the en-us fallback path.
private val NON_DEFAULT_LOCALE_KEY = LocaleKey.GERMAN
private const val NON_DEFAULT_LOCALE = "de"

private const val ARTICLE_ID_1 = "art_candle_colors"
private const val URL_IDENTIFIER_1 = "/home-decor/bath/candle-colors"
private const val ARTICLE_LINK_SUFFIX_1 = "/hub/home-decor/bath/candle-colors"
private const val TITLE_1 = "Candle Colors"

private const val ARTICLE_ID_2 = "art_bath_decor"
private const val URL_IDENTIFIER_2 = "/home-decor/bath/bath-decor"
private const val ARTICLE_LINK_SUFFIX_2 = "/hub/home-decor/bath/bath-decor"
private const val TITLE_2 = "Bath Decor"

private const val CATEGORY_PATH_IDENTIFIER = "home_living|bath|bath_decor"
private const val APPAREL_C4_CATEGORY_PATH_IDENTIFIER = "apparel|mens_apparel_2|costumes|workwear"
private const val APPAREL_C4_URL_IDENTIFIER = "/apparel/men/costumes/workwear/some-slug"
private const val OTHER_CATEGORY_PATH_IDENTIFIER = "home_living|kitchen|knives"

private const val MODULE_CONTENT_INTRO = "Intro markdown"
private const val MODULE_CONTENT_BODY = "Body markdown"
private const val MODULE_CONTENT_OUTRO = "Outro markdown"
private const val MALFORMED_METADATA_BLOB = "not json"

private const val BRANDS_ARTICLE_MODULE_TYPE = "brands_article"
private const val BRANDS_TABLE_MODULE_TYPE = "brands_table"
private const val TEXT_MODULE_TYPE = "text"

private const val TOP_BRANDS_METHODOLOGY_BLOCKQUOTE =
    "> Top brands are determined automatically from sales data. We feature a selection of the brands with the " +
        "highest gross merchandise value in that category on Faire over the past trailing 12 months. This list " +
        "refreshes periodically once every 8 weeks to reflect updated sales data."

private const val UNTRANSLATED_METHODOLOGY_BLOCKQUOTE = "> layout.aeo.top_brands.methodology"

@Suppress("LargeClass")
@MiskTest(startService = false)
@TagProductArea(ProductArea.SEO)
internal class ContentModuleProviderTest {
    @MiskTestModule
    val module = Modules.override(
        object : KAbstractModule() {
            override fun configure() {
                install(LayoutComponentTestModule(installSettingsModules = true))
                install(FakeAmazonDynamoDbModule())
                install(TestActionScopedLayoutRetailerModule)
                install(TestStringTranslatorModule)
                install(TestAmazonS3Module)
                bindSet<RedisBackedDataProvider<*, *>> {}
                bind<CategoryTreeService>().toInstance(fakeCategoryTreeService)
                bind<CategoryMetaTagsFetcher>().toInstance(fakeCategoryMetaTagsFetcher)
                bind<C4AndC5TopImagesDynamoProvider>().toInstance(fakeC4AndC5TopImagesDynamoProvider)
                bind<ImageQueriesProvider>().toInstance(fakeImageQueriesProvider)
            }
        },
    ).with(
        object : KAbstractModule() {
            override fun configure() {
                // LayoutComponentTestModule binds the throwing FakeTransactor; override it with one
                // that runs the read block against a mock session so the C4/C5 image lookup resolves.
                bind<Transactor>().toInstance(fakeTransactor)
            }
        },
    )

    // Mutable in-memory category tree backing the fake CategoryTreeService. Tests append to this
    // list before invoking the provider; the fake re-reads it on each call so changes are visible.
    private val fakeGeneralCategories: MutableList<Category> = mutableListOf()

    private val fakeApparelCategories: MutableList<Category> = mutableListOf()
    private val fakeCallerUserGroups: MutableList<UserGroup> = mutableListOf()
    private val fakeCategoryTreeService: CategoryTreeService = mockk(relaxed = true) {
        every { getDefaultTree(localeKey = any(), countryOverride = any()) } answers {
            categoryTreeOf(fakeGeneralCategories)
        }
        every {
            getDefaultUnfilteredTree(
                localeKey = any(),
                countryOverride = any(),
                bypassAllNavigationCriteriaFilters = any(),
            )
        } answers {
            categoryTreeOf(fakeGeneralCategories + fakeApparelCategories)
        }
        every { getRetailerTreeTypeAndUserGroup(any()) } answers {
            TreeTypeAndUserGroup(
                treeType = CategoryTreeType.CONTROL,
                userGroup = fakeCallerUserGroups.lastOrNull() ?: UserGroup.CORE,
            )
        }
        every {
            getTree(
                retailerToken = any(),
                userGroup = any(),
                shouldSortByDisplayName = any(),
                localeKey = any(),
                countryOverride = any(),
            )
        } answers {
            when (secondArg<UserGroup?>()) {
                UserGroup.CORE -> categoryTreeOf(fakeGeneralCategories)
                UserGroup.APPAREL -> categoryTreeOf(fakeApparelCategories)
                else -> categoryTreeOf(listOf())
            }
        }
    }

    // Default behavior: every CategoryMetaTagsFetcher.getCategoryName(...) call returns a
    // deterministic stub so the CTA template substitution is observable. Individual tests can
    // override this default to throw or return a specific value.
    private val fakeCategoryMetaTagsFetcher: CategoryMetaTagsFetcher = mockk(relaxed = true) {
        every {
            getCategoryName(
                pathIdentifier = any(),
                categoryNameConfig = CategoryNameConfiguration.STANDARD_OVERRIDE,
                navigationTree = any(),
            )
        } answers {
            "Display name for ${firstArg<String>()}"
        }
    }

    // Backs the C4/C5 "top images" lookup: category path identifier → ordered image token ids.
    // C4/C5 article urls read the first token here; everything else leaves it empty so no image is
    // resolved from the table.
    private val fakeImageTokenIdsByCategoryPathId: MutableMap<String, List<String>> = mutableMapOf()
    private val fakeC4AndC5TopImagesDynamoProvider: C4AndC5TopImagesDynamoProvider = mockk(relaxed = true) {
        every { get(any<List<String>>()) } answers {
            firstArg<List<String>>().mapNotNull { key ->
                fakeImageTokenIdsByCategoryPathId[key]?.let { ids -> key to ids.map { it.toToken<IMAGE>() } }
            }.toMap()
        }
    }

    // Backs token → Image resolution: image token id → Image. Mirrors ImageQueriesProvider, which
    // is unordered and silently drops ids it cannot resolve.
    private val fakeImagesByTokenId: MutableMap<String, Image> = mutableMapOf()
    private val fakeImageQueriesProvider: ImageQueriesProvider = mockk(relaxed = true) {
        every { findByTokens(any(), any()) } answers {
            secondArg<Collection<String>>().mapNotNull { tokenId -> fakeImagesByTokenId[tokenId] }
        }
    }

    // Runs the read block against a mock session so the C4/C5 image lookup can resolve tokens; the
    // bound FakeTransactor throws on every call.
    private val fakeTransactor: Transactor = mockk(relaxed = true) {
        every { callReplicaReadOnly<Any>(any()) } answers {
            firstArg<(ReadSession) -> Any>().invoke(mockk(relaxed = true))
        }
    }

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var contentModuleProvider: ContentModuleProvider

    @BeforeEach
    fun setUp() {
        createArticleMetadataTable(faireDynamoDBClient)
        createAeoModulesForArticlesTable(faireDynamoDBClient)
        createAeoModulesForCategoryPagesTable(faireDynamoDBClient)
        fakeGeneralCategories.clear()
        fakeApparelCategories.clear()
        fakeCallerUserGroups.clear()
        fakeImageTokenIdsByCategoryPathId.clear()
        fakeImagesByTokenId.clear()
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale returns modules sorted by ordering with article link and title`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        seedArticleMetadata(articleId = ARTICLE_ID_2, urlIdentifier = URL_IDENTIFIER_2, title = TITLE_2)
        // Insert in reverse order to prove the sort step is doing the work.
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_2",
            locale = LOCALE,
            content = MODULE_CONTENT_BODY,
            ordering = 2L,
            articleId = ARTICLE_ID_2,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val modules = contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(CATEGORY_PATH_IDENTIFIER, LOCALE_KEY)

        assertThat(modules).hasSize(2)
        with(modules[0]) {
            assertThat(ContentModuleProviderTestHelpers.textOf(content)).isEqualTo(MODULE_CONTENT_INTRO)
            assertThat(articleLinkSuffix).isEqualTo(ARTICLE_LINK_SUFFIX_1)
            assertThat(articleTitle).isEqualTo(TITLE_1)
        }
        with(modules[1]) {
            assertThat(ContentModuleProviderTestHelpers.textOf(content)).isEqualTo(MODULE_CONTENT_BODY)
            assertThat(articleLinkSuffix).isEqualTo(ARTICLE_LINK_SUFFIX_2)
            assertThat(articleTitle).isEqualTo(TITLE_2)
        }
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale throws when a referenced article has no metadata row`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_2",
            locale = LOCALE,
            content = MODULE_CONTENT_OUTRO,
            ordering = 2L,
            articleId = ARTICLE_ID_2,
        )

        assertThatThrownBy {
            contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(CATEGORY_PATH_IDENTIFIER, LOCALE_KEY)
        }
            .isInstanceOf(IncompleteContentModuleException::class.java)
            .hasMessageContaining("mod_2")
            .hasMessageContaining(CATEGORY_PATH_IDENTIFIER)
            .hasMessageContaining(LOCALE)
            .hasMessageContaining(ARTICLE_ID_2)
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale throws when a module is missing required attributes`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_missing_content",
            locale = LOCALE,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        assertThatThrownBy {
            contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(CATEGORY_PATH_IDENTIFIER, LOCALE_KEY)
        }
            .isInstanceOf(IncompleteContentModuleException::class.java)
            .hasMessageContaining("mod_missing_content")
            .hasMessageContaining(CATEGORY_PATH_IDENTIFIER)
            .hasMessageContaining(LOCALE)
            .hasMessageContaining("content")
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale deduplicates metadata lookups across modules`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_2",
            locale = LOCALE,
            content = MODULE_CONTENT_BODY,
            ordering = 2L,
            articleId = ARTICLE_ID_1,
        )

        val modules = contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(CATEGORY_PATH_IDENTIFIER, LOCALE_KEY)

        assertThat(modules.map { it.articleLinkSuffix }).containsOnly(ARTICLE_LINK_SUFFIX_1)
        assertThat(modules.map { it.articleTitle }).containsOnly(TITLE_1)
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale returns empty list when no rows exist`() {
        assertThat(
            contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(CATEGORY_PATH_IDENTIFIER, LOCALE_KEY),
        ).isEmpty()
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale falls back to en-us when no rows exist at the caller's locale`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        // Only seed rows at en-us; the German caller should still receive them via the fallback.
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val modules = contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
            CATEGORY_PATH_IDENTIFIER,
            NON_DEFAULT_LOCALE_KEY,
        )

        assertThat(modules.map { ContentModuleProviderTestHelpers.textOf(it.content) }).containsExactly(MODULE_CONTENT_INTRO)
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale returns empty list when no rows exist at the caller's locale or at en-us`() {
        // No rows seeded at any locale.
        val modules = contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
            CATEGORY_PATH_IDENTIFIER,
            NON_DEFAULT_LOCALE_KEY,
        )

        assertThat(modules).isEmpty()
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale appends the top-brands methodology as a trailing piece of a brands_table module`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_1",
            locale = LOCALE,
            moduleType = BRANDS_TABLE_MODULE_TYPE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val modules = contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
            CATEGORY_PATH_IDENTIFIER,
            LOCALE_KEY,
        )

        assertThat(ContentModuleProviderTestHelpers.textsOf(modules.single().content))
            .containsExactly(MODULE_CONTENT_INTRO, TOP_BRANDS_METHODOLOGY_BLOCKQUOTE)
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale leaves a module of another type unchanged`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_1",
            locale = LOCALE,
            moduleType = TEXT_MODULE_TYPE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val modules = contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
            CATEGORY_PATH_IDENTIFIER,
            LOCALE_KEY,
        )

        assertThat(ContentModuleProviderTestHelpers.textsOf(modules.single().content)).containsExactly(MODULE_CONTENT_INTRO)
    }

    @Test
    fun `getCategoryPageModulesByPathIdAndLocale renders the top-brands methodology at the locale the modules are served at`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_1",
            locale = NON_DEFAULT_LOCALE,
            moduleType = BRANDS_TABLE_MODULE_TYPE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val modules = contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
            CATEGORY_PATH_IDENTIFIER,
            NON_DEFAULT_LOCALE_KEY,
        )

        assertThat(ContentModuleProviderTestHelpers.textsOf(modules.single().content))
            .containsExactly(MODULE_CONTENT_INTRO, UNTRANSLATED_METHODOLOGY_BLOCKQUOTE)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale returns populated Article using metadata from urlIdentifier lookup`() {
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "Home Decor",
                image = null,
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|bath",
                        urlId = "Bath",
                        image = null,
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "home_living|bath|bath_decor",
                                urlId = "Bath Decor",
                                image = null,
                            ),
                        ),
                    ),
                ),
            ),
        )
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_2",
            content = MODULE_CONTENT_BODY,
            ordering = 2L,
        )
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "cat_mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)

        assertThat(article).isNotNull()
        with(article!!) {
            assertThat(metadata?.urlIdentifier).isEqualTo(URL_IDENTIFIER_1)
            assertThat(metadata?.title).isEqualTo(TITLE_1)
            assertThat(metadata?.relatedCategories).containsExactly(
                RelatedCategory(
                    categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                    categoryPageUrlSuffix = "/category/Home%20Decor/subcategory/Bath/Bath%20Decor",
                    categoryPageUrlCta = "Shop display name for $CATEGORY_PATH_IDENTIFIER on Faire",
                ),
            )
            assertThat(modules.map { ContentModuleProviderTestHelpers.textOf(it.content) })
                .containsExactly(MODULE_CONTENT_INTRO, MODULE_CONTENT_BODY)
        }
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale returns null when metadata row is missing`() {
        assertThat(
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY),
        ).isNull()
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale throws when article_id attribute is missing`() {
        seedNamedC1C2Tree()
        putArticleMetadata(
            client = faireDynamoDBClient,
            urlIdentifier = URL_IDENTIFIER_1,
            locale = LOCALE,
            metadata = ContentModuleProviderTestHelpers.buildMetadataBlob(urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1),
        )

        assertThatThrownBy {
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)
        }
            .isInstanceOf(IncompleteContentModuleException::class.java)
            .hasMessageContaining(URL_IDENTIFIER_1)
            .hasMessageContaining(LOCALE)
            .hasMessageContaining("article_id")
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale throws when metadata attribute is missing`() {
        seedNamedC1C2Tree()
        putArticleMetadata(
            client = faireDynamoDBClient,
            urlIdentifier = URL_IDENTIFIER_1,
            locale = LOCALE,
            articleId = ARTICLE_ID_1,
        )

        assertThatThrownBy {
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)
        }
            .isInstanceOf(IncompleteContentModuleException::class.java)
            .hasMessageContaining(URL_IDENTIFIER_1)
            .hasMessageContaining(LOCALE)
            .hasMessageContaining("metadata")
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale returns null when no modules exist for the article`() {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)

        assertThat(
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY),
        ).isNull()
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale throws when a module is missing ordering`() {
        seedNamedC1C2Tree()
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_missing_ordering",
            content = MODULE_CONTENT_BODY,
        )

        assertThatThrownBy { contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY) }
            .isInstanceOf(IncompleteContentModuleException::class.java)
            .hasMessageContaining("mod_missing_ordering")
            .hasMessageContaining("ordering")
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale throws when a module is missing content`() {
        seedNamedC1C2Tree()
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_missing_content",
            ordering = 3L,
        )

        assertThatThrownBy { contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY) }
            .isInstanceOf(IncompleteContentModuleException::class.java)
            .hasMessageContaining("mod_missing_content")
            .hasMessageContaining("content")
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale propagates ContentModuleParseException from metadata parsing`() {
        seedNamedC1C2Tree()
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
        putArticleMetadata(
            client = faireDynamoDBClient,
            urlIdentifier = URL_IDENTIFIER_1,
            locale = LOCALE,
            articleId = ARTICLE_ID_1,
            metadata = MALFORMED_METADATA_BLOB,
        )

        assertThatThrownBy { contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY) }
            .isInstanceOf(ContentModuleParseException::class.java)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale builds a real c4 related category URL without a product-type segment`() {
        // A C4 related category path identifier that is a real node resolves to a full C4 URL. There
        // is no longer any product-type synthesis: the 4th segment is treated as a real category.
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "Home Decor",
                image = null,
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|bath",
                        urlId = "Bath",
                        image = null,
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = CATEGORY_PATH_IDENTIFIER,
                                urlId = "Bath Decor",
                                image = null,
                            ).copy(
                                subCategories = listOf(
                                    Category(
                                        pathIdentifier = "$CATEGORY_PATH_IDENTIFIER|towels",
                                        urlId = "Towels",
                                        treeLevel = 4,
                                        type = Category.Type.PRODUCT,
                                        isProductBased = true,
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
        val c4PathIdentifier = "$CATEGORY_PATH_IDENTIFIER|towels"
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = c4PathIdentifier,
            moduleId = "cat_mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)

        assertThat(article?.metadata?.relatedCategories).containsExactly(
            RelatedCategory(
                categoryPathIdentifier = c4PathIdentifier,
                categoryPageUrlSuffix = "/category/Home%20Decor/subcategory/Bath/Bath%20Decor/Towels",
                categoryPageUrlCta = "Shop display name for $c4PathIdentifier on Faire",
            ),
        )
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale leaves the related category URL null when the categoryPathIdentifier is not a real category`() {
        // A C4 (or stale) path identifier that does not resolve to a real node yields no URL and no
        // CTA, rather than falling back to a C3 product-type page that would 404.
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "Home Decor",
                image = null,
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|bath",
                        urlId = "Bath",
                        image = null,
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = CATEGORY_PATH_IDENTIFIER,
                                urlId = "Bath Decor",
                                image = null,
                            ),
                        ),
                    ),
                ),
            ),
        )
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
        val c4PathIdentifier = "$CATEGORY_PATH_IDENTIFIER|not-a-real-c4"
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = c4PathIdentifier,
            moduleId = "cat_mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)

        assertThat(article?.metadata?.relatedCategories).containsExactly(
            RelatedCategory(
                categoryPathIdentifier = c4PathIdentifier,
                categoryPageUrlSuffix = null,
                categoryPageUrlCta = null,
            ),
        )
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale leaves categoryPageUrlCta null when categoryPageUrlSuffix is null`() {
        seedNamedC1C2Tree()
        // The tree is seeded only so the article url validates. The related category
        // (home_living|bath|bath_decor) is not in it, so resolveCategoryPageUrlSuffix returns null.
        // The CTA must also be null in that case so we never emit a CTA without a destination.
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "cat_mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)

        assertThat(article?.metadata?.relatedCategories).containsExactly(
            RelatedCategory(
                categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                categoryPageUrlSuffix = null,
                categoryPageUrlCta = null,
            ),
        )
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale leaves categoryPageUrlCta null when getCategoryName throws BadRequestException`() {
        // CategoryMetaTagsFetcher.getCategoryName throws ApiException.badRequest for path
        // identifiers it doesn't know about. We catch that and degrade to a null CTA rather
        // than failing the article fetch.
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "Home Decor",
                image = null,
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|bath",
                        urlId = "Bath",
                        image = null,
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "home_living|bath|bath_decor",
                                urlId = "Bath Decor",
                                image = null,
                            ),
                        ),
                    ),
                ),
            ),
        )
        every {
            fakeCategoryMetaTagsFetcher.getCategoryName(
                pathIdentifier = CATEGORY_PATH_IDENTIFIER,
                categoryNameConfig = CategoryNameConfiguration.STANDARD_OVERRIDE,
                navigationTree = any(),
            )
        } throws badRequest("Invalid categoryPathIdentifier: $CATEGORY_PATH_IDENTIFIER")
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "cat_mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)

        assertThat(article?.metadata?.relatedCategories).containsExactly(
            RelatedCategory(
                categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                categoryPageUrlSuffix = "/category/Home%20Decor/subcategory/Bath/Bath%20Decor",
                categoryPageUrlCta = null,
            ),
        )
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale preserves all-caps tokens like DIY when lowercasing the categoryName for the CTA`() {
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "Home Decor",
                image = null,
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|bath",
                        urlId = "Bath",
                        image = null,
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "home_living|bath|bath_decor",
                                urlId = "Bath Decor",
                                image = null,
                            ),
                        ),
                    ),
                ),
            ),
        )
        every {
            fakeCategoryMetaTagsFetcher.getCategoryName(
                pathIdentifier = CATEGORY_PATH_IDENTIFIER,
                categoryNameConfig = CategoryNameConfiguration.STANDARD_OVERRIDE,
                navigationTree = any(),
            )
        } returns "DIY Crafts"
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "cat_mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)

        assertThat(article?.metadata?.relatedCategories).containsExactly(
            RelatedCategory(
                categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                categoryPageUrlSuffix = "/category/Home%20Decor/subcategory/Bath/Bath%20Decor",
                categoryPageUrlCta = "Shop DIY crafts on Faire",
            ),
        )
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale falls back to en-us when no metadata row exists at the caller's locale`() {
        seedNamedC1C2Tree()
        // Only seed metadata + modules at en-us; the German caller should still receive the article.
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            URL_IDENTIFIER_1,
            NON_DEFAULT_LOCALE_KEY,
        )

        assertThat(article).isNotNull()
        with(article!!) {
            assertThat(metadata?.urlIdentifier).isEqualTo(URL_IDENTIFIER_1)
            assertThat(modules.map { ContentModuleProviderTestHelpers.textOf(it.content) }).containsExactly(MODULE_CONTENT_INTRO)
        }
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale returns null when no metadata row exists at the caller's locale or at en-us`() {
        // No metadata rows seeded at any locale.
        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            URL_IDENTIFIER_1,
            NON_DEFAULT_LOCALE_KEY,
        )

        assertThat(article).isNull()
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale builds CTA at en-us when content falls back to en-us`() {
        // Caller asks for German content, but only en-us metadata exists, so the article body
        // serves at en-us. The related-category CTA should also render at en-us so the body
        // language and the CTA language stay consistent — not at the caller's original locale.
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "Home Decor",
                image = null,
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|bath",
                        urlId = "Bath",
                        image = null,
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "home_living|bath|bath_decor",
                                urlId = "Bath Decor",
                                image = null,
                            ),
                        ),
                    ),
                ),
            ),
        )
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "cat_mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            URL_IDENTIFIER_1,
            NON_DEFAULT_LOCALE_KEY,
        )

        // FakeExplicitLocaleStringTranslator routes ENGLISH through the real translator (so the
        // template is interpolated) and routes other locales through the noop translator (which
        // returns the key string). The formatted "Shop ... on Faire" assertion below can only
        // succeed if the en-us-fallback locale was used for the CTA — not the caller's German.
        assertThat(article?.metadata?.relatedCategories).containsExactly(
            RelatedCategory(
                categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
                categoryPageUrlSuffix = "/category/Home%20Decor/subcategory/Bath/Bath%20Decor",
                categoryPageUrlCta = "Shop display name for $CATEGORY_PATH_IDENTIFIER on Faire",
            ),
        )
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale appends the top-brands methodology as a trailing piece of a brands_article module`() {
        seedNamedC1C2Tree()
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            moduleType = BRANDS_ARTICLE_MODULE_TYPE,
            content = MODULE_CONTENT_BODY,
            ordering = 1L,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)

        assertThat(ContentModuleProviderTestHelpers.textsOf(article!!.modules.single().content))
            .containsExactly(MODULE_CONTENT_BODY, TOP_BRANDS_METHODOLOGY_BLOCKQUOTE)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale leaves a module of another type unchanged`() {
        seedNamedC1C2Tree()
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            moduleType = TEXT_MODULE_TYPE,
            content = MODULE_CONTENT_BODY,
            ordering = 1L,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)

        assertThat(ContentModuleProviderTestHelpers.textsOf(article!!.modules.single().content)).containsExactly(MODULE_CONTENT_BODY)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale renders the top-brands methodology at en-us when content falls back to en-us`() {
        seedNamedC1C2Tree()
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            moduleType = BRANDS_ARTICLE_MODULE_TYPE,
            content = MODULE_CONTENT_BODY,
            ordering = 1L,
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            URL_IDENTIFIER_1,
            NON_DEFAULT_LOCALE_KEY,
        )

        assertThat(ContentModuleProviderTestHelpers.textsOf(article!!.modules.single().content))
            .containsExactly(MODULE_CONTENT_BODY, TOP_BRANDS_METHODOLOGY_BLOCKQUOTE)
    }

    @Test
    fun `getCategoryPathIdentifiersForArticleId returns unique categoryPathIdentifiers for the articleId`() {
        // Two modules in CATEGORY_PATH_IDENTIFIER and one in OTHER_CATEGORY_PATH_IDENTIFIER all
        // reference ARTICLE_ID_1; an unrelated row references ARTICLE_ID_2.
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_2",
            locale = LOCALE,
            content = MODULE_CONTENT_BODY,
            ordering = 2L,
            articleId = ARTICLE_ID_1,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = OTHER_CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_3",
            locale = LOCALE,
            content = MODULE_CONTENT_OUTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            moduleId = "mod_4",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 3L,
            articleId = ARTICLE_ID_2,
        )

        val result = contentModuleProvider.getCategoryPathIdentifiersForArticleId(ARTICLE_ID_1)

        assertThat(result).containsExactlyInAnyOrder(CATEGORY_PATH_IDENTIFIER, OTHER_CATEGORY_PATH_IDENTIFIER)
    }

    @Test
    fun `getCategoryPathIdentifiersForArticleId returns empty list when no modules reference the articleId`() {
        assertThat(contentModuleProvider.getCategoryPathIdentifiersForArticleId(ARTICLE_ID_1)).isEmpty()
    }

    @Test
    fun `getCategoryPathIdentifiersForArticleId throws when categoryPathIdentifier is empty`() {
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = "",
            moduleId = "mod_empty_category",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )

        assertThatThrownBy {
            contentModuleProvider.getCategoryPathIdentifiersForArticleId(ARTICLE_ID_1)
        }
            .isInstanceOf(IncompleteContentModuleException::class.java)
            .hasMessageContaining("mod_empty_category")
            .hasMessageContaining(ARTICLE_ID_1)
            .hasMessageContaining("category_path_identifier")
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale resolves image from C1 when urlIdentifier has only C1 plus slug`() {
        val image = ContentModuleProviderTestHelpers.imageWithToken("img_home_living_c1")
        seedTree(ContentModuleProviderTestHelpers.c1WithImage(pathIdentifier = "home_living", urlId = "home-decor", image = image))
        seedArticleAtUrl(urlIdentifier = "/home-decor/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/some-slug",
            LOCALE_KEY,
        )

        assertThat(article?.metadata?.image).isEqualTo(image)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale resolves image from C2 by direct lookup`() {
        val c2Image = ContentModuleProviderTestHelpers.imageWithToken("img_kitchen_dining_c2")
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_home_living_c1"),
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|kitchen_dining",
                        urlId = "kitchen-dining",
                        image = c2Image,
                    ),
                ),
            ),
        )
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/some-slug",
            LOCALE_KEY,
        )

        assertThat(article?.metadata?.image).isEqualTo(c2Image)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale resolves image from C3 when full c1 c2 c3 slug path is provided`() {
        val c3Image = ContentModuleProviderTestHelpers.imageWithToken("img_cookware_c3")
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_home_living_c1"),
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|kitchen_dining",
                        urlId = "kitchen-dining",
                        image = ContentModuleProviderTestHelpers.imageWithToken("img_kitchen_dining_c2"),
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "home_living|kitchen_dining|cookware",
                                urlId = "cookware",
                                image = c3Image,
                            ),
                        ),
                    ),
                ),
            ),
        )
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/cookware/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/cookware/some-slug",
            LOCALE_KEY,
        )

        assertThat(article?.metadata?.image).isEqualTo(c3Image)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale returns null for a c4 url whose deepest segment is not a real category`() {
        // A C4-length url identifier is only served when every segment resolves to a real node. The
        // tree only models up to C3 here, so the 4th segment (a legacy "fake C4" product-type page)
        // does not resolve and the article is no longer served.
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_home_living_c1"),
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|kitchen_dining",
                        urlId = "kitchen-dining",
                        image = ContentModuleProviderTestHelpers.imageWithToken("img_kitchen_dining_c2"),
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "home_living|kitchen_dining|cookware",
                                urlId = "cookware",
                                image = ContentModuleProviderTestHelpers.imageWithToken("img_cookware_c3"),
                            ),
                        ),
                    ),
                ),
            ),
        )
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/cookware/non-tree-c4/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/cookware/non-tree-c4/some-slug",
            LOCALE_KEY,
        )

        assertThat(article).isNull()
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale serves a c4 url and resolves its image from the top-images table`() {
        // A real C4 node (cookware -> saucepans) makes the C4 url valid, so the article is served.
        // C4 nodes carry no curated category image, so the representative image comes from the
        // c4_c5_top_images table (first token in rank order, resolved to a fresh URL).
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_home_living_c1"),
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|kitchen_dining",
                        urlId = "kitchen-dining",
                        image = ContentModuleProviderTestHelpers.imageWithToken("img_kitchen_dining_c2"),
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "home_living|kitchen_dining|cookware",
                                urlId = "cookware",
                                image = ContentModuleProviderTestHelpers.imageWithToken("img_cookware_c3"),
                            ).copy(
                                subCategories = listOf(
                                    Category(
                                        pathIdentifier = "home_living|kitchen_dining|cookware|saucepans",
                                        urlId = "saucepans",
                                        treeLevel = 4,
                                        type = Category.Type.PRODUCT,
                                        isProductBased = true,
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val topImageTokenId = "img_saucepans_top"
        val topImage = Image(token = topImageTokenId, url = "https://cdn.example/saucepans.jpg")
        fakeImageTokenIdsByCategoryPathId["home_living|kitchen_dining|cookware|saucepans"] =
            listOf(topImageTokenId, "img_saucepans_second")
        fakeImagesByTokenId[topImageTokenId] = topImage
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/cookware/saucepans/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/cookware/saucepans/some-slug",
            LOCALE_KEY,
        )

        assertThat(article).isNotNull()
        // The first token is used, resolved to its Image via ImageQueriesProvider.
        assertThat(article?.metadata?.image).isEqualTo(topImage)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale serves a c4 url whose category is only in the apparel tree`() {
        seedApparelC4Tree()
        seedArticleAtUrl(urlIdentifier = APPAREL_C4_URL_IDENTIFIER)

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(APPAREL_C4_URL_IDENTIFIER, LOCALE_KEY)

        assertThat(article?.metadata?.subCategory).isEqualTo("Costumes")
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale leaves the related category URL null when the caller cannot visit the category`() {
        seedApparelC4Tree()
        seedArticleAtUrl(urlIdentifier = APPAREL_C4_URL_IDENTIFIER)
        seedApparelC4RelatedCategory()

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(APPAREL_C4_URL_IDENTIFIER, LOCALE_KEY)

        assertThat(article?.metadata?.relatedCategories).containsExactly(
            RelatedCategory(
                categoryPathIdentifier = APPAREL_C4_CATEGORY_PATH_IDENTIFIER,
                categoryPageUrlSuffix = null,
                categoryPageUrlCta = null,
            ),
        )
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale builds the related category URL when the caller can visit the category`() {
        seedApparelC4Tree()
        fakeCallerUserGroups.add(UserGroup.APPAREL)
        seedArticleAtUrl(urlIdentifier = APPAREL_C4_URL_IDENTIFIER)
        seedApparelC4RelatedCategory()

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(APPAREL_C4_URL_IDENTIFIER, LOCALE_KEY)

        assertThat(article?.metadata?.relatedCategories).containsExactly(
            RelatedCategory(
                categoryPathIdentifier = APPAREL_C4_CATEGORY_PATH_IDENTIFIER,
                categoryPageUrlSuffix = "/category/Apparel/subcategory/Men/Costumes/Workwear",
                categoryPageUrlCta = "Shop display name for $APPAREL_C4_CATEGORY_PATH_IDENTIFIER on Faire",
            ),
        )
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale returns null for a c3 url whose deepest segment is not a real category`() {
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_home_living_c1"),
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|kitchen_dining",
                        urlId = "kitchen-dining",
                        image = ContentModuleProviderTestHelpers.imageWithToken("img_kitchen_dining_c2"),
                    ),
                ),
            ),
        )
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/unknown-c3/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/unknown-c3/some-slug",
            LOCALE_KEY,
        )

        assertThat(article).isNull()
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale matches urlIds whose normalized form drops apostrophes`() {
        // URL segments are produced from urlIds by stripping apostrophes and replacing other
        // non-alphanumerics with hyphens (e.g. urlId "kids' & baby" -> URL segment "kids-baby").
        // The resolver must normalize both sides the same way.
        val c1Image = ContentModuleProviderTestHelpers.imageWithToken("img_kids_baby_c1")
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "kids_baby",
                urlId = "kids' & baby",
                image = c1Image,
            ),
        )
        seedArticleAtUrl(urlIdentifier = "/kids-baby/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/kids-baby/some-slug",
            LOCALE_KEY,
        )

        assertThat(article?.metadata?.image).isEqualTo(c1Image)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale prefers image tagged with curated landscape nav over earlier untagged images`() {
        val curatedImage = ContentModuleProviderTestHelpers.imageWithToken(
            token = "img_curated",
            tags = listOf(CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG),
        )
        val c2 = ContentModuleProviderTestHelpers.c2WithImage(
            pathIdentifier = "home_living|kitchen_dining",
            urlId = "kitchen-dining",
            image = null,
        ).copy(
            images = listOf(
                ContentModuleProviderTestHelpers.imageWithToken("img_first"),
                curatedImage,
                ContentModuleProviderTestHelpers.imageWithToken("img_third"),
            ),
        )
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_c1"),
            ).copy(subCategories = listOf(c2)),
        )
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/some-slug",
            LOCALE_KEY,
        )

        assertThat(article?.metadata?.image).isEqualTo(curatedImage)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale falls back to lowest-token image when no image carries a prioritized tag`() {
        // None of the images carry a prioritized tag, so selection is decided by the deterministic
        // token tiebreak rather than the position of the image in the list.
        val lowestTokenImage = ContentModuleProviderTestHelpers.imageWithToken("img_aaa")
        val c2 = ContentModuleProviderTestHelpers.c2WithImage(
            pathIdentifier = "home_living|kitchen_dining",
            urlId = "kitchen-dining",
            image = null,
        ).copy(
            images = listOf(
                ContentModuleProviderTestHelpers.imageWithToken("img_zzz"),
                ContentModuleProviderTestHelpers.imageWithToken("img_mmm"),
                lowestTokenImage,
            ),
        )
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_c1"),
            ).copy(subCategories = listOf(c2)),
        )
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/some-slug",
            LOCALE_KEY,
        )

        assertThat(article?.metadata?.image).isEqualTo(lowestTokenImage)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale resolves image following the tag priority order`() {
        // The curated tag is absent, so the next-highest priority tag (logged-out square) wins over
        // the lower-priority square and category tags.
        val loggedOutSquareImage = ContentModuleProviderTestHelpers.imageWithToken(
            token = "img_logged_out_square",
            tags = listOf(LOGGED_OUT_SQUARE_CATEGORY_IMAGE_TAG),
        )
        val c2 = ContentModuleProviderTestHelpers.c2WithImage(
            pathIdentifier = "home_living|kitchen_dining",
            urlId = "kitchen-dining",
            image = null,
        ).copy(
            images = listOf(
                ContentModuleProviderTestHelpers.imageWithToken(token = "img_category", tags = listOf(CATEGORY_IMAGE_TAG)),
                ContentModuleProviderTestHelpers.imageWithToken(token = "img_square", tags = listOf(SQUARE_CATEGORY_IMAGE_TAG)),
                loggedOutSquareImage,
            ),
        )
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_c1"),
            ).copy(subCategories = listOf(c2)),
        )
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/some-slug",
            LOCALE_KEY,
        )

        assertThat(article?.metadata?.image).isEqualTo(loggedOutSquareImage)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale returns null when urlIdentifier matches no C1`() {
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_c1"),
            ),
        )
        seedArticleAtUrl(urlIdentifier = "/unknown/x/some-slug")

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/unknown/x/some-slug",
            LOCALE_KEY,
        )

        assertThat(article).isNull()
    }

    @Test
    fun `getArticleMetadataByLocale falls back to en-us and its metadata resolves an image on request`() {
        val c2Image = ContentModuleProviderTestHelpers.imageWithToken("img_home_living_bath_c2")
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_home_living_c1"),
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|bath",
                        urlId = "bath",
                        image = c2Image,
                    ),
                ),
            ),
        )
        // Only seed rows at en-us; the German caller should still receive them via the fallback.
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)

        val result = contentModuleProvider.getArticleMetadataByLocale(NON_DEFAULT_LOCALE_KEY)
        val resolvedResult = result.map { contentModuleProvider.withResolvedImageAndSubCategory(it) }

        assertThat(result).hasSize(1)
        with(result.single()) {
            assertThat(urlIdentifier).isEqualTo(URL_IDENTIFIER_1)
            assertThat(title).isEqualTo(TITLE_1)
            assertThat(image).isNull()
            assertThat(articleLinkSuffix).isEqualTo(ARTICLE_LINK_SUFFIX_1)
        }
        assertThat(resolvedResult.single().image).isEqualTo(c2Image)
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale leaves subCategory unset when the URL matches only C1 and C2`() {
        seedNamedC1C2Tree()
        seedArticleAtUrl(urlIdentifier = URL_IDENTIFIER_1)

        val metadata = contentModuleProvider.getArticleByUrlIdentifierAndLocale(URL_IDENTIFIER_1, LOCALE_KEY)!!
            .metadata!!

        with(metadata) {
            assertThat(category).isEqualTo("home_living")
            assertThat(subCategory).isNull()
        }
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale sets subCategory to C2 when the URL matches C1 C2 and C3`() {
        seedNamedC1C2C3Tree()
        seedArticleAtUrl(urlIdentifier = "/home-decor/kitchen-dining/cookware/some-slug")

        val metadata = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/kitchen-dining/cookware/some-slug",
            LOCALE_KEY,
        )!!.metadata!!

        with(metadata) {
            assertThat(category).isEqualTo("home_living")
            assertThat(subCategory).isEqualTo("Kitchen Dining")
        }
    }

    @Test
    fun `getArticleByUrlIdentifierAndLocale leaves subCategory unset when the URL has no parent category`() {
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                name = "Home Decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_c1"),
            ),
        )
        seedArticleAtUrl(urlIdentifier = "/home-decor/trend-report")

        val metadata = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            "/home-decor/trend-report",
            LOCALE_KEY,
        )!!.metadata!!

        with(metadata) {
            assertThat(category).isEqualTo("home_living")
            assertThat(subCategory).isNull()
        }
    }

    @Test
    fun `withResolvedImageAndSubCategory leaves subCategory unset when the URL matches only C1 and C2`() {
        seedNamedC1C2Tree()
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1)

        val metadata = contentModuleProvider.withResolvedImageAndSubCategory(
            contentModuleProvider.getArticleMetadataByLocale(LOCALE_KEY).single(),
        )

        with(metadata) {
            assertThat(category).isEqualTo("home_living")
            assertThat(subCategory).isNull()
        }
    }

    @Test
    fun `getArticleMetadataByCategoryAndLocale trims category, falls back to en-us, and parses each row`() {
        seedNamedC1C2Tree()
        putArticleMetadata(
            client = faireDynamoDBClient,
            urlIdentifier = URL_IDENTIFIER_1,
            locale = LOCALE,
            articleId = ARTICLE_ID_1,
            category = "home_living",
            metadata = ContentModuleProviderTestHelpers.buildMetadataBlob(urlIdentifier = URL_IDENTIFIER_1, title = TITLE_1),
        )

        val result = contentModuleProvider.getArticleMetadataByCategoryAndLocale(
            "  home_living  ",
            NON_DEFAULT_LOCALE_KEY,
        )

        assertThat(result.map { it.urlIdentifier }).containsExactly(URL_IDENTIFIER_1)
        assertThat(result.single().title).isEqualTo(TITLE_1)
        assertThat(result.single().articleLinkSuffix).isEqualTo(ARTICLE_LINK_SUFFIX_1)
    }

    private fun seedNamedC1C2Tree() {
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                name = "Home Decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_c1"),
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|bath",
                        urlId = "bath",
                        name = "Bath",
                        image = ContentModuleProviderTestHelpers.imageWithToken("img_c2"),
                    ),
                ),
            ),
        )
    }

    private fun seedNamedC1C2C3Tree() {
        seedTree(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "home_living",
                urlId = "home-decor",
                name = "Home Decor",
                image = ContentModuleProviderTestHelpers.imageWithToken("img_c1"),
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "home_living|kitchen_dining",
                        urlId = "kitchen-dining",
                        name = "Kitchen Dining",
                        image = ContentModuleProviderTestHelpers.imageWithToken("img_c2"),
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "home_living|kitchen_dining|cookware",
                                urlId = "cookware",
                                name = "Cookware",
                                image = ContentModuleProviderTestHelpers.imageWithToken("img_c3"),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun seedTree(vararg generalCategories: Category) {
        fakeGeneralCategories.addAll(generalCategories)
    }

    private fun seedApparelC4Tree() {
        fakeApparelCategories.add(
            ContentModuleProviderTestHelpers.c1WithImage(
                pathIdentifier = "apparel",
                urlId = "Apparel",
                image = null,
                subCategories = listOf(
                    ContentModuleProviderTestHelpers.c2WithImage(
                        pathIdentifier = "apparel|mens_apparel_2",
                        urlId = "Men",
                        image = null,
                        subCategories = listOf(
                            ContentModuleProviderTestHelpers.c3WithImage(
                                pathIdentifier = "apparel|mens_apparel_2|costumes",
                                urlId = "Costumes",
                                image = null,
                                name = "Costumes",
                            ).copy(
                                subCategories = listOf(
                                    Category(
                                        pathIdentifier = APPAREL_C4_CATEGORY_PATH_IDENTIFIER,
                                        urlId = "Workwear",
                                        treeLevel = 4,
                                        type = Category.Type.PRODUCT,
                                        isProductBased = true,
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun seedApparelC4RelatedCategory() {
        putAeoModuleForCategoryPage(
            client = faireDynamoDBClient,
            categoryPathIdentifier = APPAREL_C4_CATEGORY_PATH_IDENTIFIER,
            moduleId = "cat_mod_1",
            locale = LOCALE,
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
            articleId = ARTICLE_ID_1,
        )
    }

    private fun categoryTreeOf(generalCategories: List<Category>): CategoryTree {
        return CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = generalCategories.toList(),
            personalizedCategoriesProvider = { listOf() },
            name = "FAIRE_CATEGORY_TREE",
        )
    }

    private fun seedArticleAtUrl(urlIdentifier: String) {
        seedArticleMetadata(articleId = ARTICLE_ID_1, urlIdentifier = urlIdentifier, title = TITLE_1)
        putAeoModuleForArticle(
            client = faireDynamoDBClient,
            articleId = ARTICLE_ID_1,
            moduleId = "mod_1",
            content = MODULE_CONTENT_INTRO,
            ordering = 1L,
        )
    }

    private fun seedArticleMetadata(
        articleId: String,
        urlIdentifier: String,
        title: String,
    ) {
        putArticleMetadata(
            client = faireDynamoDBClient,
            urlIdentifier = urlIdentifier,
            locale = LOCALE,
            articleId = articleId,
            metadata = ContentModuleProviderTestHelpers.buildMetadataBlob(urlIdentifier = urlIdentifier, title = title),
        )
    }
}
