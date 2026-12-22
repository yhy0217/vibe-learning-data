package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.product_listing_quality.service.SeedPdpSectionsSuggestionConverter
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion.DisplayFormat
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion.RowData
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_UNKNOWN
import com.faire.proto.measurements.MassUnit
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.PdpSectionsRecommendation
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSections
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsAttributeSource
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsMeasurementsSource
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsOptionSource
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsRow
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsSection
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsRow.DisplayFormat as SeedDisplayFormat

private const val ATTRIBUTE_SLUG = "ta-allergens"
private const val ATTRIBUTE_LABEL = "Allergens"
private const val SKU_SLUG = "sku"
private const val SKU_LABEL = "SKU"
private const val SKU = "SKU-1"
private const val GTIN = "0123456789012"
private const val WEIGHT = 5.0
private const val DETAILS_TITLE = "Details"
private val ATTRIBUTE_VALUES = listOf("Milk", "Soy")

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class SeedPdpSectionsSuggestionConverterTest {
    private val optionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `converts sections, rows, and source snapshot`() {
        val suggestion = SeedPdpSectionsSuggestionConverter.toPdpSectionsSuggestion(
            SeedProductContentSuggestionPdpSections(
                localeKey = LocaleKey.ENGLISH.toProto(),
                sourceAttributes = listOf(
                    SeedProductContentSuggestionPdpSectionsAttributeSource(
                        slug = ATTRIBUTE_SLUG,
                        values = ATTRIBUTE_VALUES,
                    ),
                ),
                sourceOptions = listOf(
                    SeedProductContentSuggestionPdpSectionsOptionSource(
                        optionToken = optionToken.id,
                        sku = SKU,
                        gtin = GTIN,
                        measurements = SeedProductContentSuggestionPdpSectionsMeasurementsSource(
                            massUnit = MassUnit.OUNCES,
                            weight = WEIGHT,
                        ),
                    ),
                ),
                sections = listOf(
                    SeedProductContentSuggestionPdpSectionsSection(
                        type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS.name,
                        title = DETAILS_TITLE,
                        rows = listOf(
                            SeedProductContentSuggestionPdpSectionsRow(
                                slug = SKU_SLUG,
                                label = SKU_LABEL,
                                displayFormat = SeedDisplayFormat.TEXT,
                                text = SKU,
                                optionToken = optionToken.id,
                            ),
                            SeedProductContentSuggestionPdpSectionsRow(
                                slug = ATTRIBUTE_SLUG,
                                label = ATTRIBUTE_LABEL,
                                displayFormat = SeedDisplayFormat.PILL,
                                values = ATTRIBUTE_VALUES,
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertThat(suggestion).isEqualTo(
            PdpSectionsSuggestion(
                modelVersion = PdpSectionsRecommendation.ModelVersion.FORMATTED_ATTRIBUTES_V1,
                localeKey = LocaleKey.ENGLISH,
                source = PdpSectionsSuggestion.Source(
                    attributes = mapOf(ATTRIBUTE_SLUG to ATTRIBUTE_VALUES),
                    options = mapOf(
                        optionToken.id to PdpSectionsSuggestion.OptionSource(
                            sku = SKU,
                            gtin = GTIN,
                            measurements = PdpSectionsSuggestion.MeasurementsSource(
                                massUnit = MassUnit.OUNCES,
                                weight = WEIGHT,
                            ),
                        ),
                    ),
                ),
                sections = listOf(
                    PdpSectionsSuggestion.Section(
                        type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS,
                        title = DETAILS_TITLE,
                        rows = listOf(
                            PdpSectionsSuggestion.Row(
                                slug = SKU_SLUG,
                                label = SKU_LABEL,
                                displayFormat = DisplayFormat.TEXT,
                                data = RowData.Text(SKU),
                                optionToken = optionToken,
                            ),
                            PdpSectionsSuggestion.Row(
                                slug = ATTRIBUTE_SLUG,
                                label = ATTRIBUTE_LABEL,
                                displayFormat = DisplayFormat.PILL,
                                data = RowData.Pill(ATTRIBUTE_VALUES),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `defaults the locale and maps unrecognized section types to UNKNOWN`() {
        val suggestion = SeedPdpSectionsSuggestionConverter.toPdpSectionsSuggestion(
            SeedProductContentSuggestionPdpSections(
                sections = listOf(
                    SeedProductContentSuggestionPdpSectionsSection(type = "DETAILS", title = DETAILS_TITLE),
                ),
            ),
        )

        assertThat(suggestion.localeKey).isEqualTo(LocaleKey.ENGLISH)
        assertThat(suggestion.sections.single().type).isEqualTo(PDP_CATEGORY_INFORMATION_SECTION_TYPE_UNKNOWN)
    }
}
