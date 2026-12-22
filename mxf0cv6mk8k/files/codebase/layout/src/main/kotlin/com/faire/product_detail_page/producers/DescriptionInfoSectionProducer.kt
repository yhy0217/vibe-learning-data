package com.faire.product_detail_page.producers

import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.PDP_DESCRIPTION_PREVIEW_LINE_COUNT
import com.faire.pdp.producers.CategoryInformationSectionBuilders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class DescriptionInfoSectionProducer @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        productData: EnhancedProductProducer.EnhancedProductData,
    ): CategoryInformationSection? {
        val description = productData.capitalizedProductDescription ?: return null

        // The section [type] is stamped centrally by CategoryInformationSectionDecorator (the single
        // source of truth for the section catalog), so it is intentionally not set here.
        return CategoryInformationSection(
            analyticsId = CategoryInformationSectionBuilders.generateAnalyticsId(),
            title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get("pdp.product_description.section_title")),
            subsections = listOf(
                CategoryInformationSubsection(
                    brandText = CategoryInformationSubsection.BrandProvidedText(
                        userTranslatedString = description,
                    ),
                ),
            ),
            previewLineCount = settings.get(sessionData, PDP_DESCRIPTION_PREVIEW_LINE_COUNT),
        )
    }
}
