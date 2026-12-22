package com.faire.layout.actions.seo

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.data.provider.DataProviderTester
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_LONDON_IP
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_NEW_YORK_IP
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_ONTARIO_IP
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.AnonymousUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import com.faire.seo.providers.DiscoverPageAiContent
import com.faire.seo.providers.DiscoverPageAiContentProvider
import com.faire.seo.providers.DiscoverPageAiDescription
import com.faire.seo.providers.DiscoverPageAiDescriptionProvider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val VALUE_PROP_1_DEFAULT = "Get 50% off your first order"
private const val VALUE_PROP_2_DEFAULT = "Pay 60 days later"
private const val VALUE_PROP_3_DEFAULT = "Free returns on new brands orders"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageAiContentActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    lateinit var dataProviderTester: DataProviderTester

    @Inject
    lateinit var discoverPageAiContentProvider: DiscoverPageAiContentProvider

    @Inject
    lateinit var discoverPageAiDescriptionProvider: DiscoverPageAiDescriptionProvider

    lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @Test
    fun `returns response for term`() {
        generateContentInDynamo()
        val response = anonymousUserTester.discoverPageAiContent("candle")
        assertThat(response.subCopy).isEqualTo("subCopy.")
    }

    @Test
    fun `handles percent encoded and dashes`() {
        generateContentInDynamo(term = "candle holder")

        assertThat(
            anonymousUserTester.discoverPageAiContent("candle holder")
                .subCopy,
        ).isEqualTo("subCopy.")

        assertThat(
            anonymousUserTester.discoverPageAiContent("candle%20holder")
                .subCopy,
        ).isEqualTo("subCopy.")

        assertThat(
            anonymousUserTester.discoverPageAiContent("candle-holder")
                .subCopy,
        ).isEqualTo("subCopy.")
    }

    @Test
    fun `returns empty response for non-English languages`() {
        generateContentInDynamo(language = Language.FRA)

        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(RequestInformation.LOCALE_OVERRIDE_HEADER_NAME to "fr"),
        ) {
            val response = anonymousUserTester.discoverPageAiContent("candle")

            with(response) {
                assertThat(subCopy).isNull()
                assertThat(relatedSearchesIntro).isNull()
                assertThat(featuredBrandsIntro).isNull()
                assertThat(moreToExploreIntro).isNull()
                assertThat(filteredSectionHeader1).isNull()
                assertThat(filteredSectionHeader2).isNull()
            }
        }
    }

    @Test
    fun `returns empty response when no content exists in database`() {
        val response = anonymousUserTester.discoverPageAiContent("nonexistent")

        with(response) {
            assertThat(subCopy).isNull()
            assertThat(relatedSearchesIntro).isNull()
            assertThat(featuredBrandsIntro).isNull()
            assertThat(moreToExploreIntro).isNull()
            assertThat(filteredSectionHeader1).isNull()
            assertThat(filteredSectionHeader2).isNull()
        }
    }

    @Test
    fun `returns USA content regardless of user country`() {
        // Create content only for USA (DynamoDB implementation is currently USA-only)
        generateContentInDynamo(term = "candle", country = Country.USA, subCopy = "USA content")

        val response = anonymousUserTester.withRequestInformationOverride(
            ipAddress = TEST_ONTARIO_IP, // User from Canada
        ) {
            anonymousUserTester.discoverPageAiContent("candle")
        }

        // Should return USA content since that's the only locale supported
        assertThat(response.subCopy).isEqualTo("USA content")
    }

    @Test
    fun `returns USA content when available`() {
        // Create content for USA (only locale supported in DynamoDB implementation)
        generateContentInDynamo(term = "candle", country = Country.USA, subCopy = "USA content")

        val response = anonymousUserTester.withRequestInformationOverride(
            ipAddress = TEST_LONDON_IP, // User from UK
        ) {
            anonymousUserTester.discoverPageAiContent("candle")
        }

        // Should return USA content since it's the supported locale
        assertThat(response.subCopy).isEqualTo("USA content")
    }

    @Test
    fun `returns empty response when no USA content available`() {
        // Don't create any USA content - DynamoDB implementation only looks for USA/English
        // User from USA should get empty response when no content exists
        val response = anonymousUserTester.discoverPageAiContent("candle")

        // Should return empty response since no USA content exists
        with(response) {
            assertThat(subCopy).isNull()
            assertThat(relatedSearchesIntro).isNull()
            assertThat(featuredBrandsIntro).isNull()
            assertThat(moreToExploreIntro).isNull()
            assertThat(filteredSectionHeader1).isNull()
            assertThat(filteredSectionHeader2).isNull()
        }
    }

    @Test
    fun `returns all content fields when available`() {
        generateContentInDynamo(
            term = "candle",
            subCopy = "Test subcopy.",
            relatedSearchesIntro = "Test related searches",
            featuredBrandsIntro = "Test featured brands",
            moreToExploreIntro = "Test more to explore",
            filteredSectionHeader1 = "Test header 1",
            filteredSectionHeader2 = "Test header 2",
        )

        val response = anonymousUserTester.discoverPageAiContent("candle")

        with(response) {
            assertThat(subCopy).isEqualTo("Test subcopy.")
            assertThat(relatedSearchesIntro).isEqualTo("Test related searches")
            assertThat(featuredBrandsIntro).isEqualTo("Test featured brands")
            assertThat(moreToExploreIntro).isEqualTo("Test more to explore")
            assertThat(filteredSectionHeader1).isEqualTo("Test header 1")
            assertThat(filteredSectionHeader2).isEqualTo("Test header 2")
            assertThat(filteredKey1).isEqualTo("filteredKey1")
            assertThat(filteredKey2).isEqualTo("filteredKey2")
        }
    }

    @Test
    fun `returns description fields from description table`() {
        generateContentInDynamo(term = "candle")
        generateDescriptionInDynamo(
            term = "candle",
            simpleDescription = "Simple description",
        )

        val response = anonymousUserTester.discoverPageAiContent("candle")

        with(response) {
            assertThat(simpleDescription).isEqualTo("Simple description")
            assertThat(valueProps1).isEqualTo(VALUE_PROP_1_DEFAULT)
            assertThat(valueProps2).isEqualTo(VALUE_PROP_2_DEFAULT)
            assertThat(valueProps3).isEqualTo(VALUE_PROP_3_DEFAULT)
        }
    }

    @Test
    fun `falls back to decoded query for description when normalized query misses`() {
        generateDescriptionInDynamo(
            term = "candle-holder",
            simpleDescription = "Description keyed by decoded query",
        )

        val response = anonymousUserTester.discoverPageAiContent("candle-holder")

        with(response) {
            assertThat(simpleDescription).isEqualTo("Description keyed by decoded query")
            assertThat(valueProps1).isEqualTo(VALUE_PROP_1_DEFAULT)
            assertThat(valueProps2).isEqualTo(VALUE_PROP_2_DEFAULT)
            assertThat(valueProps3).isEqualTo(VALUE_PROP_3_DEFAULT)
        }
    }

    @Test
    fun `returns description fields even when base content is missing`() {
        generateDescriptionInDynamo(
            term = "candle",
            simpleDescription = "Simple description only",
        )

        val response = anonymousUserTester.discoverPageAiContent("candle")

        with(response) {
            assertThat(subCopy).isNull()
            assertThat(relatedSearchesIntro).isNull()
            assertThat(featuredBrandsIntro).isNull()
            assertThat(moreToExploreIntro).isNull()
            assertThat(filteredSectionHeader1).isNull()
            assertThat(filteredSectionHeader2).isNull()
            assertThat(simpleDescription).isEqualTo("Simple description only")
            assertThat(valueProps1).isEqualTo(VALUE_PROP_1_DEFAULT)
            assertThat(valueProps2).isEqualTo(VALUE_PROP_2_DEFAULT)
            assertThat(valueProps3).isEqualTo(VALUE_PROP_3_DEFAULT)
        }
    }

    @Test
    fun `does not return description fields when description status is error`() {
        generateDescriptionInDynamo(
            term = "candle",
            simpleDescription = "Should not be returned",
            status = "error",
        )

        val response = anonymousUserTester.discoverPageAiContent("candle")

        with(response) {
            assertThat(simpleDescription).isNull()
            assertThat(valueProps1).isNull()
            assertThat(valueProps2).isNull()
            assertThat(valueProps3).isNull()
        }
    }

    @Test
    fun `uses dynamo provider`() {
        // Insert test data into DynamoDB using dataProviderTester
        val localeKey = LocaleKey(Country.USA, Language.ENG)
        val aiContent = DiscoverPageAiContent(
            gptModel = "gpt-4",
            metaTitleAiText = "Dynamo meta title",
            metaDescriptionAiText = "Dynamo meta description",
            subCopyAiText = "Dynamo sub copy content",
            relatedSearchesIntroAiText = "Dynamo related searches intro",
            featuredBrandsIntroAiText = "Dynamo featured brands intro",
            moreToExploreIntroAiText = "Dynamo more to explore intro",
            filteredSectionHeader1AiText = "Dynamo filtered header 1",
            filteredSectionHeader2AiText = "Dynamo filtered header 2",
            filteredKey1 = "dynamo_key1",
            filteredKey2 = "dynamo_key2",
            queryIntentAiText = "Dynamo query intent",
        )

        dataProviderTester.insertIntoDynamo(
            discoverPageAiContentProvider,
            mapOf(
                DiscoverPageAiContentProvider.DiscoverPageKey(localeKey, "candle") to aiContent,
            ),
        )

        // Now test that the API returns the DynamoDB content
        val response = anonymousUserTester.discoverPageAiContent("candle")

        with(response) {
            assertThat(subCopy).isEqualTo("Dynamo sub copy content")
            assertThat(relatedSearchesIntro).isEqualTo("Dynamo related searches intro")
            assertThat(featuredBrandsIntro).isEqualTo("Dynamo featured brands intro")
            assertThat(moreToExploreIntro).isEqualTo("Dynamo more to explore intro")
            assertThat(filteredSectionHeader1).isEqualTo("Dynamo filtered header 1")
            assertThat(filteredSectionHeader2).isEqualTo("Dynamo filtered header 2")
            assertThat(filteredKey1).isEqualTo("dynamo_key1")
            assertThat(filteredKey2).isEqualTo("dynamo_key2")
        }

        // Verify that only DynamoDB content is used (database content is ignored)
        val responseAfterMultipleInserts = anonymousUserTester.discoverPageAiContent("candle")

        // Should return DynamoDB content, proving DynamoDB path is always used
        assertThat(responseAfterMultipleInserts.subCopy).isEqualTo("Dynamo sub copy content")
    }

    @Test
    fun `dynamo provider can retrieve content with locale key format`() {
        // Insert test data into DynamoDB with different locale keys
        val usaContent = DiscoverPageAiContent(
            gptModel = "gpt-4",
            subCopyAiText = "USA candle content",
            relatedSearchesIntroAiText = "USA related searches",
        )

        dataProviderTester.insertIntoDynamo(
            discoverPageAiContentProvider,
            mapOf(
                DiscoverPageAiContentProvider.DiscoverPageKey(LocaleKey(Country.USA, Language.ENG), "candle") to usaContent,
            ),
        )

        // Verify USA content retrieval
        val usaResult = discoverPageAiContentProvider.getContent(LocaleKey(Country.USA, Language.ENG), "candle")
        assertThat(usaResult?.subCopyAiText).isEqualTo("USA candle content")
        assertThat(usaResult?.relatedSearchesIntroAiText).isEqualTo("USA related searches")

        anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_NEW_YORK_IP) {
            val response = anonymousUserTester.discoverPageAiContent("candle")
            with(response) {
                assertThat(subCopy).isEqualTo("USA candle content")
                assertThat(relatedSearchesIntro).isEqualTo("USA related searches")
            }
        }

        anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_ONTARIO_IP) {
            val response = anonymousUserTester.discoverPageAiContent("candle")
            with(response) {
                assertThat(subCopy).isEqualTo("USA candle content")
                assertThat(relatedSearchesIntro).isEqualTo("USA related searches")
            }
        }
    }

    private fun generateContentInDynamo(
        term: String = "candle",
        country: Country = Country.USA,
        language: Language = Language.ENG,
        subCopy: String = "subCopy.",
        relatedSearchesIntro: String? = "relatedSearchesIntro.",
        featuredBrandsIntro: String? = "featuredBrandsIntro.",
        moreToExploreIntro: String? = "moreToExploreIntro.",
        filteredSectionHeader1: String? = "filteredSectionHeader1.",
        filteredSectionHeader2: String? = "filteredSectionHeader2.",
    ) {
        val localeKey = LocaleKey(country, language)
        val aiContent = DiscoverPageAiContent(
            gptModel = "gpt-4",
            metaTitleAiText = "meta title",
            metaDescriptionAiText = "meta description",
            subCopyAiText = subCopy,
            relatedSearchesIntroAiText = relatedSearchesIntro,
            featuredBrandsIntroAiText = featuredBrandsIntro,
            moreToExploreIntroAiText = moreToExploreIntro,
            filteredSectionHeader1AiText = filteredSectionHeader1,
            filteredSectionHeader2AiText = filteredSectionHeader2,
            filteredKey1 = "filteredKey1",
            filteredKey2 = "filteredKey2",
            queryIntentAiText = "queryIntent",
        )

        dataProviderTester.insertIntoDynamo(
            discoverPageAiContentProvider,
            mapOf(
                DiscoverPageAiContentProvider.DiscoverPageKey(localeKey, term) to aiContent,
            ),
        )
    }

    private fun generateDescriptionInDynamo(
        term: String = "candle",
        country: Country = Country.USA,
        language: Language = Language.ENG,
        simpleDescription: String? = "Simple description",
        valueProps1: String? = VALUE_PROP_1_DEFAULT,
        valueProps2: String? = VALUE_PROP_2_DEFAULT,
        valueProps3: String? = VALUE_PROP_3_DEFAULT,
        status: String? = "ok",
    ) {
        val descriptionContent = DiscoverPageAiDescription(
            simpleDescription = simpleDescription,
            valueProps1 = valueProps1,
            valueProps2 = valueProps2,
            valueProps3 = valueProps3,
            status = status,
        )

        dataProviderTester.insertIntoDynamo(
            discoverPageAiDescriptionProvider,
            mapOf(
                DiscoverPageAiDescriptionProvider.DiscoverPageDescriptionKey(
                    query = term,
                    locale = "${language.name}_${country.iso3166alpha3}",
                ) to
                    descriptionContent,
            ),
        )
    }
}
