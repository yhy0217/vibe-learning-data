package com.faire.brand

import com.faire.brands.BrandEvent
import com.faire.category.CategoryPathIdentifierSettings.APPAREL_PRODUCTS_PATH_IDENTIFIERS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.localization.LocaleKey
import com.faire.product.CountType
import com.faire.proto.data.Brand
import com.faire.proto.data.CategoryTreeType.CONTROL
import com.faire.proto.data.SeasonYear
import com.faire.proto.data.UserGroup
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// Some logic copied from RealBrandProductCountServiceTest to test getBrandTokensWithApparelPreorders
// TODO: copy the rest when implementation of other functions in LayoutBrandProductCountService is completed

@TagProductArea(ProductArea.PREORDERS)
@MiskTest(startService = true)
internal class LayoutBrandProductCountServiceTest {
    @MiskTestModule
    val module: Module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var layoutBrandProductCountService: LayoutBrandProductCountService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandToken: Token<BRAND>
    private lateinit var otherBrandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        clock.setNow(DateTime(2021, 1, 1, 0, 0))
        settingsMutator.writeSingleValue(
            setting = APPAREL_PRODUCTS_PATH_IDENTIFIERS,
            value = APPAREL_PRODUCTS_PATH_IDENTIFIERS.metadata.defaultValue +
                "men|apparel|shorts" +
                "women|apparel|outerwear" +
                "apparel" +
                "apparel|mens_apparel" +
                "apparel|mens_apparel|shorts" +
                "apparel|mens_apparel|unknown" +
                "apparel|womens_apparel" +
                "apparel|womens_apparel|outerwear",
        )

        val brandEvent = testSetupHelper.createBrand(
            primaryCategory = Brand.PrimaryCategory.FOOTWEAR,
        )
        createValidPreorderableProducts(brandEvent)
        brandToken = brandEvent.token

        val otherBrandEvent = testSetupHelper.createBrand(
            primaryCategory = Brand.PrimaryCategory.FOOTWEAR,
        )
        createValidPreorderableProducts(otherBrandEvent)
        otherBrandToken = otherBrandEvent.token
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `correct brand with correct product is included in getApparelBrandTokensWithApparelPreorders`() {
        val actualValue = layoutBrandProductCountService.getBrandTokensWithApparelPreorders(
            countType = CountType.APPAREL_PREORDER_COUNT,
            totalCountGreaterThan = 0L,
        )
        assertThat(actualValue).containsExactlyInAnyOrder(brandToken, otherBrandToken)
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `get correct preorder count for brand when a counted C3 category gains a C4 child`() {
        val apparelC1 = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "apparel",
            englishDisplayName = "Apparel",
            treeLevel = 1,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
        val mensApparelC2 = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "apparel|mens_apparel",
            englishDisplayName = "Men's Apparel",
            parentNodeToken = apparelC1.token,
            treeLevel = 2,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
        val shortsC3 = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "apparel|mens_apparel|shorts",
            englishDisplayName = "Shorts",
            parentNodeToken = mensApparelC2.token,
            treeLevel = 3,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "apparel|mens_apparel|shorts|deep_c4",
            englishDisplayName = "Deep C4 Category",
            parentNodeToken = shortsC3.token,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
            treeLevel = 4,
        )

        val deepCategoryBrandEvent = testSetupHelper.createBrand(primaryCategory = Brand.PrimaryCategory.FOOTWEAR)

        // "apparel|mens_apparel|shorts" already has 2 preorderable products counted directly on it; its new
        // C4 child only has 1. The C3's own count must still be read, even though "shorts" is no longer a
        // structural leaf.
        testSetupHelper.createBrandProductCount(
            brandToken = deepCategoryBrandEvent.token,
            countType = CountType.SEASON_PREORDERABLE_ALL,
            identifier = "summer_2021|apparel|mens_apparel|shorts",
            categoryTreeType = CONTROL,
            categoryTreeUserGroup = UserGroup.ALL_USERS,
            totalCount = 2L,
        )
        testSetupHelper.createBrandProductCount(
            brandToken = deepCategoryBrandEvent.token,
            countType = CountType.SEASON_PREORDERABLE_ALL,
            identifier = "summer_2021|apparel|mens_apparel|shorts|deep_c4",
            categoryTreeType = CONTROL,
            categoryTreeUserGroup = UserGroup.ALL_USERS,
            totalCount = 1L,
        )

        val actualValue = layoutBrandProductCountService.getBrandProductCountForApparelPreorderSeasonYear(
            brandToken = deepCategoryBrandEvent.token,
            seasonYear = SeasonYear(identifier = "summer_2021"),
        )
        assertThat(actualValue).isEqualTo(2L)
    }

    private fun createValidPreorderableProducts(brandEvent: BrandEvent) {
        // Create products with automatic brand product count generation
        testSetupHelper.createProductForBrand(
            brandToken = brandEvent.token,
            preorderable = true,
            expectedShipDate = DateTime(2021, 6, 1, 0, 0, 0, 0), // Summer 2021
            taxonomyType = "Joggers - Men's", // Men Apparel
            categories = listOf("men|apparel|shorts", "apparel|mens_apparel|shorts"),
        )

        testSetupHelper.createProductForBrand(
            brandToken = brandEvent.token,
            preorderable = true,
            expectedShipDate = DateTime(2021, 6, 1, 0, 0, 0, 0), // Summer 2021
            taxonomyType = "Bomber Jacket - Women's", // Women Apparel
            categories = listOf("women|apparel|outerwear", "apparel|womens_apparel|outerwear"),
        )

        // add product count for the 2 products above
        testSetupHelper.createBrandProductCount(
            brandToken = brandEvent.token,
            countType = CountType.APPAREL_PREORDER_COUNT,
            identifier = null,
            categoryTreeType = CONTROL,
            categoryTreeUserGroup = UserGroup.ALL_USERS,
            totalCount = 2L,
        )
    }
}
