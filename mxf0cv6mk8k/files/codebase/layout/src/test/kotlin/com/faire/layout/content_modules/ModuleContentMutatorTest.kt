package com.faire.layout.content_modules

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.content_modules.ContentModuleParser.DIVIDER
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private val LOCALE_KEY = LocaleKey.ENGLISH
private const val TOP_BRANDS_METHODOLOGY_STRING_KEY = "layout.aeo.top_brands.methodology"
private const val METHODOLOGY = "Top brands are determined automatically from sales data."

private const val BRANDS_ARTICLE_MODULE_TYPE = "brands_article"
private const val BRANDS_TABLE_MODULE_TYPE = "brands_table"
private const val TABLE_JSON = """{"columns": [["Brand"]], "rows": [[["Acme"]]]}"""

@TagProductArea(ProductArea.SEO)
internal class ModuleContentMutatorTest {
    private val stringTranslator = mockk<StringTranslator> {
        every { get(LOCALE_KEY, TOP_BRANDS_METHODOLOGY_STRING_KEY) } returns METHODOLOGY
    }

    private val mutator = ModuleContentMutator(stringTranslator = stringTranslator)

    @ParameterizedTest
    @ValueSource(strings = [BRANDS_ARTICLE_MODULE_TYPE, BRANDS_TABLE_MODULE_TYPE])
    fun `appends the top brands methodology as its own divider-separated piece`(moduleType: String) {
        val mutated = mutator.applyApplicableMutations(
            content = TABLE_JSON,
            moduleType = moduleType,
            localeKey = LOCALE_KEY,
        )

        assertThat(mutated).isEqualTo("$TABLE_JSON\n$DIVIDER\n> $METHODOLOGY")
    }

    @Test
    fun `keeps the divider and the appended piece each on their own line when content ends with a newline`() {
        val mutated = mutator.applyApplicableMutations(
            content = "$TABLE_JSON\n\n",
            moduleType = BRANDS_ARTICLE_MODULE_TYPE,
            localeKey = LOCALE_KEY,
        )

        assertThat(mutated).isEqualTo("$TABLE_JSON\n$DIVIDER\n> $METHODOLOGY")
    }

    @ParameterizedTest
    @ValueSource(strings = ["  Brands_Article ", "\tBRANDS_TABLE\n"])
    fun `matches a qualifying module type ignoring case and surrounding whitespace`(moduleType: String) {
        val mutated = mutator.applyApplicableMutations(
            content = TABLE_JSON,
            moduleType = moduleType,
            localeKey = LOCALE_KEY,
        )

        assertThat(mutated).isEqualTo("$TABLE_JSON\n$DIVIDER\n> $METHODOLOGY")
    }

    @Test
    fun `leaves content untouched for a module type with no applicable mutation`() {
        val mutated = mutator.applyApplicableMutations(
            content = TABLE_JSON,
            moduleType = "text",
            localeKey = LOCALE_KEY,
        )

        assertThat(mutated).isEqualTo(TABLE_JSON)
    }

    @Test
    fun `leaves content untouched when the module type is missing`() {
        val mutated = mutator.applyApplicableMutations(
            content = TABLE_JSON,
            moduleType = null,
            localeKey = LOCALE_KEY,
        )

        assertThat(mutated).isEqualTo(TABLE_JSON)
    }

    @Test
    fun `mutated content parses into the original pieces plus the methodology as a trailing text piece`() {
        val mutated = mutator.applyApplicableMutations(
            content = "Intro markdown$DIVIDER$TABLE_JSON",
            moduleType = BRANDS_ARTICLE_MODULE_TYPE,
            localeKey = LOCALE_KEY,
        )

        val contents = ContentModuleParser.parseRawModuleContents(mutated)

        assertThat(contents).hasSize(3)
        assertThat(contents[0].text?.text).isEqualTo("Intro markdown")
        assertThat(contents[1].table).isNotNull()
        assertThat(contents[2].text?.text).isEqualTo("> $METHODOLOGY")
        assertThat(contents[2].text?.isMarkdown).isTrue()
    }
}
