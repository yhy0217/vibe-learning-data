package com.faire.pdp.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.CategoryInformationSectionBuilders.sectionTitle
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.PdpCategoryInformationSectionType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class CategoryInformationSectionDecoratorTest {

    private fun section(title: String): CategoryInformationSection = CategoryInformationSection(title = sectionTitle(title))

    // Decorates all eight curated sections (each distinct) so we can read back exactly which enum values
    // the catalog covers.
    private val allTypes: List<PdpCategoryInformationSectionType> = CategoryInformationSectionDecorator.decorate(
        descriptionSection = section("description"),
        materialsSection = section("materials"),
        ingredientsSection = section("ingredients"),
        dimensionsAndWeightSection = section("dimensions"),
        shelfLifeAndStorageSection = section("shelf life"),
        safetySection = section("safety information"),
        detailsSection = section("details"),
        ecoFriendlySection = section("eco-friendly"),
    ).map { it.type!! }

    @Test
    fun `catalog covers every non-unknown, non-pdp-sections-only section type exactly once`() {
        val expected = PdpCategoryInformationSectionType.entries
            .filterNot { it == CategoryInformationSectionDecorator.unknownType }
            .filterNot { it in CategoryInformationSectionDecorator.pdpSectionsOnlyTypes }

        // If this fails, a new PdpCategoryInformationSectionType value was added without being wired into
        // CategoryInformationSectionDecorator.decorate or listed in pdpSectionsOnlyTypes (or vice versa).
        // Keep the catalog and the enum in sync so every curated section has a stable identifier and
        // telemetry coverage.
        assertThat(allTypes).containsExactlyInAnyOrderElementsOf(expected)
    }

    @Test
    fun `decorate never stamps the unknown drift-signal type`() {
        assertThat(allTypes).doesNotContain(CategoryInformationSectionDecorator.unknownType)
    }

    @Test
    fun `decorate drops absent sections and preserves curated order`() {
        val decorated = CategoryInformationSectionDecorator.decorate(
            descriptionSection = section("description"),
            materialsSection = null,
            ingredientsSection = null,
            dimensionsAndWeightSection = null,
            shelfLifeAndStorageSection = null,
            safetySection = section("safety information"),
            detailsSection = section("details"),
            ecoFriendlySection = null,
        )

        assertThat(decorated.map { it.type }).containsExactly(
            PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION,
            PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_SAFETY_INFORMATION,
            PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS,
        )
    }
}
