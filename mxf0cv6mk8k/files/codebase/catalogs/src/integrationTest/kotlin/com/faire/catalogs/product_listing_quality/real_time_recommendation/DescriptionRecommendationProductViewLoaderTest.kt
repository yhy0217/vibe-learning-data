package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.brand.upsertBrandLocalizedData
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeBrand
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationProductViewLoader
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.ProductFetchResult
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.categories.CategoryTreeNodeEvent
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.CategoryC4State
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.setCategoryC4State
import com.faire.taxonomy.toTaxonomyType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TAXONOMY_TYPE_NAME = "Test Type"
private const val TAXONOMY_LEAF_CATEGORY_NAME = "Leaf Category"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DescriptionRecommendationProductViewLoaderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var loader: DescriptionRecommendationProductViewLoader

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `returns Found with product view when all required data is available`() {
        val brand = buildBrandWithDescription()
        val taxonomyType = createTaxonomyTypeWithLeafCategory(typeName = TAXONOMY_TYPE_NAME, leafCategoryName = TAXONOMY_LEAF_CATEGORY_NAME)
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isInstanceOf(ProductFetchResult.Found::class.java)
        with((result as ProductFetchResult.Found).productView) {
            assertThat(brand.token).isEqualTo(brand.token)
            assertThat(taxonomyType.token).isEqualTo(taxonomyType.token)
            assertThat(taxonomyTypeName).isEqualTo(TAXONOMY_TYPE_NAME)
            assertThat(categoryInfo.categories.names).containsExactly("Root", "Mid", TAXONOMY_LEAF_CATEGORY_NAME)
            assertThat(token.id).isEqualTo(product.token)
            assertThat(hasExistingDescriptionRecommendation).isFalse()
        }
    }

    @Test
    fun `returns MissingTaxonomyType when product has no taxonomy type`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .publishWithoutDefaultTaxonomyType()
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isEqualTo(ProductFetchResult.MissingTaxonomyType)
    }

    @Test
    fun `returns MissingInformation when brand description is blank`() {
        val brand = brandBuilderProvider.get().build()
        val taxonomyType = createTaxonomyTypeWithLeafCategory(typeName = TAXONOMY_TYPE_NAME, leafCategoryName = TAXONOMY_LEAF_CATEGORY_NAME)
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isEqualTo(ProductFetchResult.MissingInformation)
    }

    @Test
    fun `resolves the full category path when the taxonomy type hangs off a C4 leaf`() {
        val brand = buildBrandWithDescription()
        val chain = createCategoryTreeNodeChain(
            CategoryLevel("home_living_c4", "Home & Living"),
            CategoryLevel("bath", "Bath"),
            CategoryLevel("towels", "Towels"),
            CategoryLevel("turkish_cotton_towels", "Turkish Cotton Towels"),
        )
        val taxonomyType = createTaxonomyTypeLinkedTo("Turkish Cotton Towel", chain)
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isInstanceOf(ProductFetchResult.Found::class.java)
        with((result as ProductFetchResult.Found).productView.categoryInfo) {
            assertThat(categories.names)
                .containsExactly("Home & Living", "Bath", "Towels", "Turkish Cotton Towels")
            assertThat(taxonomyPathIdentifier)
                .isEqualTo("home_living_c4|bath|towels|turkish_cotton_towels")
        }
    }

    @Test
    fun `stops at C3 when C4 nodes are not cleared for use`() {
        settingsMutator.setCategoryC4State(CategoryC4State.FULLY_DISABLED)

        val brand = buildBrandWithDescription()
        val chain = createCategoryTreeNodeChain(
            CategoryLevel("home_living_gated", "Home & Living"),
            CategoryLevel("bath", "Bath"),
            CategoryLevel("towels", "Towels"),
            CategoryLevel("turkish_cotton_towels", "Turkish Cotton Towels"),
        )
        val taxonomyType = createTaxonomyTypeLinkedTo("Turkish Cotton Towel", chain)
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isInstanceOf(ProductFetchResult.Found::class.java)
        with((result as ProductFetchResult.Found).productView.categoryInfo) {
            assertThat(categories.names).containsExactly("Home & Living", "Bath", "Towels")
            assertThat(taxonomyPathIdentifier).isEqualTo("home_living_gated|bath|towels")
        }
    }

    @Test
    fun `brand context stops at C3 when C4 nodes are not cleared for use`() {
        settingsMutator.setCategoryC4State(CategoryC4State.FULLY_DISABLED)

        val brand = buildBrandWithDescription()
        val chain = createCategoryTreeNodeChain(
            CategoryLevel("home_living_brand_gated", "Home & Living"),
            CategoryLevel("bath", "Bath"),
            CategoryLevel("towels", "Towels"),
            CategoryLevel("turkish_cotton_towels", "Turkish Cotton Towels"),
        )
        assignBrandToCategory(brand, chain[1], estimatedProductCount = 60L)
        assignBrandToCategory(brand, chain[2], estimatedProductCount = 35L)
        assignBrandToCategory(brand, chain[3], estimatedProductCount = 30L)

        val taxonomyType = createTaxonomyTypeWithLeafCategory(
            typeName = TAXONOMY_TYPE_NAME,
            leafCategoryName = TAXONOMY_LEAF_CATEGORY_NAME,
        )
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isInstanceOf(ProductFetchResult.Found::class.java)
        assertThat((result as ProductFetchResult.Found).productView.brand.categories.names)
            .containsExactly("Home & Living", "Bath", "Towels")
    }

    @Test
    fun `resolves each taxonomy type at its own depth in a mixed depth tree`() {
        val brand = buildBrandWithDescription()
        val chain = createCategoryTreeNodeChain(
            CategoryLevel("home_living_mixed", "Home & Living"),
            CategoryLevel("bath", "Bath"),
            CategoryLevel("towels", "Towels"),
            CategoryLevel("turkish_cotton_towels", "Turkish Cotton Towels"),
        )
        val bathMats = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "home_living_mixed|bath|bath_mats",
            englishDisplayName = "Bath Mats",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            parentNodeToken = chain[1].token,
        )

        val deepType = createTaxonomyTypeLinkedTo("Turkish Cotton Towel", chain)
        val shallowType = createTaxonomyTypeLinkedTo("Bath Mat", listOf(chain[0], chain[1], bathMats))

        val deepProduct = productBuilderProvider.get()
            .setTaxonomyType(deepType.toTaxonomyType())
            .build(brand)
        val shallowProduct = productBuilderProvider.get()
            .setTaxonomyType(shallowType.toTaxonomyType())
            .build(brand)

        val deepResult = loader.load(deepProduct.token!!.toToken())
        val shallowResult = loader.load(shallowProduct.token!!.toToken())

        assertThat((deepResult as ProductFetchResult.Found).productView.categoryInfo.categories.names)
            .containsExactly("Home & Living", "Bath", "Towels", "Turkish Cotton Towels")
        assertThat((shallowResult as ProductFetchResult.Found).productView.categoryInfo.categories.names)
            .containsExactly("Home & Living", "Bath", "Bath Mats")
    }

    @Test
    fun `returns MissingInformation when the taxonomy type resolves above C3`() {
        val brand = buildBrandWithDescription()
        val chain = createCategoryTreeNodeChain(
            CategoryLevel("home_living_shallow", "Home & Living"),
            CategoryLevel("bath", "Bath"),
        )
        val taxonomyType = createTaxonomyTypeLinkedTo("Shallow Type", chain)
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isEqualTo(ProductFetchResult.MissingInformation)
    }

    @Test
    fun `brand context narrows within the busiest C2 rather than taking the busiest C3 outright`() {
        val brand = buildBrandWithDescription()
        val bathChain = createCategoryTreeNodeChain(
            CategoryLevel("home_living_brand", "Home & Living"),
            CategoryLevel("bath", "Bath"),
            CategoryLevel("towels", "Towels"),
        )
        val bathMats = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "home_living_brand|bath|bath_mats",
            englishDisplayName = "Bath Mats",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            parentNodeToken = bathChain[1].token,
        )
        val kitchen = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "home_living_brand|kitchen",
            englishDisplayName = "Kitchen",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            parentNodeToken = bathChain.first().token,
        )
        val mugs = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "home_living_brand|kitchen|mugs",
            englishDisplayName = "Mugs",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            parentNodeToken = kitchen.token,
        )

        // Bath outsells Kitchen 60 to 40, but its count splits across Towels and Bath Mats, leaving Mugs the
        // busiest C3 outright.
        assignBrandToCategory(brand, bathChain[1], estimatedProductCount = 60L)
        assignBrandToCategory(brand, bathChain[2], estimatedProductCount = 35L)
        assignBrandToCategory(brand, bathMats, estimatedProductCount = 25L)
        assignBrandToCategory(brand, kitchen, estimatedProductCount = 40L)
        assignBrandToCategory(brand, mugs, estimatedProductCount = 40L)

        val taxonomyType = createTaxonomyTypeWithLeafCategory(
            typeName = TAXONOMY_TYPE_NAME,
            leafCategoryName = TAXONOMY_LEAF_CATEGORY_NAME,
        )
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isInstanceOf(ProductFetchResult.Found::class.java)
        assertThat((result as ProductFetchResult.Found).productView.brand.categories.names)
            .containsExactly("Home & Living", "Bath", "Towels")
    }

    @Test
    fun `brand context follows the busiest branch past C3 when the brand sells that deep`() {
        val brand = buildBrandWithDescription()
        val chain = createCategoryTreeNodeChain(
            CategoryLevel("home_living_brand_deep", "Home & Living"),
            CategoryLevel("bath", "Bath"),
            CategoryLevel("towels", "Towels"),
            CategoryLevel("turkish_cotton_towels", "Turkish Cotton Towels"),
        )
        assignBrandToCategory(brand, chain[1], estimatedProductCount = 60L)
        assignBrandToCategory(brand, chain[2], estimatedProductCount = 35L)
        assignBrandToCategory(brand, chain[3], estimatedProductCount = 30L)

        val taxonomyType = createTaxonomyTypeWithLeafCategory(
            typeName = TAXONOMY_TYPE_NAME,
            leafCategoryName = TAXONOMY_LEAF_CATEGORY_NAME,
        )
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isInstanceOf(ProductFetchResult.Found::class.java)
        assertThat((result as ProductFetchResult.Found).productView.brand.categories.names)
            .containsExactly("Home & Living", "Bath", "Towels", "Turkish Cotton Towels")
    }

    @Test
    fun `brand context falls back to the product category when the brand has no C3 assignment`() {
        val brand = buildBrandWithDescription()
        val chain = createCategoryTreeNodeChain(
            CategoryLevel("home_living_no_c3", "Home & Living"),
            CategoryLevel("bath", "Bath"),
        )
        assignBrandToCategory(brand, chain[1], estimatedProductCount = 60L)

        val taxonomyType = createTaxonomyTypeWithLeafCategory(
            typeName = TAXONOMY_TYPE_NAME,
            leafCategoryName = TAXONOMY_LEAF_CATEGORY_NAME,
        )
        val product = productBuilderProvider.get()
            .setTaxonomyType(taxonomyType.toTaxonomyType())
            .build(brand)

        val result = loader.load(product.token!!.toToken())

        assertThat(result).isInstanceOf(ProductFetchResult.Found::class.java)
        val productView = (result as ProductFetchResult.Found).productView
        assertThat(productView.brand.categories.names).isEqualTo(productView.categoryInfo.categories.names)
    }

    private fun assignBrandToCategory(
        brand: BrandEvent,
        categoryTreeNode: CategoryTreeNodeEvent,
        estimatedProductCount: Long,
    ) {
        transactor.callPrimary { session ->
            session.save(
                DbCatalogCategoryTreeNodeBrand.create(brand.token, categoryTreeNode.token, estimatedProductCount),
            )
        }
    }

    private fun buildBrandWithDescription(): BrandEvent {
        val brand = brandBuilderProvider.get().build()
        serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            description = "A test brand that sells home goods.",
        )
        return brand
    }

    private fun createTaxonomyTypeWithLeafCategory(typeName: String, leafCategoryName: String): TaxonomyTypeEvent {
        val chain = createCategoryTreeNodeChain(
            CategoryLevel("root_${leafCategoryName.toPathSegment()}", "Root"),
            CategoryLevel("mid", "Mid"),
            CategoryLevel(leafCategoryName.toPathSegment(), leafCategoryName),
        )
        return createTaxonomyTypeLinkedTo(typeName, chain)
    }

    /**
     * Links [typeName] to [categoryTreeNodes], which should be a leaf and its ancestors: linking a taxonomy type to
     * a leaf propagates it up the chain, so every level is linked in production.
     */
    private fun createTaxonomyTypeLinkedTo(
        typeName: String,
        categoryTreeNodes: List<CategoryTreeNodeEvent>,
    ): TaxonomyTypeEvent {
        val taxonomyType = serviceEventFixture.createTaxonomyType(name = typeName)
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType.token,
            treeNodeTokens = categoryTreeNodes.map { it.token },
        )
        return taxonomyType
    }

    private data class CategoryLevel(val pathSegment: String, val displayName: String)

    /** Creates a chain of linked category tree nodes, one per [CategoryLevel], root first. */
    private fun createCategoryTreeNodeChain(vararg levels: CategoryLevel): List<CategoryTreeNodeEvent> {
        val nodes = mutableListOf<CategoryTreeNodeEvent>()
        for (level in levels) {
            val pathIdentifier = nodes.lastOrNull()
                ?.let { "${it.pathIdentifier}|${level.pathSegment}" }
                ?: level.pathSegment
            nodes += serviceEventFixture.createCategoryTreeNode(
                pathIdentifier = pathIdentifier,
                englishDisplayName = level.displayName,
                token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
                parentNodeToken = nodes.lastOrNull()?.token,
            )
        }
        return nodes
    }
}

private fun String.toPathSegment(): String = lowercase().replace(' ', '_')
