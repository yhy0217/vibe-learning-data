package com.faire.layout

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.PromotionalEventLayoutTakeover
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.generation.CategoryPageLayoutCalculatorRefreshJob
import com.faire.layout.generation.HomepageLayoutCalculatorRefreshJob
import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TIME_BETWEEN_REFRESHES = 12

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RealRetailerLayoutCalculatorService @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val promotionalEventLayoutTakeover: PromotionalEventLayoutTakeover,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
) : RetailerLayoutCalculatorService {
    override fun publishLayoutGenerationJobs(retailerToken: Token<RETAILER>, localeKey: LocaleKey) {
        // When markets are running we want to refresh the user's market homepage and their non market homepage
        val identifier = RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken)
        val displayPage = nextOrActivePromotionalEventFetcher.getNextOrActive(identifier).promotionalEvent
            ?.let { event ->
                promotionalEventLayoutTakeover.getHomepageTakeoverDisplayPage(
                    event = event,
                    retailerToken = retailerToken,
                    generationType = PromotionalEventLayoutTakeover.GenerationType.STANDARD,
                )
            }

        if (displayPage != null) {
            jobPublisher.publish(
                HomepageLayoutCalculatorRefreshJob(
                    identifier = retailerToken.id,
                    localeKey = localeKey,
                    refreshThresholdHours = TIME_BETWEEN_REFRESHES,
                    displayPage = displayPage,
                ),
            )
        }

        jobPublisher.publishInBatch(
            listOf(
                HomepageLayoutCalculatorRefreshJob(
                    identifier = retailerToken.id,
                    localeKey = localeKey,
                    refreshThresholdHours = TIME_BETWEEN_REFRESHES,
                    displayPage = LayoutElement.DisplayPage.HOMEPAGE,
                ),
                CategoryPageLayoutCalculatorRefreshJob(
                    identifier = retailerToken.id,
                    refreshThresholdHours = TIME_BETWEEN_REFRESHES,
                    localeKey = localeKey,
                ),
            ),
        )
    }

    companion object {
        const val RECOMMENDER_CLASS_NAME_SEPARATOR = ","
    }
}
