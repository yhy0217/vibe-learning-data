package com.faire.layout.discover_page

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.session.useragent.UserAgent
import com.faire.data.provider.DataProviderTester
import com.faire.layout.LayoutServiceSetting.ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.server_driven_ui_page_composers.renderedComponents
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ViewLayout
import com.faire.proto.languages.Language
import com.faire.search.TestSearchServiceClient
import com.faire.search.querytranslation.QueryTranslationWithTerminologyDataProvider
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider
import com.faire.seo.support.CoreSeoSettings
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import com.google.gson.JsonObject
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TEST_QUERY = "test-query"
private const val FRENCH_QUERY = "bougies"
private const val ENGLISH_MAPPED_QUERY = "candles"
private const val DEFAULT_IMAGE_URL =
    "https://cdn.faire.com/fastly/47f5406bc2522e2b276072f64a9b376bb7013332c5cbfb185a5771a3023b691e.png"
private const val DEFAULT_MAIN_TEXT_COLOR = "#ffffff"
private const val DEFAULT_BACKGROUND_COLOR = "#083114"
private const val CUSTOM_IMAGE_URL = "https://example.com/custom-image.png"
private const val CUSTOM_ALT_TEXT = "Custom alt text"
private const val DISCOVER_PAGE_PATH = "/api/v3/layout/discover-page"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class DiscoverPageHeroBannerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule(testSessionDataProviderType = TestSessionDataProviderType.GLOBAL)

    @Inject
    lateinit var taskRunner: TestTaskRunner

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var discoverPageImageDynamoDbProvider: DiscoverPageImageDynamoDbProvider

    @Inject
    private lateinit var queryTranslationWithTerminologyDataProvider: QueryTranslationWithTerminologyDataProvider

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var recommenderDataProvider: ComponentRecommenderDataDynamoProvider

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTableFor(discoverPageImageDynamoDbProvider)
        dynamoDBTableFactory.recreateTableFor(queryTranslationWithTerminologyDataProvider)
        anonymousUserTester = anonymousUserTesterFactory.create()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero banner is not shown when no query provided`() {
        val discoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(),
        )
        assertThat(discoverPage.layoutElements.firstOrNull { it.type == LayoutElement.Type.MARKETING_BANNER }).isNull()

        settingsMutator.writeSingleValue(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208, true)
        val sduiPage = getDiscoverPageHttp<ViewLayout>(query = null)
        assertThat(sduiPage.renderedComponents()).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero banner shows default image when no DynamoDB data exists`() {
        getDiscoverPageBanner(TEST_QUERY).assertHeroBanner(
            expectedImageUrl = DEFAULT_IMAGE_URL,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero banner shows default image when setting is disabled`() {
        settingsMutator.writeSingleValue(
            CoreSeoSettings.ENABLE_AI_HERO_BANNER_DISCOVER_PAGE,
            false,
        )
        insertCustomImage()

        getDiscoverPageBanner(TEST_QUERY).assertHeroBanner(
            expectedImageUrl = DEFAULT_IMAGE_URL,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero banner shows custom image from DynamoDB when setting is enabled`() {
        insertCustomImage(
            backgroundColor = "#e3e",
            mainTextColour = "#000",
        )

        getDiscoverPageBanner(TEST_QUERY).assertHeroBanner(
            expectedImageUrl = CUSTOM_IMAGE_URL,
            expectedAltText = CUSTOM_ALT_TEXT,
            mainTextColour = "#000",
            expectedBackgroundColor = "#e3e",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `SDUI setting preserves persisted hero image and raw palette without changing default GET or legacy POST`() {
        insertCustomImage(backgroundColor = "#e3e", mainTextColour = "#000")

        settingsMutator.writeSingleValue(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208, false)
        val standardComponents = getSduiComponentsJson()
        val (_, standardHero) = standardComponents.single { it.first == OnClickEventNames.DISCOVER_PAGE_HERO_BANNER }
        assertThat(standardHero.has("banner_component")).isTrue()
        assertThat(standardHero.has("discover_hero_component")).isFalse()
        val legacyHero = postDiscoverPageHero()

        settingsMutator.writeSingleValue(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208, true)

        val nativeComponents = getSduiComponentsJson()
        val (_, hero) = nativeComponents.single { it.first == OnClickEventNames.DISCOVER_PAGE_HERO_BANNER }
        assertThat(hero.has("banner_component")).isFalse()
        assertThat(hero.has("layout_element")).isFalse()
        assertThat(nativeComponents.map { it.first }).isEqualTo(standardComponents.map { it.first })
        with(hero.getAsJsonObject("logging_data")) {
            assertThat(get("component_type").asString).isEqualTo("MARKETING_BANNER")
            assertThat(get("request_id").asString).isNotBlank()
        }
        val discoverHero = hero.getAsJsonObject("discover_hero_component")
        with(discoverHero) {
            val image = getAsJsonObject("image")
            assertThat(image.get("url").asString).isEqualTo(CUSTOM_IMAGE_URL)
            assertThat(image.get("alt_text").asString).isEqualTo(CUSTOM_ALT_TEXT)
            assertThat(getAsJsonObject("background_color").entrySet()).hasSize(1)
            assertThat(getAsJsonObject("background_color").get("color_hex_value").asString).isEqualTo("#e3e")
            assertThat(getAsJsonObject("main_text_color").entrySet()).hasSize(1)
            assertThat(getAsJsonObject("main_text_color").get("color_hex_value").asString).isEqualTo("#000")
        }
        assertThat(postDiscoverPageHero()).isEqualTo(legacyHero)
        legacyHero.assertHeroBanner(
            expectedImageUrl = CUSTOM_IMAGE_URL,
            expectedAltText = CUSTOM_ALT_TEXT,
            mainTextColour = "#000",
            expectedBackgroundColor = "#e3e",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `native GET returns the localized image with default colors when stored colors are empty`() {
        insertCustomImage(query = ENGLISH_MAPPED_QUERY, backgroundColor = "", mainTextColour = "")
        insertTranslation(FRENCH_QUERY, Language.FRA, ENGLISH_MAPPED_QUERY)
        settingsMutator.writeSingleValue(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208, true)
        settingsMutator.writeSingleValue(CoreSeoSettings.ENABLE_DISCOVER_PAGE_LOCALIZED_AI_HERO_261106, true)

        val hero = getDiscoverPageHttp<ViewLayout>(
            query = FRENCH_QUERY,
            headers = Headers.headersOf(
                RequestInformation.LOCALE_OVERRIDE_HEADER_NAME,
                "fr",
                UserAgent.HEADER,
                "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0",
            ),
        ).renderedComponents().single { it.loggingData?.componentName == OnClickEventNames.DISCOVER_PAGE_HERO_BANNER }
        with(hero.discoverHeroComponent!!) {
            assertThat(image?.url).isEqualTo(CUSTOM_IMAGE_URL)
            assertThat(image?.altText).isEqualTo(CUSTOM_ALT_TEXT)
            assertThat(backgroundColor?.colorHexValue).isEqualTo(DEFAULT_BACKGROUND_COLOR)
            assertThat(mainTextColor?.colorHexValue).isEqualTo(DEFAULT_MAIN_TEXT_COLOR)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `native pilot GET renders the default hero without pregenerated recommender rows`() {
        dynamoDBTableFactory.recreateTableFor(recommenderDataProvider)
        recommenderDataProvider.invalidateAll()
        settingsMutator.writeSingleValue(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208, true)

        val hero = getDiscoverPageHttp<ViewLayout>(TEST_QUERY)
            .renderedComponents().single { it.loggingData?.componentName == OnClickEventNames.DISCOVER_PAGE_HERO_BANNER }
        with(hero.discoverHeroComponent!!) {
            assertThat(image!!.url).isEqualTo(DEFAULT_IMAGE_URL)
            assertThat(backgroundColor!!.colorHexValue).isEqualTo(DEFAULT_BACKGROUND_COLOR)
            assertThat(mainTextColor!!.colorHexValue).isEqualTo(DEFAULT_MAIN_TEXT_COLOR)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `signed-in GET keeps the standard banner with the setting enabled`() {
        settingsMutator.writeSingleValue(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208, true)

        val (_, signedIn) = getSduiComponentsJson(loggedOut = false)
            .single { it.first == OnClickEventNames.DISCOVER_PAGE_HERO_BANNER }

        assertThat(signedIn.has("banner_component")).isTrue()
        assertThat(signedIn.has("discover_hero_component")).isFalse()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero banner shows mapped English image for a French query when the XP is on`() {
        insertCustomImage(query = ENGLISH_MAPPED_QUERY)
        insertTranslation(
            untranslatedQuery = FRENCH_QUERY,
            language = Language.FRA,
            translatedQuery = ENGLISH_MAPPED_QUERY,
        )

        getDiscoverPageBanner(FRENCH_QUERY, localeOverride = "fr").assertHeroBanner(
            expectedImageUrl = CUSTOM_IMAGE_URL,
            expectedAltText = CUSTOM_ALT_TEXT,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero banner stays default for a French query when the XP is off`() {
        settingsMutator.writeSingleValue(
            CoreSeoSettings.ENABLE_DISCOVER_PAGE_LOCALIZED_AI_HERO_261106,
            false,
        )
        insertCustomImage(query = ENGLISH_MAPPED_QUERY)
        insertTranslation(
            untranslatedQuery = FRENCH_QUERY,
            language = Language.FRA,
            translatedQuery = ENGLISH_MAPPED_QUERY,
        )

        getDiscoverPageBanner(FRENCH_QUERY, localeOverride = "fr").assertHeroBanner(
            expectedImageUrl = DEFAULT_IMAGE_URL,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero banner stays default for a robot French query even when a mapped image exists`() {
        insertCustomImage(query = ENGLISH_MAPPED_QUERY)
        insertTranslation(
            untranslatedQuery = FRENCH_QUERY,
            language = Language.FRA,
            translatedQuery = ENGLISH_MAPPED_QUERY,
        )

        getDiscoverPageBanner(
            query = FRENCH_QUERY,
            localeOverride = "fr",
            userAgent = UserAgent.from("GoogleBot"),
        ).assertHeroBanner(
            expectedImageUrl = DEFAULT_IMAGE_URL,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hero banner is filtered out when brand related search returns`() {
        insertCustomImage()

        // setup brand carousel
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = TEST_QUERY,
            filterKeys = listOf(),
            productTokens = listOf(),
            suggestedBrandToken = brand.token,
            brandSearchProducts = brandProducts.map { product ->
                TestSearchServiceClient.TestQueryProduct(
                    token = product.token,
                    impressionId = null,
                )
            },
        )

        val discoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(query = TEST_QUERY),
        )

        val hasHeroBanner = discoverPage.layoutElements.any { element ->
            element.type == LayoutElement.Type.MARKETING_BANNER &&
                element.placement == LayoutElement.Placement.ABOVE_TITLE
        }

        // Hero banner should be filtered out when brand related search is enabled
        assertThat(hasHeroBanner).isFalse()

        for (enabled in listOf(false, true)) {
            settingsMutator.writeSingleValue(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208, enabled)
            val sduiPage = getDiscoverPageHttp<ViewLayout>(
                query = TEST_QUERY,
                headers = Headers.headersOf(RequestInformation.PERF_DARK_READ_HEADER, "true"),
            )
            assertThat(sduiPage.renderedComponents()).isNotEmpty()
                .allSatisfy { component ->
                    assertThat(component.loggingData?.componentName)
                        .isNotEqualTo(OnClickEventNames.DISCOVER_PAGE_HERO_BANNER)
                }
        }
    }

    private fun postDiscoverPageHero(): LayoutElement = withHttpSession {
        endpointInvoker.post<DiscoverPageLayoutResponse>(
            path = DISCOVER_PAGE_PATH,
            request = DiscoverPageLayoutRequest(query = TEST_QUERY),
            sessionHeaderValue = null,
        )!!.layoutElements.single { it.onClickEventName == OnClickEventNames.DISCOVER_PAGE_HERO_BANNER }
    }

    private fun getSduiComponentsJson(loggedOut: Boolean = true): List<Pair<String?, JsonObject>> {
        val viewLayout = getDiscoverPageHttp<JsonObject>(TEST_QUERY, loggedOut = loggedOut)
        return viewLayout.getAsJsonArray("content")
            .flatMap { it.asJsonObject.getAsJsonObject("layout_section").getAsJsonArray("components") }
            .map { element ->
                val component = element.asJsonObject
                component.getAsJsonObject("logging_data")?.get("component_name")?.asString to component
            }
    }

    private inline fun <reified T : Any> getDiscoverPageHttp(
        query: String?,
        headers: Headers = Headers.headersOf(),
        loggedOut: Boolean = true,
    ): T = withHttpSession(loggedOut) {
        endpointInvoker.get<T>(
            path = DISCOVER_PAGE_PATH,
            sessionHeaderValue = null,
            queries = query?.let { mapOf("query" to it) }.orEmpty(),
            headers = headers,
        )!!
    }

    private fun <T> withHttpSession(loggedOut: Boolean = true, fetch: () -> T): T = env.of(Env.DEVELOPMENT) {
        if (loggedOut) {
            sessionDataProvider.setLoggedOutUser()
        } else {
            sessionDataProvider.setRetailerUser(retailerToken = testSetupHelper.createRetailer().token)
        }
        try {
            fetch()
        } finally {
            sessionDataProvider.remove()
        }
    }

    private fun getDiscoverPageBanner(
        query: String,
        localeOverride: String? = null,
        userAgent: UserAgent? = null,
    ): LayoutElement {
        val fetchBanner = {
            anonymousUserTester.getDiscoverPage(
                DiscoverPageLayoutRequest(query = query),
            ).layoutElements.first { it.type == LayoutElement.Type.MARKETING_BANNER }
        }
        return if (localeOverride == null && userAgent == null) {
            fetchBanner()
        } else {
            anonymousUserTester.withRequestInformationOverride(
                headers = localeOverride?.let { mapOf(RequestInformation.LOCALE_OVERRIDE_HEADER_NAME to it) },
                userAgent = userAgent,
            ) {
                fetchBanner()
            }
        }
    }

    private fun insertCustomImage(
        query: String = TEST_QUERY,
        backgroundColor: String = DEFAULT_BACKGROUND_COLOR,
        mainTextColour: String = DEFAULT_MAIN_TEXT_COLOR,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = discoverPageImageDynamoDbProvider,
            keyToValue = mapOf(
                query to DiscoverPageImageDynamoDbProvider.DiscoverPageImage(
                    imageUrl = CUSTOM_IMAGE_URL,
                    backgroundImageColour = backgroundColor,
                    mainTextColour = mainTextColour,
                    altText = CUSTOM_ALT_TEXT,
                ),
            ),
        )
    }

    private fun insertTranslation(
        untranslatedQuery: String,
        language: Language,
        translatedQuery: String,
    ) {
        val terminologyPrefix = settings.get(SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413)
        dataProviderTester.insertIntoDynamo(
            dataProvider = queryTranslationWithTerminologyDataProvider,
            keyToValue = mapOf(
                QueryTranslationWithTerminologyDataProvider.QueryTextLanguageAndTerminologyKey(
                    untranslatedQuery.lowercase(),
                    "${language.name}|${terminologyPrefix}_${language.name}",
                ) to translatedQuery,
            ),
        )
    }

    private fun LayoutElement.assertHeroBanner(
        expectedImageUrl: String,
        expectedAltText: String? = null,
        mainTextColour: String = DEFAULT_MAIN_TEXT_COLOR,
        expectedBackgroundColor: String = DEFAULT_BACKGROUND_COLOR,
    ) {
        assertThat(type).isEqualTo(LayoutElement.Type.MARKETING_BANNER)
        assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
        assertThat(mainTextColor).isEqualTo(mainTextColour)
        assertThat(backgroundColor).isEqualTo(expectedBackgroundColor)
        assertThat(images).hasSize(1)
        assertThat(images.first().url).isEqualTo(expectedImageUrl)
        if (expectedAltText != null) {
            assertThat(images.first().altText).isEqualTo(expectedAltText)
        }
    }
}
