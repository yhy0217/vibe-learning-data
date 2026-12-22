package com.faire.layout.category_page.global_layout_recommenders

import com.faire.attribute_name_pages.providers.C4ToC5Mapping
import com.faire.attribute_name_pages.providers.C4ToC5MappingDynamoProviderV2
import com.faire.attribute_name_pages.providers.CategoryPageAttributeName
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.category.navigation.FakeNavigationTreeService
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.common.test.ResettableFake
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.localization.NoopLocalizationModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestUserSessionLocationModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.data.provider.DataProviderTester
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.layout.LayoutSetting.ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C1_TO_C2_IMAGE_FAN_NAVIGATION
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C2_TO_C3_IMAGE_FAN_NAVIGATION
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C3_TO_C4_IMAGE_FAN_NAVIGATION
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C3_TO_REAL_C4_IMAGE_FAN_NAVIGATION
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_TO_ATTRIBUTE_NAME_PAGE_IMAGE_FAN_NAVIGATION
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider.TrendingC3sByC2Key
import com.faire.layout.server_driven_ui_converters.components.BaseServerDrivenComponentConverter
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout.translator.NoOpLayoutStringTranslationChecker
import com.faire.layout_compiler.TestLayoutElementEnricherModule
import com.faire.layout_compiler.UnimplementedLayoutCalculatorContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator.Companion.CATEGORY_IMAGE_FAN_TOKEN_PREFIX
import com.faire.layout_compiler.layout_translator.RealLayoutElementTranslator
import com.faire.localization.LocaleKey
import com.faire.persistence.FakeTransactor
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.seo.GetCategoryPageAiContentResponse
import com.faire.recommendations.RealTrendingCategoryHelper
import com.faire.recommendations.TrendingCategoryHelper
import com.faire.recommendations.data_providers.TrendingC2sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.Companion.DEFAULT_RETAILER_TOKEN
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey
import com.faire.recommendations.search_terms.ImageQueriesProvider
import com.faire.seo.C4AndC5TopImagesDynamoProvider
import com.faire.seo.ProductTypeLinkingEligibilityChecker
import com.faire.seo.ProductTypeSlugToGroupNameCache
import com.faire.seo.SeoKeywordService
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcherTestModule
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val C1_PATH_IDENTIFIER = "home_living"
private const val GARDEN_OUTDOOR_PATH_IDENTIFIER = "home_living|garden_outdoor"
private const val BATH_PATH_IDENTIFIER = "home_living|bath"
private const val C3_PATH_IDENTIFIER = "home_living|garden_outdoor|outdoor_decor"
private const val PATIO_PATH_IDENTIFIER = "home_living|garden_outdoor|patio"
private const val OUTDOOR_RUGS_PATH_IDENTIFIER = "$C3_PATH_IDENTIFIER|outdoor_rugs"
private const val GARDEN_STATUES_PATH_IDENTIFIER = "$C3_PATH_IDENTIFIER|garden_statues"
private const val JUTE_RUG_PATH_IDENTIFIER = "$OUTDOOR_RUGS_PATH_IDENTIFIER|jute-rug"
private const val BATH_ACCESSORIES_PATH_IDENTIFIER = "home_living|bath|bath_accessories"
private const val MISSING_URL_ID_C4_PATH_IDENTIFIER = "$BATH_ACCESSORIES_PATH_IDENTIFIER|bath_mats"
private const val AI_CAROUSEL_TITLE = "Shop Bath subcategories"
private const val C3_URL = "/category/Home%20&%20Living/subcategory/Garden%20&%20Outdoor/Outdoor%20Decor"

