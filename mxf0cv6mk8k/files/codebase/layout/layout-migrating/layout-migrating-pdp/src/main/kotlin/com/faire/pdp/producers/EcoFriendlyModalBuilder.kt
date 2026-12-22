package com.faire.pdp.producers

import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.ModalInformationSection
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.taxonomy.EcoFriendlyAttributeMapper

/**
 * Shared builders for the eco-friendly "Show details" modal. Used both by the legacy
 * [com.faire.pdp.information_sections.ProductInformationSectionsProvider] flow and the new
 * CategorizedInformation [EcoFriendlyInfoSectionProducer] flow so the per-value modal content
 * (name + localized description) stays identical between the two.
 */
object EcoFriendlyModalBuilder {
    fun attributeValueDetail(
        value: ProductTaxonomyAttributeValue,
        stringTranslator: StringTranslator,
    ): ModalInformationSection.AttributeValueDetail {
        val description = value.slug
            ?.let { EcoFriendlyAttributeMapper.getEcoFriendlyAttributeValueDescriptionKey(it) }
            ?.let { stringTranslator.get(it) }
        return ModalInformationSection.AttributeValueDetail(
            name = value.value_,
            description = description,
        )
    }
}
