package com.faire.layout.discover_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import com.faire.search.querytranslation.QueryTranslationWithTerminologyDataProvider
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider.DiscoverPageImage
import com.faire.seo.support.CoreSeoSettings.ENABLE_DISCOVER_PAGE_LOCALIZED_AI_HERO_261106
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TERMINOLOGY_PREFIX = "search_terminology"
private const val TERMINOLOGY = "${TERMINOLOGY_PREFIX}_FRA"

@TagProductArea(ProductArea.SEO)
internal class DiscoverPageHeroImageResolverTest {
    private val settings = mockk<Settings>()
    private val discoverPageImageDynamoDbProvider = mockk<DiscoverPageImageDynamoDbProvider>()
    private val queryTranslationWithTerminologyDataProvider = mockk<QueryTranslationWithTerminologyDataProvider>()
    private val sessionData = mockk<SessionData>()

    private val resolver = DiscoverPageHeroImageResolver(
        settings = settings,
        discoverPageImageDynamoDbProvider = discoverPageImageDynamoDbProvider,
        queryTranslationWithTerminologyDataProvider = queryTranslationWithTerminologyDataProvider,
    )

    @Test
    fun `returns the exact-query image without reading translations or the XP`() {
        val image = heroImage()
        every { discoverPageImageDynamoDbProvider.get("bougies") } returns image

        assertThat(resolve("bougies", LocaleKey.FRENCH)).isEqualTo(image)
    }

    @Test
    fun `returns the mapped English image for a French query when the XP is on`() {
        stubMappedLookup(
            query = "bougies",
            language = Language.FRA,
            englishQuery = "candles",
            mappedImage = heroImage(),
            xpEnabled = true,
        )

        assertThat(resolve("bougies", LocaleKey.FRENCH)).isEqualTo(heroImage())
    }

    @Test
    fun `lowercases the translated query before the English image lookup`() {
        stubMappedLookup(
            query = "bougies",
            language = Language.FRA,
            englishQuery = "Candles",
            mappedImage = heroImage(),
            xpEnabled = true,
        )

        assertThat(resolve("bougies", LocaleKey.FRENCH)).isEqualTo(heroImage())
    }

    @Test
    fun `returns null when the XP is off even if a mapped image exists`() {
        stubMappedLookup(
            query = "bougies",
            language = Language.FRA,
            englishQuery = "candles",
            mappedImage = heroImage(),
            xpEnabled = false,
        )

        assertThat(resolve("bougies", LocaleKey.FRENCH)).isNull()
    }

    @Test
    fun `returns null when translation misses`() {
        every { discoverPageImageDynamoDbProvider.get("bougies") } returns null
        every { settings.get(SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413) } returns TERMINOLOGY_PREFIX
        every {
            queryTranslationWithTerminologyDataProvider.getTranslatedQuery(
                "bougies",
                Language.FRA,
                TERMINOLOGY,
            )
        } returns null

        assertThat(resolve("bougies", LocaleKey.FRENCH)).isNull()
    }

    @Test
    fun `returns null when the English image misses`() {
        every { discoverPageImageDynamoDbProvider.get("bougies") } returns null
        every { settings.get(SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413) } returns TERMINOLOGY_PREFIX
        every {
            queryTranslationWithTerminologyDataProvider.getTranslatedQuery(
                "bougies",
                Language.FRA,
                TERMINOLOGY,
            )
        } returns "candles"
        every { discoverPageImageDynamoDbProvider.get("candles") } returns null

        assertThat(resolve("bougies", LocaleKey.FRENCH)).isNull()
    }

    @Test
    fun `returns null when translation maps the query to itself`() {
        every { discoverPageImageDynamoDbProvider.get("Bougies") } returns null
        every { settings.get(SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413) } returns TERMINOLOGY_PREFIX
        every {
            queryTranslationWithTerminologyDataProvider.getTranslatedQuery(
                "Bougies",
                Language.FRA,
                TERMINOLOGY,
            )
        } returns "bougies"

        assertThat(resolve("Bougies", LocaleKey.FRENCH)).isNull()
    }

    @Test
    fun `returns null for an English miss without reading translations`() {
        every { discoverPageImageDynamoDbProvider.get("candles") } returns null

        assertThat(resolve("candles", LocaleKey.ENGLISH)).isNull()
    }

    @Test
    fun `returns null for gibberish locale without reading translations`() {
        every { discoverPageImageDynamoDbProvider.get("bougies") } returns null

        assertThat(resolve("bougies", LocaleKey.GIBBERISH)).isNull()
    }

    @Test
    fun `returns null for a robot without reading translations`() {
        every { discoverPageImageDynamoDbProvider.get("bougies") } returns null

        assertThat(resolve("bougies", LocaleKey.FRENCH, isRobot = true)).isNull()
    }

    private fun resolve(
        query: String,
        localeKey: LocaleKey,
        isRobot: Boolean = false,
    ): DiscoverPageImage? {
        every { sessionData.isRobot } returns isRobot
        return resolver.resolve(query, localeKey, sessionData)
    }

    private fun stubMappedLookup(
        query: String,
        language: Language,
        englishQuery: String,
        mappedImage: DiscoverPageImage,
        xpEnabled: Boolean,
    ) {
        every { discoverPageImageDynamoDbProvider.get(query) } returns null
        every { settings.get(SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413) } returns TERMINOLOGY_PREFIX
        every {
            queryTranslationWithTerminologyDataProvider.getTranslatedQuery(
                query,
                language,
                "${TERMINOLOGY_PREFIX}_${language.name}",
            )
        } returns englishQuery
        every { discoverPageImageDynamoDbProvider.get(englishQuery.lowercase()) } returns mappedImage
        every {
            settings.getAndRecordAssignment(sessionData, ENABLE_DISCOVER_PAGE_LOCALIZED_AI_HERO_261106)
        } returns xpEnabled
    }

    private fun heroImage(): DiscoverPageImage = DiscoverPageImage(
        imageUrl = "https://example.com/hero.png",
        backgroundImageColour = "#083114",
        mainTextColour = "#ffffff",
        altText = "alt",
    )
}
