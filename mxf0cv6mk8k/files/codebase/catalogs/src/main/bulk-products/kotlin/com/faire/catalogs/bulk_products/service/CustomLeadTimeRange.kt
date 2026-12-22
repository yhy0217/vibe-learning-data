package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.ProductLeadTimeConfig

internal data class CustomLeadTimeBounds(
    val lowerBoundDays: Long?,
    val upperBoundDays: Long?,
)

internal enum class CustomLeadTimeRange(
    val lowerBoundDays: Int,
    val upperBoundDays: Int,
    val usesOpenEndedLabel: Boolean = false,
) {
    ONE_TO_THREE_DAYS(1, 3),
    FOUR_TO_SEVEN_DAYS(4, 7),
    EIGHT_TO_TEN_DAYS(8, 10),
    ELEVEN_TO_FOURTEEN_DAYS(11, 14),
    FIFTEEN_TO_TWENTY_ONE_DAYS(15, 21),
    TWENTY_TWO_TO_THIRTY_DAYS(22, 30),
    THIRTY_TO_FORTY_FIVE_DAYS(30, 45), // This needs to stay 30 so we don't break existing brands
    FORTY_SIX_TO_SIXTY_DAYS(46, 60),
    SIXTY_ONE_TO_NINETY_DAYS(61, 90),
    NINETY_PLUS_DAYS(90, 120, usesOpenEndedLabel = true),
    ;

    private fun matchesExactly(bounds: CustomLeadTimeBounds): Boolean =
        bounds.lowerBoundDays == lowerBoundDays.toLong() && bounds.upperBoundDays == upperBoundDays.toLong()

    fun toLeadTimeConfig(): ProductLeadTimeConfig = ProductLeadTimeConfig(
        lowerBoundLeadTimeDays = lowerBoundDays.toLong(),
        upperBoundLeadTimeDays = upperBoundDays.toLong(),
    )

    companion object {
        fun fromBounds(bounds: CustomLeadTimeBounds): CustomLeadTimeRange? =
            entries.firstOrNull { it.matchesExactly(bounds) }
    }
}
