package com.faire.seo

import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.seo.settings.ProductTypeLinkingSetting.MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val C3_PATH_IDENTIFIER = "food_drink|baking|cake_mixes"
private const val CUPCAKE_MIX_GROUP_NAME = "Cupcake mix"
private const val BELOW_THRESHOLD_PRODUCT_COUNT = 10L
private const val ABOVE_THRESHOLD_PRODUCT_COUNT = 20L
private const val MINIMUM_PRODUCT_COUNT_THRESHOLD = 15
private val LOCALE_KEY = LocaleKey.ENGLISH

@TagProductArea(ProductArea.SEO)
internal class ProductTypeLinkingEligibilityCheckerTest {
    private val searchBannersFilterSectionCache = mockk<SearchBannersFilterSectionCache>()
    private val settings = mockk<Settings>()
    private val navigationTreeService = mockk<NavigationTreeService>()
    private val navigationTree = mockk<CategoryTree>()

    private lateinit var checker: ProductTypeLinkingEligibilityChecker

    @BeforeEach
    fun setUp() {
        checker = ProductTypeLinkingEligibilityChecker(
            searchBannersFilterSectionCache = searchBannersFilterSectionCache,
            settings = settings,
            navigationTreeService = navigationTreeService,
        )
        every { navigationTreeService.getUnfilteredTree(localeKey = LocaleKey.ENGLISH) } returns navigationTree
        every { navigationTree.findCategoryByPathIdentifier(C3_PATH_IDENTIFIER) } returns Category(
            englishName = "Cake mixes",
            uniqueDisplayName = "Cake mixes",
            pathIdentifier = C3_PATH_IDENTIFIER,
        )
    }

    @Test
    fun `isEligibleForLinking returns true when threshold is disabled`() {
        every { settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING) } returns 0

        assertThat(
            checker.isEligibleForLinking(
                c3PathIdentifier = C3_PATH_IDENTIFIER,
                taxonomyTypeGroupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
            ),
        ).isTrue()
    }

    @Test
    fun `isEligibleForLinking returns false when count is below threshold`() {
        every { settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING) } returns MINIMUM_PRODUCT_COUNT_THRESHOLD
        every {
            searchBannersFilterSectionCache.getProductCountForTaxonomyType(
                pathIdentifier = C3_PATH_IDENTIFIER,
                groupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
                isNewProductCategoryPage = false,
            )
        } returns BELOW_THRESHOLD_PRODUCT_COUNT

        assertThat(
            checker.isEligibleForLinking(
                c3PathIdentifier = C3_PATH_IDENTIFIER,
                taxonomyTypeGroupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
            ),
        ).isFalse()
    }

    @Test
    fun `isEligibleForLinking returns true when count meets threshold`() {
        every { settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING) } returns MINIMUM_PRODUCT_COUNT_THRESHOLD
        every {
            searchBannersFilterSectionCache.getProductCountForTaxonomyType(
                pathIdentifier = C3_PATH_IDENTIFIER,
                groupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
                isNewProductCategoryPage = false,
            )
        } returns ABOVE_THRESHOLD_PRODUCT_COUNT

        assertThat(
            checker.isEligibleForLinking(
                c3PathIdentifier = C3_PATH_IDENTIFIER,
                taxonomyTypeGroupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
            ),
        ).isTrue()
    }

    @Test
    fun `isEligibleForLinking returns false when product count lookup fails`() {
        every { settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING) } returns MINIMUM_PRODUCT_COUNT_THRESHOLD
        every {
            searchBannersFilterSectionCache.getProductCountForTaxonomyType(
                pathIdentifier = C3_PATH_IDENTIFIER,
                groupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
                isNewProductCategoryPage = false,
            )
        } throws RuntimeException("cat-nav unavailable")

        assertThat(
            checker.isEligibleForLinking(
                c3PathIdentifier = C3_PATH_IDENTIFIER,
                taxonomyTypeGroupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
            ),
        ).isFalse()
    }

    @Test
    fun `isEligibleForLinking returns false when product type name matches C3 parent unique display name`() {
        every { settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING) } returns 0
        every { navigationTree.findCategoryByPathIdentifier(C3_PATH_IDENTIFIER) } returns Category(
            englishName = "Fitness & yoga",
            uniqueDisplayName = "Yoga accessories",
            pathIdentifier = C3_PATH_IDENTIFIER,
        )

        assertThat(
            checker.isEligibleForLinking(
                c3PathIdentifier = C3_PATH_IDENTIFIER,
                taxonomyTypeGroupName = "Yoga Accessories",
                localeKey = LOCALE_KEY,
            ),
        ).isFalse()
    }

    @Test
    fun `isEligibleForLinking returns false when product type name matches C3 parent name`() {
        every { settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING) } returns 0
        every { navigationTree.findCategoryByPathIdentifier(C3_PATH_IDENTIFIER) } returns Category(
            englishName = "Cupcake mix",
            uniqueDisplayName = "Cupcake mix",
            pathIdentifier = C3_PATH_IDENTIFIER,
        )

        assertThat(
            checker.isEligibleForLinking(
                c3PathIdentifier = C3_PATH_IDENTIFIER,
                taxonomyTypeGroupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
            ),
        ).isFalse()
    }

    @Test
    fun `isEligibleForLinking returns true when product type name differs from C3 parent name`() {
        every { settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING) } returns 0

        assertThat(
            checker.isEligibleForLinking(
                c3PathIdentifier = C3_PATH_IDENTIFIER,
                taxonomyTypeGroupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
            ),
        ).isTrue()
    }

    @Test
    fun `isEligibleForLinking returns true when navigation tree lookup fails`() {
        every { settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING) } returns 0
        every {
            navigationTreeService.getUnfilteredTree(localeKey = LocaleKey.ENGLISH)
        } throws RuntimeException("navigation tree unavailable")

        assertThat(
            checker.isEligibleForLinking(
                c3PathIdentifier = C3_PATH_IDENTIFIER,
                taxonomyTypeGroupName = CUPCAKE_MIX_GROUP_NAME,
                localeKey = LOCALE_KEY,
            ),
        ).isTrue()
    }
}
