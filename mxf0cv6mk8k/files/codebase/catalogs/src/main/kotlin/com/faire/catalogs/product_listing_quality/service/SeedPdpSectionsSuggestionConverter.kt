package com.faire.catalogs.product_listing_quality.service

import com.faire.common.toToken
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion.DisplayFormat
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion.Row
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion.RowData
import com.faire.proto.data.PdpCategoryInformationSectionType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.PdpSectionsRecommendation
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSections
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsOptionSource
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsRow
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsSection
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsRow.DisplayFormat as SeedDisplayFormat

internal object SeedPdpSectionsSuggestionConverter {
    fun toPdpSectionsSuggestion(pdpSections: SeedProductContentSuggestionPdpSections): PdpSectionsSuggestion =
        PdpSectionsSuggestion(
            modelVersion = pdpSections.modelVersion
                ?.takeIf { it != PdpSectionsRecommendation.ModelVersion.MODEL_VERSION_UNKNOWN }
                ?: PdpSectionsRecommendation.ModelVersion.FORMATTED_ATTRIBUTES_V1,
            localeKey = pdpSections.localeKey?.let { LocaleKey.fromProto(it) } ?: LocaleKey.ENGLISH,
            source = PdpSectionsSuggestion.Source(
                attributes = pdpSections.sourceAttributes.associate { it.slug.orEmpty() to it.values },
                options = pdpSections.sourceOptions.associate { it.optionToken.orEmpty() to toOptionSource(it) },
            ),
            sections = pdpSections.sections.map { toSection(it) },
        )

    private fun toOptionSource(option: SeedProductContentSuggestionPdpSectionsOptionSource): PdpSectionsSuggestion.OptionSource =
        PdpSectionsSuggestion.OptionSource(
            sku = option.sku,
            gtin = option.gtin,
            measurements = option.measurements?.let {
                PdpSectionsSuggestion.MeasurementsSource(
                    massUnit = it.massUnit,
                    weight = it.weight,
                    distanceUnit = it.distanceUnit,
                    length = it.length,
                    width = it.width,
                    height = it.height,
                )
            },
        )

    private fun toSection(
        section: SeedProductContentSuggestionPdpSectionsSection,
    ): PdpSectionsSuggestion.Section = PdpSectionsSuggestion.Section(
        type = PdpCategoryInformationSectionType.entries.firstOrNull { it.name == section.type }
            ?: PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_UNKNOWN,
        title = section.title.orEmpty(),
        rows = section.rows.map { toRow(it) },
    )

    private fun toRow(row: SeedProductContentSuggestionPdpSectionsRow): Row {
        val isPill = row.displayFormat == SeedDisplayFormat.PILL
        return Row(
            slug = row.slug.orEmpty(),
            label = row.label.orEmpty(),
            displayFormat = if (isPill) DisplayFormat.PILL else DisplayFormat.TEXT,
            data = if (isPill) RowData.Pill(row.values) else RowData.Text(row.text.orEmpty()),
            optionToken = row.optionToken?.toToken(),
        )
    }
}
