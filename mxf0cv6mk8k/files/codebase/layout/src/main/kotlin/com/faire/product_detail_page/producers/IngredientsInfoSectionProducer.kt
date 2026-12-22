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
import com.faire.taxonomy.TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN
import jakarta.inject.Inject
import jakarta.inject.Singleton

private data class TagListSubsectionSpec(val slug: String, val titleKey: String)

private val TAG_LIST_SUBSECTIONS = listOf(
    TagListSubsectionSpec(
        slug = FoodAndBeverageAttributeSlugs.DIET.id,
        titleKey = "pdp.ingredients.diet_subsection_title",
    ),
    TagListSubsectionSpec(
        slug = FoodAndBeverageAttributeSlugs.ALLERGENS.id,
        titleKey = "pdp.ingredients.allergens_subsection_title",
    ),
)

/**
 * Attribute values arrive as a producer input rather than being read off the product: see
 * [ProductTaxonomyAttributeValuesProducer] for why Layout cannot use `Product.attributeValues`.
 */
@Singleton
@RunOnRequestThread
internal class IngredientsInfoSectionProducer @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): CategoryInformationSection? {
        val ingredientsToken = settings.get(INGREDIENTS_ATTRIBUTE_TOKEN)
        val valuesBySlug = attributeValues.groupBy { it.attribute?.slug }

        val subsections = listOfNotNull(activeIngredientsSubsection(attributeValues, ingredientsToken.id)) +
            TAG_LIST_SUBSECTIONS.mapNotNull { spec ->
                tagListSubsection(valuesBySlug[spec.slug].orEmpty(), spec.titleKey)
            }
        if (subsections.isEmpty()) return null

        return CategoryInformationSection(
            analyticsId = CategoryInformationSectionBuilders.generateAnalyticsId(),
            title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get("pdp.ingredients.section_title")),
            subsections = subsections,
        )
    }

    private fun activeIngredientsSubsection(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        ingredientsToken: String,
    ): CategoryInformationSubsection? {
        // INGREDIENTS_ATTRIBUTE_TOKEN is a TEXT attribute; skip multi-value rather than render partial.
        val ingredientsValue = attributeValues
            .firstOrNull { it.attribute?.token == ingredientsToken }
            ?.values?.singleOrNull()
            ?.strValue
            ?.takeIf { it.isNotBlank() }
            ?: return null

        return CategoryInformationSectionBuilders.labeledFaireTextSubsection(
            label = stringTranslator.get("pdp.ingredients.active_ingredients_label"),
            value = ingredientsValue,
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
