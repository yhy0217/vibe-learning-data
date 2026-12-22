package com.faire.catalogs.bulk_products.column_definition_builders.post_activation

import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.CleanProductTypeValuesResolver
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TaxonomyType
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CleanProductTypeValuesResolverTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    @Test
    fun `returns all distinct trimmed clean names when filterTokens is null`() {
        val joggers = taxonomyType(name = "Joggers - Men's", cleanName = " Joggers - Men's ")
        val raincoat = taxonomyType(name = "Raincoat - Women's", cleanName = "Raincoat - Women's")

        assertThat(CleanProductTypeValuesResolver.resolve(taxonomyTypes = listOf(joggers, raincoat), filterTokens = null))
            .containsExactlyInAnyOrder("Joggers - Men's", "Raincoat - Women's")
    }

    @Test
    fun `treats an empty filterTokens set the same as no filter`() {
        val joggers = taxonomyType(name = "Joggers - Men's", cleanName = "Joggers - Men's")
        val raincoat = taxonomyType(name = "Raincoat - Women's", cleanName = "Raincoat - Women's")

        assertThat(CleanProductTypeValuesResolver.resolve(taxonomyTypes = listOf(joggers, raincoat), filterTokens = setOf()))
            .containsExactlyInAnyOrder("Joggers - Men's", "Raincoat - Women's")
    }

    @Test
    fun `restricts results to only the taxonomy types matching filterTokens`() {
        val joggers = taxonomyType(name = "Joggers - Men's", cleanName = "Joggers - Men's")
        val raincoat = taxonomyType(name = "Raincoat - Women's", cleanName = "Raincoat - Women's")

        assertThat(
            CleanProductTypeValuesResolver.resolve(
                taxonomyTypes = listOf(joggers, raincoat),
                filterTokens = setOf(joggers.token!!.toToken()),
            ),
        ).containsExactly("Joggers - Men's")
    }

    @Test
    fun `dedupes taxonomy types that share the same clean name`() {
        val bathroomMirror = taxonomyType(name = "Bathroom Mirror", cleanName = "Mirror")
        val makeupMirror = taxonomyType(name = "Makeup Mirror", cleanName = "Mirror")

        assertThat(CleanProductTypeValuesResolver.resolve(taxonomyTypes = listOf(bathroomMirror, makeupMirror), filterTokens = null))
            .containsExactly("Mirror")
    }

    @Test
    fun `excludes taxonomy types with no clean name`() {
        val withCleanName = taxonomyType(name = "Bird Bath", cleanName = "Bird Bath")
        val withoutCleanName = taxonomyType(name = "Garden Gnome", cleanName = null)

        assertThat(CleanProductTypeValuesResolver.resolve(taxonomyTypes = listOf(withCleanName, withoutCleanName), filterTokens = null))
            .containsExactly("Bird Bath")
    }

    private fun taxonomyType(name: String, cleanName: String?): TaxonomyType {
        return TaxonomyType(
            token = Token.generate<TAXONOMY_TYPE>().id,
            name = name,
            cleanName = cleanName,
        )
    }
}
