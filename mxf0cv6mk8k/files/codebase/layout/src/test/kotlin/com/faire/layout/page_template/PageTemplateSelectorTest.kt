package com.faire.layout.page_template

import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CoreLayoutSetting.APP_SMALL_BRAND_TILES_MIGRATION_261022
import com.faire.layout.page_template.PageTemplates.Companion.fiveColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.fourColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.oneColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.sixColumnRow
import com.faire.layout.page_template.PageTemplates.Companion.twoColumnRow
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class PageTemplateSelectorTest {
    private val searchPageTemplates = ProductSearchPageTemplates()
    private val findSimilarPageTemplates = FindSimilarPageTemplates()
    private val taxonomyCategoryPageSidebarCollapsedTemplates: PageTemplates<*> =
        DesktopCategoryPageSidebarCollapsedTemplates()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val settings = mockk<Settings>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private val navigationTree = mockk<CategoryTree>(relaxed = true)
    private val retailerToken: Token<RETAILER> = "r_test".toToken<RETAILER>()

    private val selector = newSelector(
        searchPageTemplates = searchPageTemplates,
        findSimilarPageTemplates = findSimilarPageTemplates,
        taxonomyCategoryPageSidebarCollapsedTemplates = taxonomyCategoryPageSidebarCollapsedTemplates,
    )

    @Test
    fun `product search default page uses the six-column xLargeAndAbove template`() {
        val result = selector.getTemplate(pageNumber = 2, requestInformation = null)

        assertThat(result.template.layoutTemplate.xLargeAndAbove)
            .isEqualTo(searchPageTemplates.defaultPage.layoutTemplate.xLargeAndAbove)
        assertThat(result.template.layoutTemplate.xLargeAndAbove).contains(sixColumnRow)
    }

    @Test
    fun `find similar default page uses the five-column desktopAndAbove template`() {
        val result = selector.getTemplate(pageNumber = 2, isFindSimilar = true, requestInformation = null)

        assertThat(result.template.layoutTemplate.desktopAndAbove)
            .isEqualTo(findSimilarPageTemplates.defaultPage.layoutTemplate.desktopAndAbove)
        assertThat(result.template.layoutTemplate.desktopAndAbove).contains(fiveColumnRow)
    }

    @Test
    fun `taxonomy category page uses default page size template`() {
        stubCategory("some-category", isProductBased = true)

        val result = selector.getTemplate(
            pageNumber = 1,
            categoryPathIdentifier = "some-category",
            navigationTree = navigationTree,
            requestInformation = null,
        )

        assertThat(result.template.pageSize).isEqualTo(60)
        assertThat(result.template.layoutTemplate.xLargeAndAbove)
            .isEqualTo(taxonomyCategoryPageSidebarCollapsedTemplates.getPageTemplate(1).layoutTemplate.xLargeAndAbove)
    }

    @Test
    fun `brand-first categories use the default page size template`() {
        stubCategory("some-brand", isProductBased = false)

        val result = selector.getTemplate(
            pageNumber = 1,
            categoryPathIdentifier = "some-brand",
            navigationTree = navigationTree,
            requestInformation = null,
        )

        assertThat(result.template.pageSize).isEqualTo(60)
        assertThat(result.template.layoutTemplate.xLargeAndAbove)
            .isEqualTo(taxonomyCategoryPageSidebarCollapsedTemplates.getPageTemplate(1).layoutTemplate.xLargeAndAbove)
    }

    @Test
    fun `app brand-first categories use the two and five column template when small brand tiles migration is on`() {
        stubSession()
        stubSmallBrandTilesMigration(true)
        stubCategory("some-brand", isProductBased = false)
        val selector = newAppSelector()

        val result = selector.getTemplate(
            pageNumber = 1,
            categoryPathIdentifier = "some-brand",
            navigationTree = navigationTree,
            requestInformation = mobileAppRequestInformation(),
        )

        with(result.template) {
            assertThat(pageSize).isEqualTo(10)
            assertThat(layoutTemplate.mobileAndAbove).containsOnly(twoColumnRow)
            assertThat(layoutTemplate.tabletAndAbove).containsOnly(fiveColumnRow)
        }
    }

    @Test
    fun `app brand-first categories use the one column template when small brand tiles migration is off`() {
        stubSession()
        stubSmallBrandTilesMigration(false)
        stubCategory("some-brand", isProductBased = false)
        val selector = newAppSelector()

        val result = selector.getTemplate(
            pageNumber = 1,
            categoryPathIdentifier = "some-brand",
            navigationTree = navigationTree,
            requestInformation = mobileAppRequestInformation(),
        )

        with(result.template) {
            assertThat(pageSize).isEqualTo(10)
            assertThat(layoutTemplate.mobileAndAbove).containsOnly(oneColumnRow)
            assertThat(layoutTemplate.tabletAndAbove).containsOnly(oneColumnRow)
        }
    }

    @Test
    fun `faire source hub uses expanded template when useExpandedTemplate is true`() {
        val faireSourcePageTemplates = FaireSourcePageTemplates()
        val faireSourcePageTemplatesV2 = FaireSourcePageTemplatesV2()
        val selector = newSelector(
            searchPageTemplates = mockk(relaxed = true),
            findSimilarPageTemplates = mockk(relaxed = true),
            taxonomyCategoryPageSidebarCollapsedTemplates = mockk(relaxed = true),
            faireSourcePageTemplates = faireSourcePageTemplates,
            faireSourcePageTemplatesV2 = faireSourcePageTemplatesV2,
        )

        val result = selector.getTemplate(
            pageNumber = 1,
            categoryPathIdentifier = "faire_source",
            requestInformation = null,
            useExpandedTemplate = true,
        )

        assertThat(result.template.pageSize).isEqualTo(45)
        assertThat(result.template.layoutTemplate.desktopAndAbove).containsOnly(fiveColumnRow)
        assertThat(result.template.layoutTemplate.desktopAndAbove).hasSize(9)
    }

    @Test
    fun `faire source hub uses 36-slot template when useExpandedTemplate is false`() {
        val faireSourcePageTemplates = FaireSourcePageTemplates()
        val faireSourcePageTemplatesV2 = FaireSourcePageTemplatesV2()
        val selector = newSelector(
            searchPageTemplates = mockk(relaxed = true),
            findSimilarPageTemplates = mockk(relaxed = true),
            taxonomyCategoryPageSidebarCollapsedTemplates = mockk(relaxed = true),
            faireSourcePageTemplates = faireSourcePageTemplates,
            faireSourcePageTemplatesV2 = faireSourcePageTemplatesV2,
        )

        val result = selector.getTemplate(
            pageNumber = 1,
            categoryPathIdentifier = "faire_source",
            requestInformation = null,
            useExpandedTemplate = false,
        )

        assertThat(result.template.pageSize).isEqualTo(36)
        assertThat(result.template.layoutTemplate.desktopAndAbove).containsOnly(fourColumnRow)
        assertThat(result.template.layoutTemplate.desktopAndAbove).hasSize(9)
    }

    @Test
    fun `faire source hub uses control template when useExpandedTemplate is omitted`() {
        val faireSourcePageTemplates = FaireSourcePageTemplates()
        val faireSourcePageTemplatesV2 = FaireSourcePageTemplatesV2()
        val selector = newSelector(
            searchPageTemplates = mockk(relaxed = true),
            findSimilarPageTemplates = mockk(relaxed = true),
            taxonomyCategoryPageSidebarCollapsedTemplates = mockk(relaxed = true),
            faireSourcePageTemplates = faireSourcePageTemplates,
            faireSourcePageTemplatesV2 = faireSourcePageTemplatesV2,
        )

        val result = selector.getTemplate(
            pageNumber = 1,
            categoryPathIdentifier = "faire_source",
            requestInformation = null,
        )

        assertThat(result.template.pageSize).isEqualTo(36)
        assertThat(result.template.layoutTemplate.desktopAndAbove).containsOnly(fourColumnRow)
    }

    @Test
    fun `seasonal hub uses the taxonomy category page template`() {
        stubHubCategory(FALL_SHOP)
        val selector = newSelector(
            searchPageTemplates = searchPageTemplates,
            findSimilarPageTemplates = findSimilarPageTemplates,
            taxonomyCategoryPageSidebarCollapsedTemplates = taxonomyCategoryPageSidebarCollapsedTemplates,
        )

        val result = selector.getTemplate(
            pageNumber = 1,
            categoryPathIdentifier = FALL_SHOP,
            navigationTree = navigationTree,
            requestInformation = null,
        )

        assertThat(result.template.pageSize).isEqualTo(60)
        assertThat(result.template.layoutTemplate.xLargeAndAbove).containsOnly(sixColumnRow)
    }

    private fun stubSession() {
        every { sessionDataProvider.get() } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns this@PageTemplateSelectorTest.retailerToken
        }
    }

    private fun stubSmallBrandTilesMigration(value: Boolean) {
        every {
            settings.get(any<RetailerSessionData>(), APP_SMALL_BRAND_TILES_MIGRATION_261022)
        } returns value
    }

    private fun mobileAppRequestInformation(): RequestInformation = mockk<RequestInformation> {
        every { isMobileApp } returns true
    }

    private fun newAppSelector(): PageTemplateSelector = newSelector(
        searchPageTemplates = mockk(relaxed = true),
        findSimilarPageTemplates = mockk(relaxed = true),
        taxonomyCategoryPageSidebarCollapsedTemplates = mockk(relaxed = true),
        mobileAppCategoryPageTemplates = MobileAppCategoryPageTemplates(),
        mobileAppBrandFirstCategoryPageTemplates = MobileAppBrandFirstCategoryPageTemplates(),
    )

    private fun stubHubCategory(pathIdentifier: String) {
        every {
            navigationTree.findCategoryByPathIdentifier(pathIdentifier, any())
        } returns Category(
            isProductBased = true,
            treeNodeMetadata = CategoryTreeNodeMetadata(categoryGroup = CategoryTreeNodeMetadata.CategoryGroup.HUB),
        )
    }

    private fun stubCategory(pathIdentifier: String, isProductBased: Boolean) {
        every {
            navigationTree.findCategoryByPathIdentifier(pathIdentifier, any())
        } returns Category(isProductBased = isProductBased)
    }

    private fun newSelector(
        searchPageTemplates: PageTemplates<*>,
        findSimilarPageTemplates: PageTemplates<*>,
        taxonomyCategoryPageSidebarCollapsedTemplates: PageTemplates<*>,
        faireSourcePageTemplates: PageTemplates<*> = mockk(relaxed = true),
        faireSourcePageTemplatesV2: PageTemplates<*> = mockk(relaxed = true),
        mAppSearchPageTemplates: PageTemplates<*> = mockk(relaxed = true),
        mobileAppCategoryPageTemplates: PageTemplates<*> = mockk(relaxed = true),
        mobileAppBrandFirstCategoryPageTemplates: PageTemplates<*> = mockk(relaxed = true),
    ): PageTemplateSelector {
        return PageTemplateSelector(
            searchPageTemplates = searchPageTemplates,
            mAppSearchPageTemplates = mAppSearchPageTemplates,
            taxonomyCategoryPageTemplates = mockk(relaxed = true),
            taxonomyCategoryPageSidebarCollapsedTemplates = taxonomyCategoryPageSidebarCollapsedTemplates,
            mobileAppCategoryPageTemplates = mobileAppCategoryPageTemplates,
            mobileAppBrandFirstCategoryPageTemplates = mobileAppBrandFirstCategoryPageTemplates,
            faireSourcePageTemplates = faireSourcePageTemplates,
            faireSourcePageTemplatesV2 = faireSourcePageTemplatesV2,
            reorderHubPageTemplates = mockk(relaxed = true),
            findSimilarPageTemplates = findSimilarPageTemplates,
            mAppFindSimilarPageTemplates = mockk(relaxed = true),
            requestInformationProvider = requestInformationProvider,
            settings = settings,
            sessionDataProvider = sessionDataProvider,
        )
    }
}
