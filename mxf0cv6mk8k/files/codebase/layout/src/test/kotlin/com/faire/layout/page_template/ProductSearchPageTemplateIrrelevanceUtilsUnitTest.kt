package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.page_template.PageTemplates.Companion.oneColumnRow
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.LayoutTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent.Type.TILE_WRAPPER
import com.faire.layout.page_template.utils.ProductSearchPageTemplateIrrelevanceUtils
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.TileWrapperComponent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private val CAROUSEL_ROW_COUNT = ProductSearchPageTemplateIrrelevanceUtils.irrelevantCarouselComponents.size
private val TREATMENT_CAROUSEL_ROW_COUNT =
    ProductSearchPageTemplateIrrelevanceUtils.irrelevantTreatmentCarouselComponents.size

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ProductSearchPageTemplateIrrelevanceUtilsUnitTest {
    val pageTemplate = PageTemplate(
        templateName = "TestTemplate",
        primaryPageComponentType = TileWrapperComponent,
        pageSize = 10,
        layoutTemplate = LayoutTemplate(
            xLargeAndAbove = (1..10).map { oneColumnRow },
            desktopAndAbove = (1..10).map { oneColumnRow },
            tabletAndAbove = (1..10).map { oneColumnRow },
            mobileAndAbove = (1..10).map { oneColumnRow },
        ),
    )

    @Test
    fun `page number larger than 1 does not augment template`() {
        assertThat(
            ProductSearchPageTemplateIrrelevanceUtils.getAugmentedPageTemplateWithIrrelevantCarousel(
                pageNumber = 2,
                template = pageTemplate,
                organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
            ),
        ).isEqualTo(pageTemplate to -1)
    }

    @Test
    fun `unknown classification does not augment template`() {
        assertThat(
            ProductSearchPageTemplateIrrelevanceUtils.getAugmentedPageTemplateWithIrrelevantCarousel(
                pageNumber = 1,
                template = pageTemplate,
                organicRelevanceClassification = OrganicRelevanceClassification.ORGANIC_RELEVANCE_CLASSIFICATION_UNKNOWN,
            ),
        ).isEqualTo(pageTemplate to -1)
    }

    @Test
    fun `non web request does not augment template`() {
        assertThat(
            ProductSearchPageTemplateIrrelevanceUtils.getAugmentedPageTemplateWithIrrelevantCarousel(
                pageNumber = 1,
                template = pageTemplate,
                organicRelevanceClassification = OrganicRelevanceClassification.ORGANIC_RELEVANCE_CLASSIFICATION_UNKNOWN,
            ),
        ).isEqualTo(pageTemplate to -1)
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 2, 3])
    fun `organic classification carousels are mapping to expected positions - control`(classification: Int) {
        val classificationEnum = OrganicRelevanceClassification.fromValue(classification)
        val (augmentedTemplate, rowIndex) = ProductSearchPageTemplateIrrelevanceUtils.getAugmentedPageTemplateWithIrrelevantCarousel(
            pageNumber = 1,
            template = pageTemplate,
            organicRelevanceClassification = classificationEnum!!,
        )
        val expectedPosition = when (classificationEnum) {
            OrganicRelevanceClassification.HIGH -> 2
            OrganicRelevanceClassification.MEDIUM -> 4
            OrganicRelevanceClassification.LOW -> 8
            else -> throw NotImplementedError()
        }
        assertThat(rowIndex).isEqualTo(expectedPosition)

        // Control: all viewports use the carousel template (4 rows: spacer + carousel + spacer + header)
        for (viewportRows in listOf(
            augmentedTemplate.layoutTemplate.xLargeAndAbove!!,
            augmentedTemplate.layoutTemplate.desktopAndAbove!!,
            augmentedTemplate.layoutTemplate.tabletAndAbove!!,
            augmentedTemplate.layoutTemplate.mobileAndAbove!!,
        )) {
            val injectedRows = viewportRows.subList(expectedPosition, expectedPosition + CAROUSEL_ROW_COUNT)
            assertThat(injectedRows).containsExactlyElementsOf(ProductSearchPageTemplateIrrelevanceUtils.irrelevantCarouselComponents)
        }

        val carouselRowIndexes = (expectedPosition until expectedPosition + CAROUSEL_ROW_COUNT).toSet()
        val templateWithoutAugments = removeRowsFromTemplate(
            augmentedTemplates = augmentedTemplate,
            desktopAndAboveRowIndexes = carouselRowIndexes,
            mobileRowIndexes = carouselRowIndexes,
        )
        assertThat(templateWithoutAugments).isEqualTo(pageTemplate)
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 2, 3])
    fun `treatment changes components without changing organic placement`(classification: Int) {
        val classificationEnum = OrganicRelevanceClassification.fromValue(classification)
        val (augmentedTemplate, rowIndex) = ProductSearchPageTemplateIrrelevanceUtils.getAugmentedPageTemplateWithIrrelevantCarousel(
            pageNumber = 1,
            template = pageTemplate,
            organicRelevanceClassification = classificationEnum!!,
            useTreatmentComponents = true,
        )
        val expectedPosition = when (classificationEnum) {
            OrganicRelevanceClassification.HIGH -> 2
            OrganicRelevanceClassification.MEDIUM -> 4
            OrganicRelevanceClassification.LOW -> 8
            else -> throw NotImplementedError()
        }
        assertThat(rowIndex).isEqualTo(expectedPosition)

        for (viewportRows in listOf(
            augmentedTemplate.layoutTemplate.xLargeAndAbove!!,
            augmentedTemplate.layoutTemplate.desktopAndAbove!!,
            augmentedTemplate.layoutTemplate.tabletAndAbove!!,
            augmentedTemplate.layoutTemplate.mobileAndAbove!!,
        )) {
            val injectedRows = viewportRows.subList(
                expectedPosition,
                expectedPosition + TREATMENT_CAROUSEL_ROW_COUNT,
            )
            assertThat(injectedRows)
                .containsExactlyElementsOf(ProductSearchPageTemplateIrrelevanceUtils.irrelevantTreatmentCarouselComponents)
        }

        val treatmentRowIndexes = (expectedPosition until expectedPosition + TREATMENT_CAROUSEL_ROW_COUNT).toSet()
        val templateWithoutAugments = removeRowsFromTemplate(
            augmentedTemplates = augmentedTemplate,
            desktopAndAboveRowIndexes = treatmentRowIndexes,
            mobileRowIndexes = treatmentRowIndexes,
        )
        assertThat(templateWithoutAugments).isEqualTo(pageTemplate)
    }

    @Test
    fun `carousel is placed after the expected number of primary rows when non primary tile rows precede the grid`() {
        val rows = ProductSearchPageTemplateUtils.topPicksRows(oneColumnRow) + (1..10).map { oneColumnRow }
        val templateWithNonPrimaryRows = pageTemplate.copy(
            layoutTemplate = LayoutTemplate(
                xLargeAndAbove = rows,
                desktopAndAbove = rows,
                tabletAndAbove = rows,
                mobileAndAbove = rows,
            ),
        )

        val (augmentedTemplate, _) = ProductSearchPageTemplateIrrelevanceUtils.getAugmentedPageTemplateWithIrrelevantCarousel(
            pageNumber = 1,
            template = templateWithNonPrimaryRows,
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        val augmentedRows = augmentedTemplate.layoutTemplate.desktopAndAbove!!
        val rowsBeforeCarousel = augmentedRows.take(
            augmentedRows.indexOf(ProductSearchPageTemplateIrrelevanceUtils.irrelevantCarouselComponents.first()),
        )
        assertThat(rowsBeforeCarousel.sumOf { it.countPrimaryPageComponentType(TILE_WRAPPER) }).isEqualTo(2)
    }

    private fun removeRowsFromTemplate(
        augmentedTemplates: PageTemplate<*>,
        desktopAndAboveRowIndexes: Set<Int>,
        mobileRowIndexes: Set<Int>,
    ): PageTemplate<*> {
        return augmentedTemplates.copy(
            layoutTemplate = augmentedTemplates.layoutTemplate.copy(
                xLargeAndAbove = augmentedTemplates.layoutTemplate.xLargeAndAbove!!.filterIndexed { index, _ -> index !in desktopAndAboveRowIndexes },
                desktopAndAbove = augmentedTemplates.layoutTemplate.desktopAndAbove!!.filterIndexed { index, _ -> index !in desktopAndAboveRowIndexes },
                tabletAndAbove = augmentedTemplates.layoutTemplate.tabletAndAbove!!.filterIndexed { index, _ -> index !in desktopAndAboveRowIndexes },
                mobileAndAbove = augmentedTemplates.layoutTemplate.mobileAndAbove!!.filterIndexed { index, _ -> index !in mobileRowIndexes },
            ),
        )
    }
}
