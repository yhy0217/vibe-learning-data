package com.faire.layout.page_template.utils

import com.faire.common.indexOfNth
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent
import com.faire.layout.page_template.ProductSearchPageTemplateUtils
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification

object ProductSearchPageTemplateIrrelevanceUtils {
    val irrelevantCarouselComponents = listOf(
        RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(
                    CarouselComponent,
                    ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name,
                ),
            ),
        ),
        RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(HeaderComponent, SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT),
            ),
        ),
    )

    // Omits the continued-results header that follows the carousel in control.
    val irrelevantTreatmentCarouselComponents = irrelevantCarouselComponents.dropLast(1)

    fun getAugmentedPageTemplateWithIrrelevantCarousel(
        pageNumber: Int,
        template: PageTemplate<*>,
        organicRelevanceClassification: OrganicRelevanceClassification,
        useTreatmentComponents: Boolean = false,
    ): Pair<PageTemplate<*>, Int> {
        if (pageNumber != 1) {
            return template to -1
        }

        if (organicRelevanceClassification == OrganicRelevanceClassification.ORGANIC_RELEVANCE_CLASSIFICATION_UNKNOWN) {
            return template to -1
        }
        val rowIndex = when (organicRelevanceClassification) {
            OrganicRelevanceClassification.HIGH -> 2
            OrganicRelevanceClassification.MEDIUM -> 4
            OrganicRelevanceClassification.LOW -> 8
            OrganicRelevanceClassification.ORGANIC_RELEVANCE_CLASSIFICATION_UNKNOWN -> return template to -1
        }
        val componentsToInject = if (useTreatmentComponents) {
            irrelevantTreatmentCarouselComponents
        } else {
            irrelevantCarouselComponents
        }
        return ProductSearchPageTemplateUtils.augmentTemplate(
            template = template,
            transforms = listOf(
                { originalRows, _ ->
                    if (originalRows == null) return@listOf null
                    val insertionIndex = originalRows.indexOfNth(rowIndex + 1) {
                        it.components.firstOrNull()?.isPrimarySlot(PageTemplates.RowComponent.Type.TILE_WRAPPER) == true
                    }
                    injectRowComponentsAtPosition(originalRows, insertionIndex, componentsToInject)
                },
            ),
        ) to rowIndex
    }

    private fun injectRowComponentsAtPosition(
        originalRows: List<RowTemplate>?,
        position: Int,
        rowTemplates: List<RowTemplate>,
    ): List<RowTemplate>? {
        return originalRows?.let {
            val rows = originalRows.toMutableList()
            if (position < 0 || position > rows.size) {
                rows.addAll(rowTemplates)
            } else {
                rows.addAll(position, rowTemplates)
            }
            rows
        }
    }
}
