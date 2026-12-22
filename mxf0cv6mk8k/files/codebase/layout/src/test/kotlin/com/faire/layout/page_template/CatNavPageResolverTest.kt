package com.faire.layout.page_template

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class CatNavPageResolverTest {
    private val navigationTree = mockk<CategoryTree>(relaxed = true)

    @Test
    fun `product-based taxonomy category on web is eligible`() {
        stubCategory(TAXONOMY_PATH, isProductBased = true, categoryGroup = CategoryGroup.APPAREL)

        assertThat(isEligible(TAXONOMY_PATH, requestInformation = webRequest())).isTrue()
    }

    @Test
    fun `missing request information is eligible`() {
        stubCategory(TAXONOMY_PATH, isProductBased = true, categoryGroup = CategoryGroup.APPAREL)

        assertThat(isEligible(TAXONOMY_PATH, requestInformation = null)).isTrue()
    }

    @Test
    fun `evergreen hubs tagged as hub are eligible`() {
        val evergreenHubPaths = listOf(
            CategoryPathIdentifiers.LOCAL_PRODUCTS,
            CategoryPathIdentifiers.TRENDING_PRODUCTS,
            CategoryPathIdentifiers.BESTSELLERS,
            CategoryPathIdentifiers.NEW_PRODUCTS,
        )

        val eligibilityByPath = evergreenHubPaths.associateWith { path ->
            stubCategory(path, isProductBased = true, categoryGroup = CategoryGroup.HUB)
            isEligible(path)
        }

        assertThat(eligibilityByPath.filterValues { !it }).isEmpty()
    }

    @Test
    fun `category group does not affect eligibility`() {
        val eligibilityByGroup = CategoryGroup.entries.associateWith { categoryGroup ->
            stubCategory(TAXONOMY_PATH, isProductBased = true, categoryGroup = categoryGroup)
            isEligible(TAXONOMY_PATH)
        }

        assertThat(eligibilityByGroup.filterValues { !it }).isEmpty()
    }

    @Test
    fun `missing path identifier is not eligible`() {
        assertThat(isEligible(categoryPathIdentifier = null)).isFalse()
    }

    @Test
    fun `native app is not eligible`() {
        stubCategory(TAXONOMY_PATH, isProductBased = true, categoryGroup = CategoryGroup.APPAREL)

        assertThat(isEligible(TAXONOMY_PATH, requestInformation = nativeAppRequest())).isFalse()
    }

    @Test
    fun `reorder hub is not eligible`() {
        stubCategory(CategoryPathIdentifiers.REORDER_HUB, isProductBased = true, categoryGroup = CategoryGroup.HUB)

        assertThat(isEligible(CategoryPathIdentifiers.REORDER_HUB)).isFalse()
    }

    @Test
    fun `faire source hub is not eligible`() {
        stubCategory(CategoryPathIdentifiers.FAIRE_SOURCE, isProductBased = true, categoryGroup = CategoryGroup.HUB)

        assertThat(isEligible(CategoryPathIdentifiers.FAIRE_SOURCE)).isFalse()
    }

    @Test
    fun `every seasonal hub is not eligible`() {
        val eligibilityByPath = CategoryPathIdentifiers.SEASONAL_HUB_C1_PATH_IDENTIFIERS.associateWith { path ->
            stubCategory(path, isProductBased = true, categoryGroup = CategoryGroup.HUB)
            isEligible(path)
        }

        assertThat(eligibilityByPath.filterValues { it }).isEmpty()
    }

    @Test
    fun `seasonal hub subcategory is not eligible`() {
        stubCategory(
            CategoryPathIdentifiers.HALLOWEEN_SHOP_KIDS_COSTUMES,
            isProductBased = true,
            categoryGroup = CategoryGroup.HUB,
        )

        assertThat(isEligible(CategoryPathIdentifiers.HALLOWEEN_SHOP_KIDS_COSTUMES)).isFalse()
    }

    @Test
    fun `category whose identifier only shares a prefix with a seasonal hub is eligible`() {
        val lookalikePath = "${CategoryPathIdentifiers.FALL_SHOP}_decor"
        stubCategory(lookalikePath, isProductBased = true, categoryGroup = CategoryGroup.APPAREL)

        assertThat(isEligible(lookalikePath)).isTrue()
    }

    @Test
    fun `brand-first category is not eligible`() {
        stubCategory(TAXONOMY_PATH, isProductBased = false, categoryGroup = CategoryGroup.APPAREL)

        assertThat(isEligible(TAXONOMY_PATH)).isFalse()
    }

    @Test
    fun `path missing from the navigation tree is not eligible`() {
        every { navigationTree.findCategoryByPathIdentifier(TAXONOMY_PATH, any()) } returns null

        assertThat(isEligible(TAXONOMY_PATH)).isFalse()
    }

    @Test
    fun `product-based taxonomy category on web is eligible for catnav redesign`() {
        stubCategory(TAXONOMY_PATH, isProductBased = true, categoryGroup = CategoryGroup.APPAREL)

        assertThat(isEligibleForRedesign(TAXONOMY_PATH, requestInformation = webRequest())).isTrue()
        assertThat(isEligibleForRedesign(TAXONOMY_PATH, requestInformation = null)).isTrue()
    }

    @Test
    fun `every seasonal hub is eligible for catnav redesign`() {
        val eligibilityByPath = CategoryPathIdentifiers.SEASONAL_HUB_C1_PATH_IDENTIFIERS.associateWith { path ->
            stubCategory(path, isProductBased = true, categoryGroup = CategoryGroup.HUB)
            isEligibleForRedesign(path)
        }

        assertThat(eligibilityByPath.filterValues { !it }).isEmpty()
    }

    @Test
    fun `seasonal hub subcategory is eligible for catnav redesign`() {
        stubCategory(
            CategoryPathIdentifiers.HALLOWEEN_SHOP_KIDS_COSTUMES,
            isProductBased = true,
            categoryGroup = CategoryGroup.HUB,
        )

        assertThat(isEligibleForRedesign(CategoryPathIdentifiers.HALLOWEEN_SHOP_KIDS_COSTUMES)).isTrue()
    }

    @Test
    fun `native app is not eligible for catnav redesign`() {
        stubCategory(TAXONOMY_PATH, isProductBased = true, categoryGroup = CategoryGroup.APPAREL)

        assertThat(isEligibleForRedesign(TAXONOMY_PATH, requestInformation = nativeAppRequest())).isFalse()
    }

    @Test
    fun `brand-first categories are eligible for catnav redesign`() {
        stubCategory(NEW_ARRIVALS_PATH, isProductBased = false, categoryGroup = CategoryGroup.HUB)
        stubCategory(CategoryPathIdentifiers.ALL_BRANDS, isProductBased = false, categoryGroup = CategoryGroup.HUB)

        val eligibilityByPath = listOf(NEW_ARRIVALS_PATH, CategoryPathIdentifiers.ALL_BRANDS)
            .associateWith { path -> isEligibleForRedesign(path) }

        assertThat(eligibilityByPath.filterValues { !it }).isEmpty()
    }

    @Test
    fun `path missing from the navigation tree is not eligible for catnav redesign`() {
        every { navigationTree.findCategoryByPathIdentifier(TAXONOMY_PATH, any()) } returns null

        assertThat(isEligibleForRedesign(TAXONOMY_PATH)).isFalse()
    }

    @Test
    fun `native app brand-first category is not eligible for catnav redesign`() {
        stubCategory(NEW_ARRIVALS_PATH, isProductBased = false, categoryGroup = CategoryGroup.HUB)

        assertThat(isEligibleForRedesign(NEW_ARRIVALS_PATH, requestInformation = nativeAppRequest())).isFalse()
    }

    @Test
    fun `missing or empty path, faire source and reorder hub are not eligible for catnav redesign`() {
        stubCategory(CategoryPathIdentifiers.FAIRE_SOURCE, isProductBased = true, categoryGroup = CategoryGroup.HUB)
        stubCategory(CategoryPathIdentifiers.REORDER_HUB, isProductBased = true, categoryGroup = CategoryGroup.HUB)
        stubCategory("", isProductBased = true, categoryGroup = CategoryGroup.HUB)

        val eligibilityByPath = listOf(
            null,
            "",
            CategoryPathIdentifiers.FAIRE_SOURCE,
            CategoryPathIdentifiers.REORDER_HUB,
        ).associateWith { path -> isEligibleForRedesign(path) }

        assertThat(eligibilityByPath.filterValues { it }).isEmpty()
    }

    private fun isEligibleForRedesign(
        categoryPathIdentifier: String?,
        requestInformation: RequestInformation? = webRequest(),
    ): Boolean = CatNavPageResolver.isEligibleForCatNavRedesign(
        categoryPathIdentifier = categoryPathIdentifier,
        navigationTree = navigationTree,
        requestInformation = requestInformation,
    )

    private fun isEligible(
        categoryPathIdentifier: String?,
        requestInformation: RequestInformation? = webRequest(),
    ): Boolean = CatNavPageResolver.isEligibleForInfiniteScroll(
        categoryPathIdentifier = categoryPathIdentifier,
        navigationTree = navigationTree,
        requestInformation = requestInformation,
    )

    private fun stubCategory(pathIdentifier: String, isProductBased: Boolean, categoryGroup: CategoryGroup) {
        every { navigationTree.findCategoryByPathIdentifier(pathIdentifier, any()) } returns Category(
            isProductBased = isProductBased,
            treeNodeMetadata = CategoryTreeNodeMetadata(categoryGroup = categoryGroup),
        )
    }

    private fun webRequest(): RequestInformation = mockk { every { isMobileApp } returns false }

    private fun nativeAppRequest(): RequestInformation = mockk { every { isMobileApp } returns true }
}

private const val TAXONOMY_PATH = "women|apparel_2|outerwear"
private const val NEW_ARRIVALS_PATH = "home_living|storage_organization|new_arrivals"
