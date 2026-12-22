package com.faire.layout.product_page

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.DateTimes.PACIFIC_TIMEZONE
import com.faire.core.time.TestClock
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.TestSetupHelper
import com.faire.product.CountType
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.proto.data.Brand.PrimaryCategory.APPAREL
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.proto.data.CategoryTreeType
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.UserGroup
import jakarta.inject.Inject
import org.joda.time.DateTime
import java.util.concurrent.TimeUnit.MINUTES

/**
 * Seeds an apparel brand with one in-stock product and a 16-product Spring/Summer ’22 preorder season —
 * the fixture both PDP evergreen-preorder surfaces need: the carousel renders on [Seeded.atsProduct],
 * the grid on any of [Seeded.preorderProducts].
 *
 * Shared by [ProductPagePreorderRecommenderTest] and [ProductPagePreorderMigrationParityTest] so the two
 * read the same season and ranking.
 */
internal class ProductPagePreorderFixture @Inject constructor(
    private val testSetupHelper: TestSetupHelper,
    private val clock: TestClock,
) {
    data class Seeded(
        val brand: BrandEvent,
        val atsProduct: ProductEvent,
        val preorderProducts: List<ProductEvent>,
    )

    fun seed(): Seeded {
        clock.setNow(DateTime(2021, 11, 16, 16, 0, PACIFIC_TIMEZONE))
        seedApparelTaxonomy()

        val brand = testSetupHelper.createBrand(
            name = BRAND_NAME,
            primaryCategory = APPAREL,
        )
        testSetupHelper.setBrandAudience(brand.token, isApparel = true)
        val atsProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val verticalImages = listOf(
            Image(url = "$FASTLY_CDN_BASE_URL/tall_image", type = HERO, width = 400L, height = 500L),
        )
        val preorderProducts = (1..NUM_PREORDER_PRODUCTS).map { i ->
            clock.advance(1, MINUTES)
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                name = "Product $i",
                taxonomyType = "Jeans",
                images = verticalImages,
                preorderable = true,
                expectedShipDate = DateTime(2021, 12, 29, i, 0).plusDays(i),
                expectedShipWindowDays = i + 5,
            )
        }

        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.APPAREL_PREORDER_COUNT,
            identifier = null,
            categoryTreeType = CategoryTreeType.CONTROL,
            categoryTreeUserGroup = UserGroup.ALL_USERS,
            totalCount = NUM_PREORDER_PRODUCTS.toLong(),
        )

        return Seeded(brand = brand, atsProduct = atsProduct, preorderProducts = preorderProducts)
    }

    private fun seedApparelTaxonomy() {
        val jeansTaxonomyType = testSetupHelper.createTaxonomyType(name = "Jeans")
        val womenCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women",
            englishDisplayName = "Women",
            treeLevel = 1,
        )
        testSetupHelper.createCategoryTreeNodeMetadata(
            categoryTreeNodeToken = womenCategory.token,
            categoryGroup = CategoryGroup.APPAREL,
            isAlcoholCategory = false,
        )
        val apparelCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women|apparel",
            englishDisplayName = "Apparel",
            parentNodeToken = womenCategory.token,
            treeLevel = 2,
        )
        val jeansCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women|apparel|jeans",
            englishDisplayName = "Jeans",
            parentNodeToken = apparelCategory.token,
            treeLevel = 3,
        )
        testSetupHelper.serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = jeansTaxonomyType.token,
            treeNodeTokens = listOf(jeansCategory.token),
        )
    }

    companion object {
        const val BRAND_NAME = "Slow Blink Pets"
        const val SEASON_NAME = "Spring/Summer ’22"
        const val NUM_PREORDER_PRODUCTS = 16
    }
}
