package com.faire.catalogs.taxonomy

import com.faire.catalogs.TestCatalogsAppModule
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogsTaxonomyLoaderAllTypesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyLoader: BaseTaxonomyLoader

    @Test
    fun `loads every live taxonomy type`() {
        val liveToken = serviceEventFixture.createTaxonomyType(name = "Garden Gnome").token
        val deletedToken = serviceEventFixture.createTaxonomyType(name = "Lawn Flamingo", deleted = true).token

        val tokens = taxonomyLoader.getAllTypes().map { it.token }

        assertThat(tokens).contains(liveToken.id)
        assertThat(tokens).doesNotContain(deletedToken.id)
    }
}
