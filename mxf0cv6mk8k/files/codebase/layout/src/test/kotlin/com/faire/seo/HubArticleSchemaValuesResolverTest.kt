package com.faire.seo

import com.faire.core.env.EnvModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.home.seo.CanonicalUrlCommonUtils
import com.faire.layout.content.ArticleMetadata
import com.faire.layout.content_modules.providers.ArticleIdAndMetadata
import com.faire.localization.LocaleKey
import com.faire.proto.data.Image
import com.faire.seo.schema.OrganizationSchema
import com.google.gson.Gson
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val URL_IDENTIFIER = "/home-decor/bath/candle-colors/buying-guide"
private const val SITE_PREFIX = "https://www.faire.com"
private const val CANONICAL_URL = "$SITE_PREFIX/hub$URL_IDENTIFIER"
private const val H1 = "How to choose candle colors"
private const val TITLE = "Candle colors"
private const val META_DESCRIPTION = "Pick candle colors that sell."
private const val IMAGE_URL = "https://cdn.faire.com/candle.png"
private const val PUBLISHED_DATE = "2026-11-02"
private const val CATEGORY = "Home decor"
private const val HUB_ARTICLE_JSON_LD_AFTER_AUTHOR =
    ""","@context":"https://schema.org","datePublished":"2026-11-02",""" +
        """"description":"Pick candle colors that sell.",""" +
        """"headline":"How to choose \"candle\" colors \u003c/script\u003e",""" +
        """"image":"https://cdn.faire.com/candle.png","inLanguage":"en-US",""" +
        """"mainEntityOfPage":"https://www.faire.com/hub/home-decor/bath/candle-colors/buying-guide",""" +
        """"@type":["Article"]}"""

@TagProductArea(ProductArea.SEO)
internal class HubArticleSchemaValuesResolverTest {
    private val canonicalUrlCommonUtils = mockk<CanonicalUrlCommonUtils> {
        every { localizedSitePrefix() } returns SITE_PREFIX
        every { hubArticleCanonicalUrl(URL_IDENTIFIER) } returns CANONICAL_URL
    }
    private val resolver = HubArticleSchemaValuesResolver(
        canonicalUrlCommonUtils = canonicalUrlCommonUtils,
    )

    @Test
    fun `maps the article metadata to the schema values`() {
        val values = resolver.resolve(
            urlIdentifier = " $URL_IDENTIFIER ",
            article = article(
                ArticleMetadata(
                    urlIdentifier = URL_IDENTIFIER,
                    title = TITLE,
                    category = "Kids & baby",
                    h1 = H1,
                    metaDescription = META_DESCRIPTION,
                    image = Image(url = IMAGE_URL),
                    publishedDate = PUBLISHED_DATE,
                ),
                effectiveLocaleKey = LocaleKey.ENGLISH_GB,
            ),
        )

        assertThat(values).isEqualTo(
            ArticleSchemaValues(
                headline = H1,
                description = META_DESCRIPTION,
                imageUrl = IMAGE_URL,
                datePublished = PUBLISHED_DATE,
                inLanguage = "en-GB",
                articleSection = "Kids & baby",
                mainEntityOfPage = CANONICAL_URL,
            ),
        )
    }

    @Test
    fun `falls back to the title when the H1 is blank`() {
        val values = resolver.resolve(URL_IDENTIFIER, article(ArticleMetadata(title = TITLE, h1 = " ")))

        assertThat(values?.headline).isEqualTo(TITLE)
    }

    @Test
    fun `returns null when neither H1 nor title is set`() {
        val values = resolver.resolve(URL_IDENTIFIER, article(ArticleMetadata(h1 = "", title = null)))

        assertThat(values).isNull()
    }

    @Test
    fun `leaves out values the metadata does not have`() {
        val values = resolver.resolve(URL_IDENTIFIER, article(ArticleMetadata(title = TITLE)))!!

        with(values) {
            assertThat(description).isNull()
            assertThat(imageUrl).isNull()
            assertThat(datePublished).isNull()
            assertThat(articleSection).isNull()
        }
    }

    @Test
    fun `uses en-US when a non-English request falls back to English content`() {
        val values = resolver.resolve(
            URL_IDENTIFIER,
            article(ArticleMetadata(title = TITLE, category = CATEGORY), effectiveLocaleKey = LocaleKey.ENGLISH),
        )!!

        assertThat(values.inLanguage).isEqualTo("en-US")
        assertThat(values.articleSection).isEqualTo(CATEGORY)
    }

    @Test
    fun `uses the locale the article is served at for the language and keeps the stored category`() {
        val values = resolver.resolve(
            URL_IDENTIFIER,
            article(ArticleMetadata(title = TITLE, category = CATEGORY), effectiveLocaleKey = LocaleKey.FRENCH_CA),
        )!!

        assertThat(values.inLanguage).isEqualTo("fr-CA")
        assertThat(values.articleSection).isEqualTo(CATEGORY)
    }

    @Test
    fun `uses only the language for non-English locales without a regional variant`() {
        val values = resolver.resolve(
            URL_IDENTIFIER,
            article(ArticleMetadata(title = TITLE, category = CATEGORY), effectiveLocaleKey = LocaleKey.GERMAN),
        )!!

        assertThat(values.inLanguage).isEqualTo("de")
        assertThat(values.articleSection).isEqualTo(CATEGORY)
    }

    @Test
    fun `generated hub JSON-LD matches the established hub article schema`() {
        val gson = Guice.createInjector(CommonGsonAdaptersModule, EnvModule()).getInstance(Gson::class.java)
        val values = resolver.resolve(
            URL_IDENTIFIER,
            article(
                ArticleMetadata(
                    title = TITLE,
                    category = CATEGORY,
                    h1 = """How to choose "candle" colors </script>""",
                    metaDescription = META_DESCRIPTION,
                    image = Image(url = IMAGE_URL),
                    publishedDate = PUBLISHED_DATE,
                ),
            ),
        )!!

        val serialized = gson.toJson(RealArticleSchemaGenerator(canonicalUrlCommonUtils).generate(values))

        assertThat(serialized).isEqualTo(
            """{"articleSection":"Home decor","author":""" +
                gson.toJson(OrganizationSchema(url = SITE_PREFIX)) +
                HUB_ARTICLE_JSON_LD_AFTER_AUTHOR,
        )
    }

    private fun article(
        metadata: ArticleMetadata,
        effectiveLocaleKey: LocaleKey = LocaleKey.ENGLISH,
    ): ArticleIdAndMetadata = ArticleIdAndMetadata(
        articleId = "art_candle_colors",
        metadata = metadata,
        effectiveLocaleKey = effectiveLocaleKey,
    )
}
