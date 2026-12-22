package com.faire.product_detail_page.producers

import com.faire.common.SupportArticle
import com.faire.common.UrlFactory
import com.faire.common.stripAccents
import com.faire.localization.StringTranslator
import com.faire.pdp.producers.CategoryInformationSectionBuilders
import com.faire.pdp.producers.EcoFriendlyModalBuilder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.Link
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.ModalInformationSection
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.Settings
import com.faire.taxonomy.EcoFriendlyAttributeMapper
import jakarta.inject.Inject
import jakarta.inject.Singleton

private data class EcoFriendlySubsectionSpec(val slug: String, val titleKey: String)

// Slugs match EcoFriendlyAttributeMapper; order matches PRODUCTION_ECO_FRIENDLY_ATTRIBUTES.
private val TAG_LIST_SUBSECTIONS = listOf(
    EcoFriendlySubsectionSpec(
        slug = "ta-product-materials-eco-friendly",
        titleKey = "pdp.eco_friendly.product_materials_subsection_title",
    ),
    EcoFriendlySubsectionSpec(
        slug = "ta-packaging-eco-friendly",
        titleKey = "pdp.eco_friendly.packaging_subsection_title",
    ),
    EcoFriendlySubsectionSpec(
        slug = "ta-production-eco-friendly",
        titleKey = "pdp.eco_friendly.production_subsection_title",
    ),
)

/**
 * Attribute values arrive as a producer input rather than being read off the product: see
 * [ProductTaxonomyAttributeValuesProducer] for why Layout cannot use `Product.attributeValues`.
 */
@Singleton
internal class EcoFriendlyInfoSectionProducer @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) : Producer {
    @Produces
    fun produces(
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): CategoryInformationSection? {
        val valuesBySlug = attributeValues.groupBy { it.attribute?.slug }
        val subsectionsWithModals = TAG_LIST_SUBSECTIONS.mapNotNull { spec ->
            buildSubsection(spec, valuesBySlug[spec.slug].orEmpty())
        }
        if (subsectionsWithModals.isEmpty()) return null

        return CategoryInformationSection(
            analyticsId = CategoryInformationSectionBuilders.generateAnalyticsId(),
            title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get("pdp.eco_friendly.section_title")),
            subsections = subsectionsWithModals.map { it.tagList },
            modalSections = subsectionsWithModals.map { it.modal },
            modalLinkText = stringTranslator.get("pdp.eco_friendly.show_details_link_text"),
            modalFooterLink = Link(
                url = urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .supportArticle(SupportArticle.ECO_FRIENDLY_PRODUCT_ATTRIBUTE_TAGS)
                    .toString(),
                text = stringTranslator.get("production_information.eco_friendly_section.external_link_text"),
            ),
        )
    }

    private fun buildSubsection(
        spec: EcoFriendlySubsectionSpec,
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): SubsectionOutput? {
        val sortedValues = attributeValues
            .asSequence()
            .flatMap { it.values.asSequence() }
            .filter { !it.value_.isNullOrBlank() }
            .distinctBy { it.value_ }
            // Mirror TaxonomyAttributeValueSorter.sortProductAttributeValues for eco-friendly attributes:
            // accent-insensitive alphabetical (these attributes are non-numeric and have no sort overrides).
            .sortedBy { it.value_?.stripAccents() }
            .toList()
        if (sortedValues.isEmpty()) return null

        val subsectionTitle = stringTranslator.get(spec.titleKey)
        return SubsectionOutput(
            tagList = CategoryInformationSubsection(
                tagList = CategoryInformationSubsection.TagList(
                    title = CategoryInformationSectionBuilders.sectionTitle(subsectionTitle),
                    tags = sortedValues.map { CategoryInformationSubsection.TagList.Tag(label = it.value_) },
                ),
            ),
            modal = ModalInformationSection(
                headerText = subsectionTitle,
                valueDetails = sortedValues.map { EcoFriendlyModalBuilder.attributeValueDetail(it, stringTranslator) },
                slateIcon = EcoFriendlyAttributeMapper.getEcoFriendlyModalSlateIcon(spec.slug),
            ),
        )
    }

    private data class SubsectionOutput(
        val tagList: CategoryInformationSubsection,
        val modal: ModalInformationSection,
    )
}
