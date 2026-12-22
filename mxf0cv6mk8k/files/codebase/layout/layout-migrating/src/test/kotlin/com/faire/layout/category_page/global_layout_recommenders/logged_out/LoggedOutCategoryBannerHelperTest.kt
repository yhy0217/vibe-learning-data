package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSetting
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.settings.FakeSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val C1_PATH_IDENTIFIER = "home_living"
private const val C2_PATH_IDENTIFIER = "home_living|bedding"
private const val C3_PATH_IDENTIFIER = "home_living|bedding|blankets_duvets"
private const val C4_PATH_IDENTIFIER = "home_living|bedding|blankets_duvets|throw_blankets"
private const val NEW_PRODUCTS_C2_PATH_IDENTIFIER = "home_living|new_products"
private const val NEW_PRODUCTS_C3_PATH_IDENTIFIER = "home_living|bedding|new_products"
private const val APPAREL_C2_PATH_IDENTIFIER = "apparel|mens_apparel_2"
private const val APPAREL_C3_PATH_IDENTIFIER = "apparel|mens_apparel_2|shorts"
private const val APPAREL_C4_PATH_IDENTIFIER = "apparel|mens_apparel_2|shorts|cargo_shorts"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutCategoryBannerHelperTest {
    private val settings = FakeSettings.create(definitions = setOf(LayoutSetting))
    private val helper = LoggedOutCategoryBannerHelper(settings)
    private val categoryTree = buildCategoryTree()

    @BeforeEach
    fun setUp() {
        settings.reset()
    }

    @Test
    fun `isGeneralC2Page is true for general C2 and special-node C2`() {
        assertThat(helper.isGeneralC2Page(C2_PATH_IDENTIFIER, categoryTree)).isTrue()
        assertThat(helper.isGeneralC2Page(NEW_PRODUCTS_C2_PATH_IDENTIFIER, categoryTree)).isTrue()
    }

    @Test
    fun `isGeneralC2Page is false for C1 C3 and apparel`() {
        assertThat(helper.isGeneralC2Page(C1_PATH_IDENTIFIER, categoryTree)).isFalse()
        assertThat(helper.isGeneralC2Page(C3_PATH_IDENTIFIER, categoryTree)).isFalse()
        assertThat(helper.isGeneralC2Page(APPAREL_C2_PATH_IDENTIFIER, categoryTree)).isFalse()
    }

    @Test
    fun `isGeneralC3Page is true for general C3`() {
        assertThat(
            helper.isGeneralC3Page(
                pathIdentifier = C3_PATH_IDENTIFIER,
                productType = null,
                categoryTree = categoryTree,
            ),
        ).isTrue()
    }

    @Test
    fun `isGeneralC3Page is false for product type pages special nodes and C4`() {
        assertThat(
            helper.isGeneralC3Page(
                pathIdentifier = C3_PATH_IDENTIFIER,
                productType = "blanket",
                categoryTree = categoryTree,
            ),
        ).isFalse()
        assertThat(
            helper.isGeneralC3Page(
                pathIdentifier = NEW_PRODUCTS_C3_PATH_IDENTIFIER,
                productType = null,
                categoryTree = categoryTree,
            ),
        ).isFalse()
        assertThat(
            helper.isGeneralC3Page(
                pathIdentifier = C4_PATH_IDENTIFIER,
                productType = null,
                categoryTree = categoryTree,
            ),
        ).isFalse()
        assertThat(
            helper.isGeneralC3Page(
                pathIdentifier = APPAREL_C3_PATH_IDENTIFIER,
                productType = null,
                categoryTree = categoryTree,
            ),
        ).isFalse()
    }

    @Test
    fun `isGeneralC2OrC3Page is true for C2 and C3 and false for C3 product type`() {
        val c2Request = CategoryPageLayoutRequest(pathIdentifier = C2_PATH_IDENTIFIER)
        val c3Request = CategoryPageLayoutRequest(pathIdentifier = C3_PATH_IDENTIFIER)
        val productTypeRequest = CategoryPageLayoutRequest(
            pathIdentifier = C3_PATH_IDENTIFIER,
            productType = "blanket",
        )

        assertThat(helper.isGeneralC2OrC3Page(compilerContext(c2Request), c2Request)).isTrue()
        assertThat(helper.isGeneralC2OrC3Page(compilerContext(c3Request), c3Request)).isTrue()
        assertThat(helper.isGeneralC2OrC3Page(compilerContext(productTypeRequest), productTypeRequest)).isFalse()
    }

    @Test
    fun `isGeneralC2OrC3Page is false for C3 when hero setting is off`() {
        settings.writeSingleValue(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005, false)
        val c2Request = CategoryPageLayoutRequest(pathIdentifier = C2_PATH_IDENTIFIER)
        val c3Request = CategoryPageLayoutRequest(pathIdentifier = C3_PATH_IDENTIFIER)

        assertThat(helper.isGeneralC2OrC3Page(compilerContext(c2Request), c2Request)).isTrue()
        assertThat(helper.isGeneralC2OrC3Page(compilerContext(c3Request), c3Request)).isFalse()
        assertThat(helper.isGeneralC3HeroPage(compilerContext(c3Request), c3Request)).isFalse()
    }

    @Test
    fun `isGeneralC3HeroPage does not record assignment`() {
        writeC3HeroExperiment()
        val c3Request = CategoryPageLayoutRequest(pathIdentifier = C3_PATH_IDENTIFIER)

        helper.isGeneralC3HeroPage(compilerContext(c3Request), c3Request)
        helper.isGeneralC2OrC3Page(compilerContext(c3Request), c3Request)

        settings.assertNoAssignments(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005)
    }

    @Test
    fun `isGeneralC3HeroPageAndRecordAssignment records assignment`() {
        writeC3HeroExperiment()
        val c3Request = CategoryPageLayoutRequest(pathIdentifier = C3_PATH_IDENTIFIER)

        helper.isGeneralC3HeroPageAndRecordAssignment(compilerContext(c3Request), c3Request)

        settings.assertAssignments(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005, FakeLoggedOutSessionData)
    }

    @Test
    fun `isProductTypePage is true only for C3 with product type`() {
        assertThat(
            helper.isProductTypePage(
                pathIdentifier = C3_PATH_IDENTIFIER,
                productType = "blanket",
                categoryTree = categoryTree,
            ),
        ).isTrue()
        assertThat(
            helper.isProductTypePage(
                pathIdentifier = C3_PATH_IDENTIFIER,
                productType = null,
                categoryTree = categoryTree,
            ),
        ).isFalse()
        assertThat(
            helper.isProductTypePage(
                pathIdentifier = C2_PATH_IDENTIFIER,
                productType = "blanket",
                categoryTree = categoryTree,
            ),
        ).isFalse()
        assertThat(
            helper.isProductTypePage(
                pathIdentifier = C1_PATH_IDENTIFIER,
                productType = "blanket",
                categoryTree = categoryTree,
            ),
        ).isFalse()
        assertThat(
            helper.isProductTypePage(
                pathIdentifier = NEW_PRODUCTS_C3_PATH_IDENTIFIER,
                productType = "blanket",
                categoryTree = categoryTree,
            ),
        ).isFalse()
        assertThat(
            helper.isProductTypePage(
                pathIdentifier = C4_PATH_IDENTIFIER,
                productType = "blanket",
                categoryTree = categoryTree,
            ),
        ).isFalse()
        assertThat(
            helper.isProductTypePage(
                pathIdentifier = APPAREL_C3_PATH_IDENTIFIER,
                productType = "shorts",
                categoryTree = categoryTree,
            ),
        ).isFalse()
    }

    @Test
    fun `isC4HeroProductGridEnabledAndRecordAssignment records assignment`() {
        writeC4HeroExperiment()
        val productTypeRequest = CategoryPageLayoutRequest(
            pathIdentifier = C3_PATH_IDENTIFIER,
            productType = "blanket",
        )

        assertThat(
            helper.isC4HeroProductGridEnabledAndRecordAssignment(compilerContext(productTypeRequest)),
        ).isTrue()
        settings.assertAssignments(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023, FakeLoggedOutSessionData)
        settings.assertNoAssignments(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005)
    }

    @Test
    fun `isC4HeroProductGridEnabledAndRecordAssignment records control and returns false when off`() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ZERO_PERCENT
            }
        }
        val productTypeRequest = CategoryPageLayoutRequest(
            pathIdentifier = C3_PATH_IDENTIFIER,
            productType = "blanket",
        )

        assertThat(
            helper.isC4HeroProductGridEnabledAndRecordAssignment(compilerContext(productTypeRequest)),
        ).isFalse()
        settings.assertAssignments(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023, FakeLoggedOutSessionData)
    }

    @Test
    fun `findC4Category returns C4 nodes only under logged-out category page C1s`() {
        assertThat(helper.findC4Category(C4_PATH_IDENTIFIER, categoryTree)?.pathIdentifier)
            .isEqualTo(C4_PATH_IDENTIFIER)
        assertThat(helper.findC4Category(C3_PATH_IDENTIFIER, categoryTree)).isNull()
        assertThat(helper.findC4Category(APPAREL_C4_PATH_IDENTIFIER, categoryTree)).isNull()
    }

    @Test
    fun `C2 page does not record C3 hero assignment`() {
        writeC3HeroExperiment()
        val c2Request = CategoryPageLayoutRequest(pathIdentifier = C2_PATH_IDENTIFIER)

        helper.isGeneralC2OrC3Page(compilerContext(c2Request), c2Request)
        helper.isGeneralC3HeroPageAndRecordAssignment(compilerContext(c2Request), c2Request)

        settings.assertNoAssignments(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005)
    }

    private fun writeC3HeroExperiment() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
            }
        }
    }

    private fun writeC4HeroExperiment() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }
    }

    private fun compilerContext(request: CategoryPageLayoutRequest): TestLayoutCompilerContext {
        return TestLayoutCompilerContext(
            categoryTree = categoryTree,
            request = request,
        )
    }

    private fun buildCategoryTree(): CategoryTree {
        val throwBlankets = Category(
            name = "Throw Blankets",
            urlId = "Throw Blankets",
            pathIdentifier = C4_PATH_IDENTIFIER,
            treeLevel = 4,
            isProductBased = true,
        )
        val blankets = Category(
            name = "Blankets & Duvets",
            urlId = "Blankets & Duvets",
            pathIdentifier = C3_PATH_IDENTIFIER,
            treeLevel = 3,
            isProductBased = true,
            nodeDataType = Category.NodeDataType.CATEGORY,
            subCategories = listOf(throwBlankets),
        )
        val newProducts = Category(
            name = "New Products",
            urlId = "New Products",
            pathIdentifier = NEW_PRODUCTS_C3_PATH_IDENTIFIER,
            treeLevel = 3,
            isProductBased = true,
        )
        val cargoShorts = Category(
            name = "Cargo Shorts",
            urlId = "Cargo Shorts",
            pathIdentifier = APPAREL_C4_PATH_IDENTIFIER,
            treeLevel = 4,
            isProductBased = true,
        )
        val shorts = Category(
            name = "Shorts",
            urlId = "Shorts",
            pathIdentifier = APPAREL_C3_PATH_IDENTIFIER,
            treeLevel = 3,
            isProductBased = true,
            subCategories = listOf(cargoShorts),
        )
        val mensApparel = Category(
            name = "Men's Apparel",
            urlId = "Men's Apparel",
            pathIdentifier = APPAREL_C2_PATH_IDENTIFIER,
            treeLevel = 2,
            isProductBased = true,
            subCategories = listOf(shorts),
        )
        val newProductsC2 = Category(
            name = "New Products",
            urlId = "New Products",
            pathIdentifier = NEW_PRODUCTS_C2_PATH_IDENTIFIER,
            treeLevel = 2,
            isProductBased = true,
        )
        val bedding = Category(
            name = "Bedding",
            urlId = "Bedding",
            pathIdentifier = C2_PATH_IDENTIFIER,
            treeLevel = 2,
            isProductBased = true,
            subCategories = listOf(blankets, newProducts),
        )
        val homeLiving = Category(
            name = "Home & Living",
            urlId = "Home & Living",
            pathIdentifier = C1_PATH_IDENTIFIER,
            treeLevel = 1,
            isProductBased = true,
            subCategories = listOf(bedding, newProductsC2),
        )
        val apparel = Category(
            name = "Apparel",
            urlId = "Apparel",
            pathIdentifier = "apparel",
            treeLevel = 1,
            isProductBased = true,
            subCategories = listOf(mensApparel),
        )
        return CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = listOf(homeLiving, apparel),
            personalizedCategoriesProvider = { listOf() },
            name = "test",
        )
    }

    private class TestLayoutCompilerContext(
        override val categoryTree: CategoryTree,
        request: CategoryPageLayoutRequest,
    ) : UnimplementedLayoutCompilerContext() {
        override val navigationTree: CategoryTree = categoryTree
        override val localeKey: LocaleKey = LocaleKey.ENGLISH
        override val sessionData: SessionData = FakeLoggedOutSessionData

        init {
            setRequest(request)
        }
    }
}