private val TEST_CATEGORY_TREE: CategoryTree = buildTestCategoryTree()

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutCategoryPageSubcategoriesImageFanTileNavigationRecommenderTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(LoggedOutCategoryPageImageFanTileTestModule)
        .withoutLifecycle()
        .build()

    @Inject
    private lateinit var recommender: LoggedOutCategoryPageSubcategoriesImageFanTileNavigationRecommender

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var c4AndC5TopImagesDynamoProvider: C4AndC5TopImagesDynamoProvider

    @Inject
    private lateinit var c4ToC5MappingProvider: C4ToC5MappingDynamoProviderV2

    @Inject
    private lateinit var trendingC2sByC1DynamoBackendDataProvider: TrendingC2sByC1DynamoBackendDataProvider

    @Inject
    private lateinit var trendingC3sByC2DynamoBackedDataProvider: TrendingC3sByC2DynamoBackedDataProvider

    @Inject
    private lateinit var imageQueriesProvider: FakeImageQueriesProvider

    @Before
    fun setUp() {
        dataProviderTester.insertIntoDynamo(dataProvider = c4AndC5TopImagesDynamoProvider, keyToValue = mapOf())
        c4AndC5TopImagesDynamoProvider.invalidateAll()
        dataProviderTester.insertIntoDynamo(dataProvider = c4ToC5MappingProvider, keyToValue = mapOf())
        c4ToC5MappingProvider.invalidateAll()
        storeTrendingC2s(listOf())
        storeTrendingC3s(GARDEN_OUTDOOR_PATH_IDENTIFIER, listOf())
    }

    @Test
    fun `C1 page links to its trending C2s under the generic title`() {
        val notInNavigationTreePathIdentifier = "$C1_PATH_IDENTIFIER|not_visible"
        storeTrendingC2s(
            listOf(GARDEN_OUTDOOR_PATH_IDENTIFIER, BATH_PATH_IDENTIFIER, notInNavigationTreePathIdentifier),
        )

        with(updateC1Placeholder()!!) {
            assertThat(mainText).isEqualTo("Explore categories")
            assertThat(tokens).containsExactly(
                categoryToken(GARDEN_OUTDOOR_PATH_IDENTIFIER),
                categoryToken(BATH_PATH_IDENTIFIER),
            )
        }
    }

    @Test
    fun `C2 page links to its trending C3s under the C2 title`() {
        storeTrendingC3s(GARDEN_OUTDOOR_PATH_IDENTIFIER, listOf(C3_PATH_IDENTIFIER))

        with(updateC2Placeholder(GARDEN_OUTDOOR_PATH_IDENTIFIER)!!) {
            assertThat(mainText).isEqualTo("Explore more Garden & Outdoor categories")
            assertThat(tokens).containsExactly(categoryToken(C3_PATH_IDENTIFIER))
        }
    }

    @Test
    fun `C1 and C2 pages get no carousel without trending data`() {
        assertThat(updateC1Placeholder())
            .isNull()
        assertThat(updateC2Placeholder(GARDEN_OUTDOOR_PATH_IDENTIFIER))
            .isNull()
    }

    @Test
    fun `carousel uses the AI-generated title when available`() {
        storeTrendingC3s(BATH_PATH_IDENTIFIER, listOf(BATH_ACCESSORIES_PATH_IDENTIFIER))

        assertThat(updateC2Placeholder(BATH_PATH_IDENTIFIER)?.mainText)
            .isEqualTo(AI_CAROUSEL_TITLE)
    }

    @Test
    fun `C4 placeholders are published only when real C4 is enabled`() {
        val enabledC4Placeholders = c4PlaceholderPathIdentifiers()
        settingsMutator.writeSingleValue(ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026, false)
        val disabledC4Placeholders = c4PlaceholderPathIdentifiers()

        assertThat(enabledC4Placeholders).contains(OUTDOOR_RUGS_PATH_IDENTIFIER, GARDEN_STATUES_PATH_IDENTIFIER)
        assertThat(disabledC4Placeholders).isEmpty()
    }

    @Test
    fun `C3 page links to its C4 children with their top images`() {
        val imageTokens = storeTopImages(GARDEN_STATUES_PATH_IDENTIFIER)

        with(updateC3Placeholder()!!) {
            assertThat(onClickEventName).isEqualTo(LOGGED_OUT_CATEGORY_PAGE_C3_TO_REAL_C4_IMAGE_FAN_NAVIGATION)
            assertThat(ctaLinks()).containsExactly("$C3_URL/Garden%20Statues", "$C3_URL/Outdoor%20Rugs")
            assertThat(layoutElementData[0].imageFanTile!!.images.map { it.token })
                .containsExactly(imageTokens[0].id, imageTokens[1].id)
        }
    }

    @Test
    fun `C3 page links to product-type pages when real C4 is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026, false)

        assertThat(updateC3Placeholder()!!.ctaLinks())
            .containsExactly("$C3_URL/product-type/planter")
    }

    @Test
    fun `C3 page product-type carousel is not shown to logged-in users`() {
        settingsMutator.writeSingleValue(ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026, false)
        val placeholder = placeholder(C3_PATH_IDENTIFIER, LOGGED_OUT_CATEGORY_PAGE_C3_TO_C4_IMAGE_FAN_NAVIGATION)

        assertThat(updateOrRemove(placeholder, sessionData = FakeRetailerSessionData(Token.generate<RETAILER>())))
            .isNull()
    }

    @Test
    fun `product-type page gets no carousel`() {
        settingsMutator.writeSingleValue(ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026, false)
        val placeholder = placeholder(C3_PATH_IDENTIFIER, LOGGED_OUT_CATEGORY_PAGE_C3_TO_C4_IMAGE_FAN_NAVIGATION)

        assertThat(updateOrRemove(placeholder, productType = "planter")).isNull()
    }

    @Test
    fun `C3 page without C4 children gets no carousel when real C4 is enabled`() {
        assertThat(updateC3Placeholder(PATIO_PATH_IDENTIFIER)).isNull()
    }

    @Test
    fun `C4 page links to its attribute-name pages with their top images`() {
        mapAttributeNames(OUTDOOR_RUGS_PATH_IDENTIFIER, "Wool Rug", "Jute Rug")
        val imageTokens = storeTopImages(JUTE_RUG_PATH_IDENTIFIER)

        val layoutElement = updateC4Placeholder(OUTDOOR_RUGS_PATH_IDENTIFIER)!!
        with(layoutElement) {
            assertThat(mainText).isEqualTo("Explore more Outdoor Rugs categories")
            assertThat(ctaLinks()).containsExactly(
                "$C3_URL/Outdoor%20Rugs/attribute-name/jute-rug",
                "$C3_URL/Outdoor%20Rugs/attribute-name/wool-rug",
            )
        }
        with(layoutElement.layoutElementData[0].imageFanTile!!) {
            assertThat(visualNavigationCategoryTile?.categoryPathIdentifier).isEqualTo(JUTE_RUG_PATH_IDENTIFIER)
            assertThat(images.map { it.token }).containsExactly(imageTokens[0].id, imageTokens[1].id)
        }
    }

    @Test
    fun `C4 page gets no carousel when real C4 is disabled after its placeholder was published`() {
        mapAttributeNames(OUTDOOR_RUGS_PATH_IDENTIFIER, "Jute Rug")
        val placeholder = placeholder(
            OUTDOOR_RUGS_PATH_IDENTIFIER,
            LOGGED_OUT_CATEGORY_PAGE_C4_TO_ATTRIBUTE_NAME_PAGE_IMAGE_FAN_NAVIGATION,
        )
        settingsMutator.writeSingleValue(ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026, false)

        assertThat(updateOrRemove(placeholder)).isNull()
    }

    @Test
    fun `C4 page gets no carousel for logged-in users`() {
        mapAttributeNames(OUTDOOR_RUGS_PATH_IDENTIFIER, "Jute Rug")
        val retailerSession = FakeRetailerSessionData(Token.generate<RETAILER>())

        assertThat(updateC4Placeholder(OUTDOOR_RUGS_PATH_IDENTIFIER, sessionData = retailerSession)).isNull()
    }

    @Test
    fun `C4 page gets no carousel when a level of its category chain has no urlId`() {
        mapAttributeNames(MISSING_URL_ID_C4_PATH_IDENTIFIER, "Cotton Bath Mat")

        assertThat(updateC4Placeholder(MISSING_URL_ID_C4_PATH_IDENTIFIER)).isNull()
    }

    @Test
    fun `tile backfills a deleted image with the next-ranked image`() {
        mapAttributeNames(OUTDOOR_RUGS_PATH_IDENTIFIER, "Jute Rug")
        val imageTokens = storeTopImages(JUTE_RUG_PATH_IDENTIFIER)
        imageQueriesProvider.deleteImages(imageTokens[1].id)

        val tile = updateC4Placeholder(OUTDOOR_RUGS_PATH_IDENTIFIER)!!.layoutElementData.single().imageFanTile!!

        assertThat(tile.images.map { it.token }).containsExactly(imageTokens[0].id, imageTokens[2].id)
    }

    private fun c4PlaceholderPathIdentifiers(): List<String?> {
        return recommender.recommend(UnimplementedLayoutCalculatorContext())
            .filter { it.onClickEventName == LOGGED_OUT_CATEGORY_PAGE_C4_TO_ATTRIBUTE_NAME_PAGE_IMAGE_FAN_NAVIGATION }
            .map { it.categoryPageIdentifier }
    }

    private fun updateC4Placeholder(
        c4PathIdentifier: String,
        sessionData: SessionData = FakeLoggedOutSessionData,
    ): LayoutElement? {
        val placeholder = placeholder(
            c4PathIdentifier,
            LOGGED_OUT_CATEGORY_PAGE_C4_TO_ATTRIBUTE_NAME_PAGE_IMAGE_FAN_NAVIGATION,
        )
        return updateOrRemove(placeholder, sessionData)
    }

    private fun updateC1Placeholder(): LayoutElement? {
        return updatePlaceholder(C1_PATH_IDENTIFIER, LOGGED_OUT_CATEGORY_PAGE_C1_TO_C2_IMAGE_FAN_NAVIGATION)
    }

    private fun updateC2Placeholder(c2PathIdentifier: String): LayoutElement? {
        return updatePlaceholder(c2PathIdentifier, LOGGED_OUT_CATEGORY_PAGE_C2_TO_C3_IMAGE_FAN_NAVIGATION)
    }

    private fun updateC3Placeholder(c3PathIdentifier: String = C3_PATH_IDENTIFIER): LayoutElement? {
        return updatePlaceholder(c3PathIdentifier, LOGGED_OUT_CATEGORY_PAGE_C3_TO_C4_IMAGE_FAN_NAVIGATION)
    }

    private fun updatePlaceholder(pathIdentifier: String, onClickEventName: String): LayoutElement? {
        return updateOrRemove(placeholder(pathIdentifier, onClickEventName))
    }

    private fun placeholder(pathIdentifier: String, onClickEventName: String): LayoutElement {
        return recommender.recommend(UnimplementedLayoutCalculatorContext()).single {
            it.categoryPageIdentifier == pathIdentifier && it.onClickEventName == onClickEventName
        }
    }

    private fun updateOrRemove(
        placeholder: LayoutElement,
        sessionData: SessionData = FakeLoggedOutSessionData,
        productType: String? = null,
    ): LayoutElement? {
        val request = CategoryPageLayoutRequest(
            pathIdentifier = placeholder.categoryPageIdentifier,
            productType = productType,
        )
        return actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
            recommender.updateOrRemoveElement(TestLayoutCompilerContext(request, sessionData), placeholder)
        }
    }

    private fun LayoutElement.ctaLinks(): List<String?> = layoutElementData.map { it.imageFanTile!!.ctaLink }

    private fun categoryToken(pathIdentifier: String): String =
        "$CATEGORY_IMAGE_FAN_TOKEN_PREFIX$pathIdentifier"

    private fun storeTrendingC2s(c2PathIdentifiers: List<String>) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = trendingC2sByC1DynamoBackendDataProvider,
            keyToValue = mapOf(
                RetailerCategoryKey(retailerToken = DEFAULT_RETAILER_TOKEN, categoryPage = C1_PATH_IDENTIFIER) to
                    c2PathIdentifiers,
            ),
        )
        trendingC2sByC1DynamoBackendDataProvider.invalidateAll()
    }

    private fun storeTrendingC3s(c2PathIdentifier: String, c3PathIdentifiers: List<String>) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = trendingC3sByC2DynamoBackedDataProvider,
            keyToValue = mapOf(
                TrendingC3sByC2Key(retailerToken = DEFAULT_RETAILER_TOKEN, pathIdentifier = c2PathIdentifier) to
                    c3PathIdentifiers,
            ),
        )
        trendingC3sByC2DynamoBackedDataProvider.invalidateAll()
    }

    private fun storeTopImages(categoryPathIdentifier: String): List<Token<IMAGE>> {
        val imageTokens = List(3) { Token.generate<IMAGE>() }
        dataProviderTester.insertIntoDynamo(
            dataProvider = c4AndC5TopImagesDynamoProvider,
            keyToValue = mapOf(categoryPathIdentifier to imageTokens),
        )
        c4AndC5TopImagesDynamoProvider.invalidateAll()
        return imageTokens
    }

    private fun mapAttributeNames(c4PathIdentifier: String, vararg displayNames: String) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = c4ToC5MappingProvider,
            keyToValue = mapOf(
                (c4PathIdentifier to "") to C4ToC5Mapping(
                    c4CategoryPathIdentifier = c4PathIdentifier,
                    relatedC5s = displayNames.map {
                        CategoryPageAttributeName(displayName = it, attributeType = "material", translations = mapOf())
                    },
                ),
            ),
        )
        c4ToC5MappingProvider.invalidateAll()
    }

    private class TestLayoutCompilerContext(
        request: CategoryPageLayoutRequest,
        override val sessionData: SessionData,
    ) : UnimplementedLayoutCompilerContext() {
        override val categoryTree: CategoryTree = TEST_CATEGORY_TREE
        override val navigationTree: CategoryTree = TEST_CATEGORY_TREE
        override val localeKey: LocaleKey = LocaleKey.ENGLISH

        init {
            setRequest(request)
        }
    }
}

private object LoggedOutCategoryPageImageFanTileTestModule : KAbstractModule() {
    override fun configure() {
        install(ActionScopedHttpServletRequestModule)
        install(ActionScopedRequestInformationModule)
        install(DefaultSettingsModule())
        install(FakeAmazonDynamoDbModule())
        install(FakeCaffeineProviderModule())
        install(TestStringTranslatorModule)
        install(NoopLocalizationModule(onlyBindLocaleKey = true))
        install(TestCapabilitiesModule)
        install(TestAmazonS3Module)
        install(TestUserSessionLocationModule)
        install(TestLayoutElementEnricherModule)
        install(CategoryMetaTagsFetcherTestModule())
        bindSet<RedisBackedDataProvider<*, *>> { }
        bindSet<BaseServerDrivenComponentConverter> { }
        bind<LayoutElementTranslator>().to<RealLayoutElementTranslator>()
        bind<LayoutElementTranslator.LayoutStringTranslationChecker>()
            .toInstance(NoOpLayoutStringTranslationChecker)
        bind(object : TypeLiteral<ActionScoped<LayoutCalculatorContext>>() {})
            .toInstance(ActionScoped.of(UnimplementedLayoutCalculatorContext()))
        bind<Transactor>().toInstance(ReplicaReadThroughTransactor)
        bind<ImageQueriesProvider>().to<FakeImageQueriesProvider>()
        bind<TrendingCategoryHelper>().to<RealTrendingCategoryHelper>()
        bind<SeoKeywordService>().toInstance(
            mockk {
                every { getCategoryPageAiContent(any(), any()) } answers {
                    if (firstArg<String>() == BATH_PATH_IDENTIFIER) {
                        GetCategoryPageAiContentResponse(subcategoryCarouselTitleAiText = AI_CAROUSEL_TITLE)
                    } else {
                        null
                    }
                }
            },
        )
        bind<CategoryTreeService>().toInstance(
            mockk { every { getDefaultUnfilteredTree(any(), any(), any()) } returns TEST_CATEGORY_TREE },
        )
        bind<ProductTypeLinkingEligibilityChecker>().toInstance(
            mockk { every { isEligibleForLinking(any(), any(), any(), any()) } returns true },
        )
        bind<ProductTypeSlugToGroupNameCache>().toInstance(
            ProductTypeSlugToGroupNameCache { mapOf("planter" to "Planter") },
        )
    }

    @Provides
    @Singleton
    fun navigationTreeService(): NavigationTreeService =
        FakeNavigationTreeService(TEST_CATEGORY_TREE, localeKeyProvider = ActionScoped.of(LocaleKey.ENGLISH))
}

private object ReplicaReadThroughTransactor : Transactor by FakeTransactor {
    override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T = block(mockk<ReadSession>())
}

@Singleton
internal class FakeImageQueriesProvider @Inject constructor() : ImageQueriesProvider, ResettableFake {
    private val deletedImageTokenIds = mutableSetOf<String>()

    fun deleteImages(vararg imageTokenIds: String) {
        deletedImageTokenIds.addAll(imageTokenIds)
    }

    override fun reset() {
        deletedImageTokenIds.clear()
    }

    override fun findByTokens(session: ReadSession, tokens: Collection<String>): List<Image> {
        return tokens.filterNot { it in deletedImageTokenIds }.map { Image(token = it, type = Image.Type.HERO) }
    }

    override fun getRandomDefaultSquareImage(session: ReadSession): Image = error("Not used by these tests")
}

private fun buildTestCategoryTree(): CategoryTree {
    val outdoorDecor = testCategory(
        name = "Outdoor Decor",
        pathIdentifier = C3_PATH_IDENTIFIER,
        subCategories = listOf(
            testCategory(name = "Outdoor Rugs", pathIdentifier = OUTDOOR_RUGS_PATH_IDENTIFIER),
            testCategory(name = "Garden Statues", pathIdentifier = GARDEN_STATUES_PATH_IDENTIFIER),
            testCategory(name = "Seasonal", pathIdentifier = "$C3_PATH_IDENTIFIER|seasonal", isProductBased = false),
        ),
    )
    val bathAccessories = testCategory(
        name = "Bath Accessories",
        pathIdentifier = BATH_ACCESSORIES_PATH_IDENTIFIER,
        subCategories = listOf(testCategory(name = "Bath Mats", pathIdentifier = MISSING_URL_ID_C4_PATH_IDENTIFIER)),
    )
    val homeLiving = testCategory(
        name = "Home & Living",
        pathIdentifier = C1_PATH_IDENTIFIER,
        subCategories = listOf(
            testCategory(
                name = "Garden & Outdoor",
                pathIdentifier = GARDEN_OUTDOOR_PATH_IDENTIFIER,
                subCategories = listOf(
                    outdoorDecor,
                    testCategory(name = "Patio", pathIdentifier = PATIO_PATH_IDENTIFIER),
                ),
            ),
            testCategory(
                name = "Bath",
                pathIdentifier = BATH_PATH_IDENTIFIER,
                hasUrlId = false,
                subCategories = listOf(bathAccessories),
            ),
        ),
    )
    return CategoryTree(
        localeKey = LocaleKey.ENGLISH,
        generalCategories = listOf(homeLiving),
        personalizedCategoriesProvider = { listOf() },
        name = "test",
    )
}

private fun testCategory(
    name: String,
    pathIdentifier: String,
    isProductBased: Boolean = true,
    hasUrlId: Boolean = true,
    subCategories: List<Category> = listOf(),
): Category {
    return Category(
        name = name,
        urlId = name.takeIf { hasUrlId },
        pathIdentifier = pathIdentifier,
        treeLevel = pathIdentifier.count { it == '|' } + 1,
        isProductBased = isProductBased,
        nodeDataType = Category.NodeDataType.CATEGORY,
        subCategories = subCategories,
    )
}
