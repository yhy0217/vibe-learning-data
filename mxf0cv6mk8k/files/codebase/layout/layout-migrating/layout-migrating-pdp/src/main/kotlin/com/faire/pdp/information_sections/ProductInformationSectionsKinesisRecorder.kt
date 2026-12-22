package com.faire.pdp.information_sections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSectionGroup
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.PRODUCT_INFORMATION_SECTIONS
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

@Singleton
class ProductInformationSectionsKinesisRecorder @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : BatchedKinesisFirehoseRecorder<ProductInformationSectionKinesisRecord>(
    DeliveryStreamName.withProduction(PRODUCT_INFORMATION_SECTIONS),
) {
    fun recordInformationSections(
        productToken: Token<PRODUCT>,
        retailerToken: Token<RETAILER>?,
        informationSectionGroups: List<ProductInformationSectionGroup>,
    ) {
        if (isDarkRead()) return

        val records = informationSectionGroups.asSequence()
            .flatMap { it.sections }
            .filter { it.hasAnalyticsId() }
            .map { section ->
                ProductInformationSectionKinesisRecord(
                    analyticsId = section.analyticsId!!,
                    productToken = productToken.id,
                    retailerToken = retailerToken?.id,
                    createdAt = clock.currentInstant(),
                    type = section.type?.name ?: "UNKNOWN",
                    data = section.analyticsData ?: "{}",
                )
            }
            .toList()

        addRecords(records)
    }

    fun recordCategoryInformationSections(
        productToken: Token<PRODUCT>,
        retailerToken: Token<RETAILER>?,
        sections: List<CategoryInformationSection>,
    ) {
        if (isDarkRead()) return

        val records = sections.asSequence()
            .filter { it.hasAnalyticsId() }
            .map { section ->
                ProductInformationSectionKinesisRecord(
                    analyticsId = section.analyticsId!!,
                    productToken = productToken.id,
                    retailerToken = retailerToken?.id,
                    createdAt = clock.currentInstant(),
                    type = section.type?.name ?: "UNKNOWN",
                    data = section.analyticsData ?: "{}",
                )
            }
            .toList()

        addRecords(records)
    }

    private fun isDarkRead(): Boolean {
        return actionScopedRequestInformation.getIfInScope()?.isPerfDarkReads == true
    }
}

private fun ProductInformationSubSection.hasAnalyticsId(): Boolean {
    if (analyticsId == null) {
        logger.error("Missing analyticsId for PDP subsection $type during analytics recording")
    }

    return analyticsId != null
}

private fun CategoryInformationSection.hasAnalyticsId(): Boolean {
    if (analyticsId == null) {
        logger.error("Missing analyticsId for PDP category section $type during analytics recording")
    }

    return analyticsId != null
}
