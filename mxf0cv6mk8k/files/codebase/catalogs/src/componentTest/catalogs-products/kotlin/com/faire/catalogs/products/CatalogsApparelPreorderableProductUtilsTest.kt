package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object CatalogsApparelPreorderableProductUtilsTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.APPAREL_COLLECTIONS)
internal class CatalogsApparelPreorderableProductUtilsTest {
    @MiskTestModule
    private val module = CatalogsApparelPreorderableProductUtilsTestModule

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var apparelPreorderableProductUtils: ApparelPreorderableProductUtils

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `classifies product with apparel taxonomy as apparel`() {
        setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Women's Activewear",
            pathIdentifier = "apparel|womens_apparel|activewear",
        )
        val productToken = productBuilderProvider.get()
            .setTaxonomyType("Women's Activewear")
            .build(brand)
            .token!!.toToken<PRODUCT>()

        assertThat(apparelPreorderableProductUtils.isApparelProduct(productToken)).isTrue()
    }

    @Test
    fun `does not classify product with non-apparel taxonomy as apparel`() {
        setUpCategoryTreeNodeAndTaxonomyType(
            taxonomyTypeName = "Bath Caddy",
            pathIdentifier = "home_living|bath|bath_accessories",
        )
        val productToken = productBuilderProvider.get()
            .setTaxonomyType("Bath Caddy")
            .build(brand)
            .token!!.toToken<PRODUCT>()

        assertThat(apparelPreorderableProductUtils.isApparelProduct(productToken)).isFalse()
    }

    private fun setUpCategoryTreeNodeAndTaxonomyType(
        taxonomyTypeName: String,
        pathIdentifier: String,
    ) {
        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = taxonomyTypeName,
            pathIdentifier = pathIdentifier,
        )
        val taxonomyTypeToken = categoryTestUtils.createTaxonomyTypeWithName(taxonomyTypeName)
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyTypeToken,
            treeNodeTokens = listOf(categoryTreeNode.token),
        )
    }
}
