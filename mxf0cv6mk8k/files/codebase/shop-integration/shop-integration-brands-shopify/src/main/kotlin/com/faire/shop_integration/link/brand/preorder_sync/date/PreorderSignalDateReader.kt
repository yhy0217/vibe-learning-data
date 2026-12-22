package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.common.HtmlCleaner
import java.time.LocalDate

internal object PreorderSignalDateReader {
    fun read(
        preorderSignals: ProductOptionDateSourceFields,
        dateKeywords: PreorderDateKeywords,
        numericDateOrder: NumericDateOrder,
        today: LocalDate,
    ): PreorderSignalDates {
        val shipWindows = mutableListOf<ParsedPreorderShipWindow>()
        val orderDeadlines = mutableListOf<ParsedPreorderDeadlineDate>()
        val skippedDates = mutableListOf<SkippedPreorderDate>()

        for (source in PreorderDateSource.SHIP_WINDOW_SOURCES_ORDERED_BY_PRECEDENCE) {
            val parsed = readSource(
                source = source,
                preorderSignals = preorderSignals,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
            shipWindows += listOfNotNull(parsed.shipWindow)
            orderDeadlines += listOfNotNull(parsed.orderDeadline)
            skippedDates += parsed.skippedDates
        }

        return PreorderSignalDates(
            shipWindows = shipWindows,
            orderDeadline = orderDeadlines.firstOrNull(),
            skippedDates = skippedDates,
        )
    }

    private fun readSource(
        source: PreorderDateSource,
        preorderSignals: ProductOptionDateSourceFields,
        dateKeywords: PreorderDateKeywords,
        numericDateOrder: NumericDateOrder,
        today: LocalDate,
    ): ParsedTextDates {
        return when (source) {
            PreorderDateSource.PREORDER_PLAN_EXACT_TIME -> ParsedTextDates.NONE.copy(
                shipWindow = PreorderSellingPlanDateReader.extractExactShipWindow(
                    preorderSellingPlans = preorderSignals.productOptionSignalFields.preorderSellingPlans,
                    today = today,
                )?.let { interval -> ParsedPreorderShipWindow(source = source, interval = interval, textMatch = null) },
            )
            PreorderDateSource.PRODUCT_TAGS -> parseEachField(
                source = source,
                fields = preorderSignals.productSignalFields.tags,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
            PreorderDateSource.VARIANT_OPTION_VALUES -> parseEachField(
                source = source,
                fields = preorderSignals.productOptionSignalFields.optionValues,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
            PreorderDateSource.PRODUCT_TITLE -> PreorderTextDateParser.parse(
                text = preorderSignals.productSignalFields.title,
                source = source,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
            PreorderDateSource.PRODUCT_DESCRIPTION -> PreorderTextDateParser.parse(
                text = HtmlCleaner.htmlToUnformattedText(preorderSignals.productSignalFields.descriptionHtml),
                source = source,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
            PreorderDateSource.PREORDER_PLAN_NAME -> PreorderSellingPlanDateReader.parsePlanNameDates(
                preorderSellingPlans = preorderSignals.productOptionSignalFields.preorderSellingPlans,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
            PreorderDateSource.TEMPLATE_SUFFIX -> PreorderTextDateParser.parse(
                text = preorderSignals.productSignalFields.templateSuffix,
                source = source,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
            PreorderDateSource.BRAND_DEFAULT,
            PreorderDateSource.BRAND_DEADLINE_RULE,
            -> ParsedTextDates.NONE
        }
    }

    /**
     * Each option value or tag is its own field. Fields with different ship dates, or different deadlines, cancel out,
     * the same way two dates inside one field do.
     */
    private fun parseEachField(
        source: PreorderDateSource,
        fields: Collection<String>,
        dateKeywords: PreorderDateKeywords,
        numericDateOrder: NumericDateOrder,
        today: LocalDate,
    ): ParsedTextDates {
        val parsedFields = fields.map { field ->
            PreorderTextDateParser.parse(
                text = field,
                source = source,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
        }
        val distinctShipWindows = parsedFields.mapNotNull { it.shipWindow }.distinctBy { it.interval }
        val distinctOrderDeadlines = parsedFields.mapNotNull { it.orderDeadline }.distinctBy { it.date }
        return ParsedTextDates(
            shipWindow = distinctShipWindows.singleOrNull(),
            orderDeadline = distinctOrderDeadlines.singleOrNull(),
            skippedDates = parsedFields.flatMap { it.skippedDates } + listOfNotNull(
                SkippedPreorderDate(
                    source = source,
                    dateType = PreorderDateType.SHIP_WINDOW,
                    reason = PreorderDateSkipReason.CONFLICTING_DATES,
                ).takeIf { distinctShipWindows.size > 1 },
                SkippedPreorderDate(
                    source = source,
                    dateType = PreorderDateType.ORDER_DEADLINE,
                    reason = PreorderDateSkipReason.CONFLICTING_DATES,
                ).takeIf { distinctOrderDeadlines.size > 1 },
            ),
        )
    }
}
