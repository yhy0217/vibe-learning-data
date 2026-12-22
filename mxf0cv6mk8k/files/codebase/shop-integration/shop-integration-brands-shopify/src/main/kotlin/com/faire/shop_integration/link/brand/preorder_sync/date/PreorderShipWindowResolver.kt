package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.preorder.PreorderConstants
import java.time.LocalDate

internal sealed interface ShipWindowOutcome {
    data class Found(val shipWindow: ParsedPreorderShipWindow) : ShipWindowOutcome

    /** No source has a usable ship window: each is missing, has already ended, or ends too far out. */
    data object None : ShipWindowOutcome
}

internal data class ShipWindowResolution(
    val outcome: ShipWindowOutcome,
    val skippedDates: List<SkippedPreorderDate>,
)

internal object PreorderShipWindowResolver {
    /** Expects [shipWindows] in source precedence order, and uses the first one that is still usable. */
    fun resolve(
        shipWindows: List<ParsedPreorderShipWindow>,
        today: LocalDate,
    ): ShipWindowResolution {
        val latestAllowedEnd = today.plusYears(PreorderConstants.MAX_YEARS_IN_THE_FUTURE_PREORDER.toLong())
        val skippedDates = mutableListOf<SkippedPreorderDate>()

        for (shipWindow in shipWindows) {
            val source = shipWindow.source
            val window = shipWindow.interval
            when {
                window.end.isAfter(latestAllowedEnd) -> skippedDates += SkippedPreorderDate(
                    source = source,
                    dateType = PreorderDateType.SHIP_WINDOW,
                    reason = PreorderDateSkipReason.MORE_THAN_TWO_YEARS_OUT,
                )
                !window.endsOnOrAfter(today) -> skippedDates += SkippedPreorderDate(
                    source = source,
                    dateType = PreorderDateType.SHIP_WINDOW,
                    reason = PreorderDateSkipReason.ALREADY_ENDED,
                )
                else -> return ShipWindowResolution(
                    outcome = ShipWindowOutcome.Found(
                        shipWindow = shipWindow.copy(interval = window.startingNoEarlierThan(today)),
                    ),
                    skippedDates = skippedDates,
                )
            }
        }

        return ShipWindowResolution(
            outcome = ShipWindowOutcome.None,
            skippedDates = skippedDates,
        )
    }
}
