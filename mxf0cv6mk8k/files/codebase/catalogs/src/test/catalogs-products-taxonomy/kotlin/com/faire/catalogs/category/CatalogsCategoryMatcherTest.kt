package com.faire.catalogs.category

import com.faire.catalogs.category.service.CatalogsCategoryMatcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogsCategoryMatcherTest {

    private val settings = mockk<Settings>()
    private val matcher = CatalogsCategoryMatcher(settings)

    @Test
    fun `pathIdentifierMatchedCategorySettings returns matching settings`() {
        val setting1 = mockk<TypedFeatureSetting<List<String>, Unit>>()
        val setting2 = mockk<TypedFeatureSetting<List<String>, Unit>>()

        every { settings.get(setting1) } returns listOf("path/a", "path/b")
        every { settings.get(setting2) } returns listOf("path/c", "path/d")

        val result = matcher.pathIdentifierMatchedCategorySettings(
            pathIdentifiers = listOf("path/a", "path/c"),
            pathIdentifierSettings = listOf(setting1, setting2),
        )

        assertThat(result).containsExactlyInAnyOrder(setting1, setting2)
    }

    @Test
    fun `pathIdentifierMatchedCategorySettings returns only settings with matching paths`() {
        val setting1 = mockk<TypedFeatureSetting<List<String>, Unit>>()
        val setting2 = mockk<TypedFeatureSetting<List<String>, Unit>>()

        every { settings.get(setting1) } returns listOf("path/a", "path/b")
        every { settings.get(setting2) } returns listOf("path/c", "path/d")

        val result = matcher.pathIdentifierMatchedCategorySettings(
            pathIdentifiers = listOf("path/a"),
            pathIdentifierSettings = listOf(setting1, setting2),
        )

        assertThat(result).containsExactly(setting1)
    }

    @Test
    fun `pathIdentifierMatchedCategorySettings returns empty when no paths match`() {
        val setting1 = mockk<TypedFeatureSetting<List<String>, Unit>>()
        val setting2 = mockk<TypedFeatureSetting<List<String>, Unit>>()

        every { settings.get(setting1) } returns listOf("path/a", "path/b")
        every { settings.get(setting2) } returns listOf("path/c", "path/d")

        val result = matcher.pathIdentifierMatchedCategorySettings(
            pathIdentifiers = listOf("path/x", "path/y"),
            pathIdentifierSettings = listOf(setting1, setting2),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `pathIdentifierMatchedCategorySettings returns empty when no settings provided`() {
        val result = matcher.pathIdentifierMatchedCategorySettings(
            pathIdentifiers = listOf("path/a"),
            pathIdentifierSettings = listOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `pathIdentifierMatchedCategorySettings returns empty when no path identifiers provided`() {
        val setting1 = mockk<TypedFeatureSetting<List<String>, Unit>>()

        every { settings.get(setting1) } returns listOf("path/a", "path/b")

        val result = matcher.pathIdentifierMatchedCategorySettings(
            pathIdentifiers = listOf(),
            pathIdentifierSettings = listOf(setting1),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `pathIdentifierMatchedCategorySettings handles setting with empty path list`() {
        val setting1 = mockk<TypedFeatureSetting<List<String>, Unit>>()
        val setting2 = mockk<TypedFeatureSetting<List<String>, Unit>>()

        every { settings.get(setting1) } returns listOf()
        every { settings.get(setting2) } returns listOf("path/a")

        val result = matcher.pathIdentifierMatchedCategorySettings(
            pathIdentifiers = listOf("path/a"),
            pathIdentifierSettings = listOf(setting1, setting2),
        )

        assertThat(result).containsExactly(setting2)
    }
}
