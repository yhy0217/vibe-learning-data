package com.faire.product_detail_page.producers

import com.faire.localization.StringTranslator
import com.faire.pdp.producers.CategoryInformationSectionBuilders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product.FoodAndBeverageAttributeSlugs
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private data class ShelfLifeAndStorageSubsectionSpec(val slug: String, val titleKey: String)

private val TAG_LIST_SUBSECTIONS = listOf(
    ShelfLifeAndStorageSubsectionSpec(
        slug = FoodAndBeverageAttributeSlugs.SHELF_LIFE.id,
        titleKey = "pdp.shelf_life_and_storage.shelf_life_subsection_title",
    ),
    ShelfLifeAndStorageSubsectionSpec(
        slug = FoodAndBeverageAttributeSlugs.STORAGE.id,
        titleKey = "pdp.shelf_life_and_storage.storage_subsection_title",
    ),
)

/**
 * Attribute values arrive as a producer input rather than being read off the product: see
 * [ProductTaxonomyAttributeValuesProducer] for why Layout cannot use `Product.attributeValues`.
 */
@Singleton
@RunOnRequestThread
internal class ShelfLifeAndStorageInfoSectionProducer @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): CategoryInformationSection? {
        val valuesBySlug = attributeValues.groupBy { it.attribute?.slug }
        val subsections = TAG_LIST_SUBSECTIONS.mapNotNull { spec ->
            tagListSubsection(valuesBySlug[spec.slug].orEmpty(), spec.titleKey)
        }
        if (subsections.isEmpty()) return null

        return CategoryInformationSection(
            analyticsId = CategoryInformationSectionBuilders.generateAnalyticsId(),
            title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get("pdp.shelf_life_and_storage.section_title")),
            subsections = subsections,
        )
    }

    private fun tagListSubsection(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        titleKey: String,
    ): CategoryInformationSubsection? {
        val tagLabels = attributeValues
            .asSequence()
            .flatMap { it.values.mapNotNull { value -> value.value_ } }
            .distinct()
            .sorted()
            .toList()
        if (tagLabels.isEmpty()) return null

        return CategoryInformationSubsection(
            tagList = CategoryInformationSubsection.TagList(
                title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get(titleKey)),
                tags = tagLabels.map { CategoryInformationSubsection.TagList.Tag(label = it) },
            ),
        )
    }
}
