package com.faire.seo

import com.faire.core.env.EnvModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.home.seo.CanonicalUrlCommonUtils
import com.faire.proto.data.FaireAcademyGuide
import com.faire.seo.schema.AudienceSchema
import com.faire.seo.schema.CreativeWork
import com.faire.seo.schema.OrganizationSchema
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SITE_URL = "https://www.faire.com"
private const val LOCALIZED_SITE_PREFIX = "https://www.faire.com/en-gb"
private const val HEADLINE = "Creating a business plan for your new retail store"
private const val DESCRIPTION = "Create a business plan that maps your vision."
private const val IMAGE_URL = "https://cdn.faire.com/plan.png"
private const val DATE_PUBLISHED = "2026-11-02"
private const val DATE_MODIFIED = "2026-11-20"
private const val IN_LANGUAGE = "en-US"
private const val ARTICLE_SECTION = "Retail Tips"
private const val MAIN_ENTITY_OF_PAGE = "https://www.faire.com/academy/lay-the-groundwork"

@TagProductArea(ProductArea.SEO)
internal class RealArticleSchemaGeneratorTest {
    private val gson = Guice.createInjector(CommonGsonAdaptersModule, EnvModule()).getInstance(Gson::class.java)
    private val canonicalUrlCommonUtils = mockk<CanonicalUrlCommonUtils> {
        every { localizedSitePrefix() } returns LOCALIZED_SITE_PREFIX
    }
    private val generator = RealArticleSchemaGenerator(canonicalUrlCommonUtils)

    @Test
    fun `maps every value to the Article schema`() {
        val schema = generator.generate(
            ArticleSchemaValues(
                description = DESCRIPTION,
                headline = HEADLINE,
                imageUrl = IMAGE_URL,
                types = listOf("Article", "LearningResource"),
                author = OrganizationSchema(url = SITE_URL),
                publisher = OrganizationSchema(url = SITE_URL),
                isAccessibleForFree = false,
                hasPart = listOf(CreativeWork(FaireAcademyGuide.GuideIdentifier.LAY_THE_GROUNDWORK)),
                audience = AudienceSchema(),
                datePublished = DATE_PUBLISHED,
                dateModified = DATE_MODIFIED,
                inLanguage = IN_LANGUAGE,
                articleSection = ARTICLE_SECTION,
                mainEntityOfPage = MAIN_ENTITY_OF_PAGE,
            ),
        )

        val json = toJsonObject(schema)

        assertThat(json.keySet()).containsExactlyInAnyOrder(
            "@context",
            "@type",
            "headline",
            "author",
            "publisher",
            "description",
            "image",
            "datePublished",
            "dateModified",
            "inLanguage",
            "articleSection",
            "mainEntityOfPage",
            "isAccessibleForFree",
            "hasPart",
            "audience",
        )
        with(json) {
            assertThat(get("@context").asString).isEqualTo("https://schema.org")
            assertThat(getAsJsonArray("@type").map { it.asString }).containsExactly("Article", "LearningResource")
            assertThat(get("headline").asString).isEqualTo(HEADLINE)
            assertThat(getAsJsonObject("author").get("url").asString).isEqualTo(SITE_URL)
            assertThat(getAsJsonObject("publisher").get("name").asString).isEqualTo("Faire")
            assertThat(get("description").asString).isEqualTo(DESCRIPTION)
            assertThat(get("image").asString).isEqualTo(IMAGE_URL)
            assertThat(get("datePublished").asString).isEqualTo(DATE_PUBLISHED)
            assertThat(get("dateModified").asString).isEqualTo(DATE_MODIFIED)
            assertThat(get("inLanguage").asString).isEqualTo(IN_LANGUAGE)
            assertThat(get("articleSection").asString).isEqualTo(ARTICLE_SECTION)
            assertThat(get("mainEntityOfPage").asString).isEqualTo(MAIN_ENTITY_OF_PAGE)
            assertThat(get("isAccessibleForFree").asBoolean).isFalse()
            assertThat(getAsJsonArray("hasPart").single().asJsonObject.get("cssSelector").asString)
                .isEqualTo(".LAY_THE_GROUNDWORK")
            assertThat(getAsJsonObject("audience").get("audienceType").asString).isEqualTo("Retailers")
        }
    }

    @Test
    fun `omits optional values that are missing, blank or empty`() {
        val schema = generator.generate(
            ArticleSchemaValues(
                headline = HEADLINE,
                description = " ",
                imageUrl = null,
                datePublished = "",
                dateModified = " ",
                inLanguage = IN_LANGUAGE,
                hasPart = listOf(),
            ),
        )

        assertThat(toJsonObject(schema).keySet())
            .containsExactlyInAnyOrder("@context", "@type", "headline", "author", "inLanguage")
    }

    @Test
    fun `defaults the type to Article`() {
        val json = toJsonObject(generator.generate(ArticleSchemaValues(headline = HEADLINE)))

        assertThat(json.getAsJsonArray("@type").map { it.asString }).containsExactly("Article")
    }

    @Test
    fun `defaults the type to Article when the supplied types are blank`() {
        val json = toJsonObject(generator.generate(ArticleSchemaValues(headline = HEADLINE, types = listOf(" ", ""))))

        assertThat(json.getAsJsonArray("@type").map { it.asString }).containsExactly("Article")
    }

    @Test
    fun `uses the types the caller supplies`() {
        val json = toJsonObject(
            generator.generate(ArticleSchemaValues(headline = HEADLINE, types = listOf("Article", "LearningResource"))),
        )

        assertThat(json.getAsJsonArray("@type").map { it.asString }).containsExactly("Article", "LearningResource")
    }

    @Test
    fun `defaults the author to the Faire Organization at the localized site prefix`() {
        val json = toJsonObject(generator.generate(ArticleSchemaValues(headline = HEADLINE)))

        with(json.getAsJsonObject("author")) {
            assertThat(get("@type").asString).isEqualTo("Organization")
            assertThat(get("name").asString).isEqualTo("Faire")
            assertThat(get("url").asString).isEqualTo(LOCALIZED_SITE_PREFIX)
        }
    }

    @Test
    fun `uses the author the caller supplies`() {
        val json = toJsonObject(
            generator.generate(ArticleSchemaValues(headline = HEADLINE, author = OrganizationSchema(url = SITE_URL))),
        )

        assertThat(json.getAsJsonObject("author").get("url").asString).isEqualTo(SITE_URL)
    }

    @Test
    fun `returns null when the headline is blank`() {
        val schema = generator.generate(ArticleSchemaValues(headline = " "))

        assertThat(schema).isNull()
    }

    @Test
    fun `text with quotes and script tags serializes to valid JSON that cannot close the script element`() {
        val headline = """Say "hi" to Café </script><script>alert(1)</script>"""
        val description = """Back\slash and 'single' quotes"""
        val schema = generator.generate(
            ArticleSchemaValues(headline = headline, description = description),
        )

        val serialized = gson.toJson(schema)

        val json = JsonParser.parseString(serialized).asJsonObject
        assertThat(json.get("headline").asString).isEqualTo(headline)
        assertThat(json.get("description").asString).isEqualTo(description)
        assertThat(serialized).doesNotContain("</script>")
    }

    private fun toJsonObject(schema: Any?): JsonObject = JsonParser.parseString(gson.toJson(schema)).asJsonObject
}
