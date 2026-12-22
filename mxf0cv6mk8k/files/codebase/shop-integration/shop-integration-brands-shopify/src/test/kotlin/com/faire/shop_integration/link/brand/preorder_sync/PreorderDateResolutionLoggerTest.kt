package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandReviewReason
import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import com.faire.shop_integration.link.brand.preorder_sync.date.ParsedPreorderDeadlineDate
import com.faire.shop_integration.link.brand.preorder_sync.date.ParsedPreorderShipWindow
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateKeywordOrigin
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateResolution
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateSkipReason
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateSource
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateTextMatch
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateType
import com.faire.shop_integration.link.brand.preorder_sync.date.SkippedPreorderDate
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate

private const val RESOLUTION_LOG_MESSAGE = "Resolved preorder dates for a product option"
private val BRAND_TOKEN = Token.generate<BRAND>()
private val POS_PRODUCT_OPTION_ID = 7.toId<DbPosProductOption>()
private val PRODUCT_DETAILS = mapOf("posProductId" to "42")
private val SHIP_WINDOW = DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 3, 31))

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderDateResolutionLoggerTest {
    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        TestInfoAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        TestInfoAppender.reset()
    }

    @Test
    fun `logs the ship window, its source and the order deadline of a preorder`() {
        val entry = logAndTakeEntry(
            resolution = PreorderDateResolution.Preorder(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                shipWindow = ParsedPreorderShipWindow(
                    source = PreorderDateSource.PRODUCT_TITLE,
                    interval = SHIP_WINDOW,
                    textMatch = null,
                ),
                orderDeadline = ParsedPreorderDeadlineDate(
                    source = PreorderDateSource.PRODUCT_TAGS,
                    date = LocalDate.of(2027, 2, 15),
                    textMatch = null,
                ),
                skippedDates = listOf(),
            ),
            productDetails = PRODUCT_DETAILS,
        )

        assertThat(entry.metadata).containsAllEntriesOf(
            mapOf(
                "custom_log_details.posProductId" to "42",
                "custom_log_details.resolution" to "Preorder",
                "custom_log_details.posProductOptionId" to "7",
                "custom_log_details.shipWindowStart" to "2027-03-01",
                "custom_log_details.shipWindowEnd" to "2027-03-31",
                "custom_log_details.shipWindowSource" to "PRODUCT_TITLE",
                "custom_log_details.orderDeadline" to "2027-02-15",
            ),
        )
    }

    @Test
    fun `logs how a preorder's dates were read, where its deadline came from and the dates it skipped`() {
        val skippedDate = SkippedPreorderDate(
            source = PreorderDateSource.PRODUCT_DESCRIPTION,
            dateType = PreorderDateType.SHIP_WINDOW,
            reason = PreorderDateSkipReason.ALREADY_ENDED,
        )

        val entry = logAndTakeEntry(
            resolution = PreorderDateResolution.Preorder(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                shipWindow = ParsedPreorderShipWindow(
                    source = PreorderDateSource.PRODUCT_TITLE,
                    interval = SHIP_WINDOW,
                    textMatch = PreorderDateTextMatch(
                        patternName = PreorderDatePatternName.MONTH_YEAR,
                        compactKeyword = "drop",
                        keywordOrigin = PreorderDateKeywordOrigin.BRAND_SUPPLIED_PREORDER_KEYWORDS,
                    ),
                ),
                orderDeadline = ParsedPreorderDeadlineDate(
                    source = PreorderDateSource.PRODUCT_TAGS,
                    date = LocalDate.of(2027, 2, 15),
                    textMatch = PreorderDateTextMatch(
                        patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
                        compactKeyword = "orderby",
                        keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_ORDER_DEADLINE_KEYWORDS,
                    ),
                ),
                skippedDates = listOf(skippedDate),
            ),
            productDetails = PRODUCT_DETAILS,
        )

        assertThat(entry.metadata).containsAllEntriesOf(
            mapOf(
                "custom_log_details.shipWindowPattern" to "MONTH_YEAR",
                "custom_log_details.shipWindowKeyword" to "drop",
                "custom_log_details.shipWindowKeywordOrigin" to "BRAND_SUPPLIED_PREORDER_KEYWORDS",
                "custom_log_details.orderDeadlineSource" to "PRODUCT_TAGS",
                "custom_log_details.orderDeadlinePattern" to "MONTH_DAY_YEAR",
                "custom_log_details.orderDeadlineKeyword" to "orderby",
                "custom_log_details.orderDeadlineKeywordOrigin" to "BUILT_IN_ORDER_DEADLINE_KEYWORDS",
                "custom_log_details.skippedDates" to listOf(skippedDate),
            ),
        )
    }

    @Test
    fun `leaves out the order deadline of a preorder without one`() {
        val entry = logAndTakeEntry(
            resolution = PreorderDateResolution.Preorder(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                shipWindow = ParsedPreorderShipWindow(
                    source = PreorderDateSource.BRAND_DEFAULT,
                    interval = SHIP_WINDOW,
                    textMatch = null,
                ),
                orderDeadline = null,
                skippedDates = listOf(),
            ),
            productDetails = PRODUCT_DETAILS,
        )

        with(entry.metadata) {
            assertThat(this).containsEntry("custom_log_details.shipWindowSource", "BRAND_DEFAULT")
            assertThat(this).doesNotContainKeys(
                "custom_log_details.orderDeadline",
                "custom_log_details.shipWindowPattern",
                "custom_log_details.orderDeadlineSource",
                "custom_log_details.skippedDates",
            )
        }
    }

    @Test
    fun `logs only the product and option of an option keeping its Faire preorder dates`() {
        val entry = logAndTakeEntry(
            resolution = PreorderDateResolution.KeepFairePreorderDates(POS_PRODUCT_OPTION_ID),
            productDetails = mapOf("faireProductToken" to "p_abc"),
        )

        with(entry.metadata) {
            assertThat(this).containsAllEntriesOf(
                mapOf(
                    "custom_log_details.faireProductToken" to "p_abc",
                    "custom_log_details.resolution" to "KeepFairePreorderDates",
                    "custom_log_details.posProductOptionId" to "7",
                ),
            )
            assertThat(this).doesNotContainKeys(
                "custom_log_details.shipWindowStart",
                "custom_log_details.reason",
            )
        }
    }

    @Test
    fun `logs the reason and every skipped date of an option needing brand review`() {
        val skippedDates = listOf(
            SkippedPreorderDate(
                source = PreorderDateSource.PRODUCT_TITLE,
                dateType = null,
                reason = PreorderDateSkipReason.NO_DATE_KEYWORD,
                candidate = SHIP_WINDOW,
            ),
            SkippedPreorderDate(
                source = PreorderDateSource.PRODUCT_TITLE,
                dateType = PreorderDateType.SHIP_WINDOW,
                reason = PreorderDateSkipReason.ALREADY_ENDED,
            ),
            SkippedPreorderDate(
                source = PreorderDateSource.PRODUCT_DESCRIPTION,
                dateType = PreorderDateType.ORDER_DEADLINE,
                reason = PreorderDateSkipReason.CONFLICTING_DATES,
            ),
        )

        val entry = logAndTakeEntry(
            resolution = PreorderDateResolution.NeedsBrandReview(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                reason = BrandReviewReason.NO_FUTURE_SHIP_WINDOW,
                skippedDates = skippedDates,
            ),
            productDetails = PRODUCT_DETAILS,
        )

        assertThat(entry.metadata).containsAllEntriesOf(
            mapOf(
                "custom_log_details.posProductId" to "42",
                "custom_log_details.resolution" to "NeedsBrandReview",
                "custom_log_details.posProductOptionId" to "7",
                "custom_log_details.reason" to "NO_FUTURE_SHIP_WINDOW",
                "custom_log_details.skippedDates" to skippedDates,
            ),
        )
    }

    @Test
    fun `logs at most ten skipped dates of an option needing brand review`() {
        val skippedDates = (1..11).map { index ->
            SkippedPreorderDate(
                source = PreorderDateSource.PRODUCT_DESCRIPTION,
                dateType = null,
                reason = PreorderDateSkipReason.NO_DATE_KEYWORD,
                candidate = DateInterval.ofDay(SHIP_WINDOW.start.plusDays(index.toLong())),
            )
        }

        val entry = logAndTakeEntry(
            resolution = PreorderDateResolution.NeedsBrandReview(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                reason = BrandReviewReason.NO_FUTURE_SHIP_WINDOW,
                skippedDates = skippedDates,
            ),
            productDetails = PRODUCT_DETAILS,
        )

        assertThat(entry.metadata).containsEntry("custom_log_details.skippedDates", skippedDates.take(10))
    }

    private fun logAndTakeEntry(
        resolution: PreorderDateResolution,
        productDetails: Map<String, Any>,
    ): TestAppender.LogData {
        PreorderDateResolutionLogger.logEach(
            resolutions = listOf(resolution),
            brandToken = BRAND_TOKEN,
            productDetails = productDetails,
        )
        val entry = TestInfoAppender.takeEntries().single()
        with(entry) {
            assertThat(message).isEqualTo(RESOLUTION_LOG_MESSAGE)
            assertThat(metadata).containsEntry(LogMetadataKeys.BRAND_TOKEN, BRAND_TOKEN.id)
        }
        return entry
    }
}
