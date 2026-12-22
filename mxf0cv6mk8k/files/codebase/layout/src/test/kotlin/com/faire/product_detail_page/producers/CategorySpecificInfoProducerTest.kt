package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CategorizedInformation
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_ECO_FRIENDLY
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class CategorySpecificInfoProducerTest {

    private val producer = CategorySpecificInfoProducer()

    @Test
    fun `returns null when every section is absent`() {
        assertThat(produce()).isNull()
    }

    @Test
    fun `stamps each present section with its catalog type in curated order`() {
        val result = produce(
            ecoFriendlySection = section("eco"),
            detailsSection = section("details"),
            descriptionSection = section("description"),
        )!!

        assertThat(result.sections).containsExactly(
            section("description").copy(type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION),
            section("details").copy(type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS),
            section("eco").copy(type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_ECO_FRIENDLY),
        )
    }

    private fun produce(
        descriptionSection: CategoryInformationSection? = null,
        materialsSection: CategoryInformationSection? = null,
        ingredientsSection: CategoryInformationSection? = null,
        dimensionsAndWeightSection: CategoryInformationSection? = null,
        shelfLifeAndStorageSection: CategoryInformationSection? = null,
        safetySection: CategoryInformationSection? = null,
        detailsSection: CategoryInformationSection? = null,
        ecoFriendlySection: CategoryInformationSection? = null,
    ): CategorizedInformation? = producer.produces(
        descriptionSection = descriptionSection,
        materialsSection = materialsSection,
        ingredientsSection = ingredientsSection,
        dimensionsAndWeightSection = dimensionsAndWeightSection,
        shelfLifeAndStorageSection = shelfLifeAndStorageSection,
        safetySection = safetySection,
        detailsSection = detailsSection,
        ecoFriendlySection = ecoFriendlySection,
    )

    private fun section(analyticsId: String): CategoryInformationSection = CategoryInformationSection(analyticsId = analyticsId)
}
