package com.faire.layout.actions.seo

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.FORWARDED_PATH_HEADER
import com.faire.core.session.useragent.UserAgent
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.AnonymousUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import com.faire.seo.providers.data_for_seo.DFSPopularQueryProvider
import com.faire.seo.providers.internal_pipeline.PopularQueryDynamoProvider
import com.faire.seo.providers.internal_pipeline.PopularQueryDynamoProvider.Companion.PopularQuery
import com.faire.seo.providers.internal_pipeline.PopularQueryMembershipCache
import com.faire.seo.support.CoreSeoSettings.COMPANY_NAME_IP_DISCOVER_TERMS_LIST
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoSearchMetadataActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    lateinit var settingsMutator: SettingsMutator

    @Inject
    lateinit var dataProviderTester: DataProviderTester

    @Inject
    lateinit var popularQueryDynamoProvider: PopularQueryDynamoProvider

    @Inject
    lateinit var popularQueryMembershipCache: PopularQueryMembershipCache

    lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
        popularQueryMembershipCache.populateLocale(
            localePartition = popularQueryDynamoProvider.getPartitionKeyString(LocaleKey(Country.USA, Language.ENG)),
            popularQueries = listOf(PopularQuery("candles", rank = 1)),
        )
    }

    @Test
    fun `discover pages for company name or IP terms use the search results title`() {
        settingsMutator.writeSingleValue(COMPANY_NAME_IP_DISCOVER_TERMS_LIST, listOf("chanel"))

        val chanelMetaData = anonymousUserTester.getDiscoverMetaData("chanel")
        assertThat(chanelMetaData.title).isEqualTo("Wholesale chanel search results")
        assertThat(chanelMetaData.isCompanyNameOrIpTerm).isTrue()

        val partialMatchMetaData = anonymousUserTester.getDiscoverMetaData("vintage-chanel-bag")
        assertThat(partialMatchMetaData.title).isEqualTo("Wholesale vintage chanel bag search results")
        assertThat(partialMatchMetaData.isCompanyNameOrIpTerm).isTrue()
    }

    @Test
    fun `discover pages for non company name or IP terms use the default title`() {
        settingsMutator.writeSingleValue(COMPANY_NAME_IP_DISCOVER_TERMS_LIST, listOf("chanel"))

        val metaData = anonymousUserTester.getDiscoverMetaData("candles")
        assertThat(metaData.title).isEqualTo("Wholesale candles for your store")
        assertThat(metaData.isCompanyNameOrIpTerm).isFalse()
    }

    @Test
    fun `discover title handles company terms with punctuation and regex metacharacters`() {
        settingsMutator.writeSingleValue(
            COMPANY_NAME_IP_DISCOVER_TERMS_LIST,
            listOf("tiffany & co.", "c++ (programming)"),
        )

        // A term that ends in punctuation still matches as a whole token (look-around boundaries, not \b).
        assertThat(anonymousUserTester.getDiscoverMetaData("tiffany-&-co.").title)
            .isEqualTo("Wholesale tiffany & co. search results")
        // A term with regex metacharacters is matched literally rather than interpreted as regex syntax.
        assertThat(anonymousUserTester.getDiscoverMetaData("c++-(programming)").title)
            .isEqualTo("Wholesale c++ (programming) search results")
        // A term with regex metacharacters must not blow up matching for unrelated queries.
        assertThat(anonymousUserTester.getDiscoverMetaData("candles").title)
            .isEqualTo("Wholesale candles for your store")
    }

    @Test
    fun `discover title matches company terms whose configured value needs normalization`() {
        settingsMutator.writeSingleValue(COMPANY_NAME_IP_DISCOVER_TERMS_LIST, listOf("Levi's", "coca-cola"))

        assertThat(anonymousUserTester.getDiscoverMetaData("levis").title)
            .isEqualTo("Wholesale levis search results")
        assertThat(anonymousUserTester.getDiscoverMetaData("levis-jeans").title)
            .isEqualTo("Wholesale levis jeans search results")
        assertThat(anonymousUserTester.getDiscoverMetaData("coca-cola").title)
            .isEqualTo("Wholesale coca cola search results")
    }

    @Test
    fun `discover pages in the keyword pipeline should be indexable`() {
        val metaData = anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getDiscoverMetaData("candles")
        }
        assertThat(metaData.robotMetaTag?.index).isTrue()
        assertThat(metaData.robotMetaTag?.follow).isTrue()
    }

    @Test
    fun `discover pages not in the keyword pipeline should not be indexable`() {
        val metaData = anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getDiscoverMetaData("unpopular-term")
        }
        assertThat(metaData.robotMetaTag?.index).isFalse()
        assertThat(metaData.robotMetaTag?.follow).isTrue()
    }

    @Test
    fun `discover pages in the external keyword pipeline should be indexable`() {
        dataProviderTester.loadFromFileLines<DFSPopularQueryProvider>(
            """
            dfs keyword,USA,ENG,664
            """.trimIndent(),
        )

        val metaData = anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getDiscoverMetaData("dfs-keyword")
        }
        assertThat(metaData.robotMetaTag?.index).isTrue()
        assertThat(metaData.robotMetaTag?.follow).isTrue()
    }

    @Test
    fun `discover pages in the keyword pipeline with page params should be indexable`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("page" to "2"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            val metaData = anonymousUserTester.getDiscoverMetaData("candles")
            assertThat(metaData.robotMetaTag?.index).isTrue()
            assertThat(metaData.robotMetaTag?.follow).isTrue()
        }
    }

    @Test
    fun `discover pages in the keyword pipeline with filter params should be indexable`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("page" to "2", "filter" to "test"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            val metaData = anonymousUserTester.getDiscoverMetaData("candles")
            assertThat(metaData.robotMetaTag?.index).isTrue()
            assertThat(metaData.robotMetaTag?.follow).isTrue()
        }

        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("filter" to "test"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            val metaData = anonymousUserTester.getDiscoverMetaData("candles")
            assertThat(metaData.robotMetaTag?.index).isTrue()
            assertThat(metaData.robotMetaTag?.follow).isTrue()
        }
    }

    @Test
    fun `discover pages in the keyword pipeline with valid pagination should be indexable`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("page" to "11"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            val metaData = anonymousUserTester.getDiscoverMetaData("candles")
            assertThat(metaData.robotMetaTag?.index).isTrue()
            assertThat(metaData.robotMetaTag?.follow).isTrue()
        }
    }

    @Test
    fun `discover pages in the keyword pipeline with any pagination should be indexable`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("page" to "12"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            val metaData = anonymousUserTester.getDiscoverMetaData("candles")
            assertThat(metaData.robotMetaTag?.index).isTrue()
            assertThat(metaData.robotMetaTag?.follow).isTrue()
        }
    }

    @Test
    fun `discover pages in the keyword pipeline with arbitrary query params should be indexable`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("minOrderAmount" to "50", "freeShipping" to "true"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            val metaData = anonymousUserTester.getDiscoverMetaData("candles")
            assertThat(metaData.robotMetaTag?.index).isTrue()
            assertThat(metaData.robotMetaTag?.follow).isTrue()
        }
    }

    @Test
    fun `canonical url is added to product discover pages`() {
        val expectedResults = listOf(
            "candle" to "https://www.faire.com/discover/candle",
            "candle!" to "https://www.faire.com/discover/candle%21",
            "candle-jar" to "https://www.faire.com/discover/candle-jar",
            "candle-jar+holder" to "https://www.faire.com/discover/candle-jar%2Bholder",
        )

        anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            for ((query, canonical) in expectedResults) {
                assertThat(anonymousUserTester.getDiscoverMetaData(query).alternate?.canonical).isEqualTo(canonical)
            }
        }
    }

    @Test
    fun `canonical url ignores query string filters`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("filters" to "category%3Ahome_living"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            assertThat(anonymousUserTester.getDiscoverMetaData("candle").alternate?.canonical)
                .isEqualTo("https://www.faire.com/discover/candle")
        }
    }

    @Test
    fun `canonical url strips arbitrary query params`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("minOrderAmount" to "50", "freeShipping" to "true"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            assertThat(anonymousUserTester.getDiscoverMetaData("high-visibility").alternate?.canonical)
                .isEqualTo("https://www.faire.com/discover/high-visibility")
        }
    }

    @Test
    fun `canonical url strips pagination query params`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("page" to "3"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            assertThat(anonymousUserTester.getDiscoverMetaData("candle").alternate?.canonical)
                .isEqualTo("https://www.faire.com/discover/candle")
        }
    }

    @Test
    fun `canonical url strips multiple mixed query params`() {
        anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("page" to "3", "minOrderAmount" to "50", "filters" to "category:home"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            assertThat(anonymousUserTester.getDiscoverMetaData("candle").alternate?.canonical)
                .isEqualTo("https://www.faire.com/discover/candle")
        }
    }

    @Test
    fun `localized canonical url is added to product discover pages`() {
        val expectedResults = listOf(
            "candle" to "https://www.faire.com/fr/discover/candle",
            "candle!" to "https://www.faire.com/fr/discover/candle%21",
            "candle-jar" to "https://www.faire.com/fr/discover/candle-jar",
            "candle-jar+holder" to "https://www.faire.com/fr/discover/candle-jar%2Bholder",
        )

        for ((query, canonical) in expectedResults) {
            anonymousUserTester.withRequestInformationOverride(
                headers = mapOf(FORWARDED_PATH_HEADER to "/fr"),
                userAgent = UserAgent.from("GoogleBot"),
            ) {
                assertThat(anonymousUserTester.getDiscoverMetaData(query).alternate?.canonical).isEqualTo(canonical)
            }
        }
    }

    @Test
    fun `localized canonical url ignores query string filters`() {
        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(FORWARDED_PATH_HEADER to "/fr"),
            queryParams = mapOf("filters" to "category%3Ahome_living"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            assertThat(anonymousUserTester.getDiscoverMetaData("candle").alternate?.canonical)
                .isEqualTo("https://www.faire.com/fr/discover/candle")
        }
    }

    @Test
    fun `country-localized canonical url is added to discover pages`() {
        val expectedResults = listOf(
            "candle" to "https://www.faire.com/en-gb/discover/candle",
            "candle!" to "https://www.faire.com/en-gb/discover/candle%21",
            "candle-jar" to "https://www.faire.com/en-gb/discover/candle-jar",
            "candle-jar+holder" to "https://www.faire.com/en-gb/discover/candle-jar%2Bholder",
        )

        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(FORWARDED_PATH_HEADER to "/en-gb"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            for ((query, canonical) in expectedResults) {
                assertThat(anonymousUserTester.getDiscoverMetaData(query).alternate?.canonical).isEqualTo(canonical)
            }
        }
    }
}
