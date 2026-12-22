package com.faire.product_detail_page.producers

import com.faire.pdp.producers.CategoryInformationSectionBuilders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product.MaskSafetyNoticeProvider
import com.faire.proto.data.CategoryInformationSection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class SafetyInfoSectionProducer @Inject constructor(
    private val maskSafetyNoticeProvider: MaskSafetyNoticeProvider,
) : Producer {
    @Produces
    fun produces(
        productData: EnhancedProductProducer.EnhancedProductData,
    ): CategoryInformationSection? {
        val maskSafetyInformation = maskSafetyNoticeProvider
            .getMaskSafetyInformationForProduct(productData.product) ?: return null

        return CategoryInformationSection(
            analyticsId = CategoryInformationSectionBuilders.generateAnalyticsId(),
            title = CategoryInformationSectionBuilders.sectionTitle(maskSafetyInformation.title),
            subsections = listOf(CategoryInformationSectionBuilders.faireTextSubsection(maskSafetyInformation.body)),
        )
    }
}
