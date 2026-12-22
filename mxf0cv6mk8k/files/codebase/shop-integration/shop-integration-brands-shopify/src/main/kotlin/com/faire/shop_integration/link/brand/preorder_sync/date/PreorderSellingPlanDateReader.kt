package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanFulfillmentTrigger
import java.time.LocalDate
import java.time.ZoneOffset

internal object PreorderSellingPlanDateReader {
    /**
     * Plans with an exact fulfillment time: earliest to latest UTC day. Past days are ignored unless all have passed.
     */
    fun extractExactShipWindow(preorderSellingPlans: List<PreorderSellingPlan>, today: LocalDate): DateInterval? {
        val exactShipDays = preorderSellingPlans
            .filter { plan -> plan.fulfillmentTrigger == ShopifySellingPlanFulfillmentTrigger.EXACT_TIME }
            .mapNotNull { plan -> plan.fulfillmentExactTime?.let { LocalDate.ofInstant(it, ZoneOffset.UTC) } }
        return spanOfUpcomingWindows(exactShipDays.map { day -> DateInterval.ofDay(day) }, today)
    }

    /** Plan names read with the text parser, e.g. "Pre-order, ships March 1, 2027", combined the same way. */
    fun parsePlanNameDates(
        preorderSellingPlans: List<PreorderSellingPlan>,
        dateKeywords: PreorderDateKeywords,
        numericDateOrder: NumericDateOrder,
        today: LocalDate,
    ): ParsedTextDates {
        val parsedNames = preorderSellingPlans.map { plan ->
            PreorderTextDateParser.parse(
                text = plan.name,
                source = PreorderDateSource.PREORDER_PLAN_NAME,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
        }
        val planNameShipWindows = parsedNames.mapNotNull { it.shipWindow }
        return ParsedTextDates(
            shipWindow = spanOfUpcomingWindows(planNameShipWindows.map { it.interval }, today)?.let { span ->
                ParsedPreorderShipWindow(
                    source = PreorderDateSource.PREORDER_PLAN_NAME,
                    interval = span,
                    textMatch = earliestStartingUpcomingWindow(planNameShipWindows, today).textMatch,
                )
            },
            orderDeadline = parsedNames.mapNotNull { it.orderDeadline }.distinctBy { it.date }.singleOrNull(),
            skippedDates = parsedNames.flatMap { it.skippedDates },
        )
    }

    private fun spanOfUpcomingWindows(windows: List<DateInterval>, today: LocalDate): DateInterval? {
        if (windows.isEmpty()) return null
        val upcomingWindows = windows.filter { window -> window.endsOnOrAfter(today) }
        val windowsToUse = upcomingWindows.ifEmpty { windows }
        return DateInterval(
            start = windowsToUse.minOf { window -> window.start },
            end = windowsToUse.maxOf { window -> window.end },
        )
    }

    private fun earliestStartingUpcomingWindow(
        windows: List<ParsedPreorderShipWindow>,
        today: LocalDate,
    ): ParsedPreorderShipWindow {
        val upcomingWindows = windows.filter { window -> window.interval.endsOnOrAfter(today) }
        val windowsToUse = upcomingWindows.ifEmpty { windows }
        return windowsToUse.minBy { window -> window.interval.start }
    }
}
