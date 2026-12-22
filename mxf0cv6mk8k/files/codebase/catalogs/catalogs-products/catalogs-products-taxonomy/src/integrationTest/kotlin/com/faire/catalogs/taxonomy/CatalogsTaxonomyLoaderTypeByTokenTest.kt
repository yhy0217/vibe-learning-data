package com.faire.catalogs.taxonomy

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TAXONOMY_TYPE_NAME = "Garden Gnome"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogsTaxonomyLoaderTypeByTokenTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyLoader: BaseTaxonomyLoader

    @Test
    fun `returns the replicated taxonomy type for its token`() {
        val token = serviceEventFixture.createTaxonomyType(name = TAXONOMY_TYPE_NAME).token

        val taxonomyType = taxonomyLoader.getTaxonomyTypeByTokenOrNull(token)

        with(taxonomyType!!) {
            assertThat(this.token).isEqualTo(token.id)
            assertThat(name).isEqualTo(TAXONOMY_TYPE_NAME)
        }
    }

    @Test
    fun `returns null for an unknown token`() {
        assertThat(taxonomyLoader.getTaxonomyTypeByTokenOrNull(Token.generate<TAXONOMY_TYPE>())).isNull()
    }

    @Test
    fun `returns null for a deleted taxonomy type`() {
        val token = serviceEventFixture.createTaxonomyType(name = TAXONOMY_TYPE_NAME, deleted = true).token

        assertThat(taxonomyLoader.getTaxonomyTypeByTokenOrNull(token)).isNull()
    }
}
