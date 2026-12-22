package com.faire.layout

import com.faire.proto.layout.CriticalRestocksConfig

private const val DEFAULT_RECENCY_MONTHS = 12
private const val DEFAULT_POS_DUE_BAND_LOW = 0.08
private const val DEFAULT_POS_MAX_DAYS_OF_INVENTORY = 21
private const val DEFAULT_POS_MIN_UNITS_SOLD_30D = 2
private const val DEFAULT_POS_NO_FAIRE_ORDER_DAYS = 14
private const val DEFAULT_RENDER_GATE = 6
private const val DEFAULT_MIN_BRANDS = 2
private const val DEFAULT_CAP = 30
private const val DEFAULT_MAX_SCORE_AGE_HOURS = 72
private const val DEFAULT_RECENT_ORDER_EXCLUSION_HOURS = 168
private const val DEFAULT_POS_SALES_MAX_ROW_AGE_HOURS = 48
private const val DEFAULT_BRAND_DUE_FLOOR = 0.04
private const val DEFAULT_PER_BRAND_CAP = 2
private const val DEFAULT_FIRST_N_WINDOW = 6
private const val DEFAULT_DLV2_SCORE_CACHE_TTL_MINUTES = 0

data class CriticalRestocksThresholds(
    val recencyMonths: Int = DEFAULT_RECENCY_MONTHS,
    val posDueBandLow: Double = DEFAULT_POS_DUE_BAND_LOW,
    val posMaxDaysOfInventory: Int = DEFAULT_POS_MAX_DAYS_OF_INVENTORY,
    val posMinUnitsSold30d: Int = DEFAULT_POS_MIN_UNITS_SOLD_30D,
    val posNoFaireOrderDays: Int = DEFAULT_POS_NO_FAIRE_ORDER_DAYS,
    val renderGate: Int = DEFAULT_RENDER_GATE,
    val minBrands: Int = DEFAULT_MIN_BRANDS,
    val cap: Int = DEFAULT_CAP,
    val maxScoreAgeHours: Int = DEFAULT_MAX_SCORE_AGE_HOURS,
    val recentOrderExclusionHours: Int = DEFAULT_RECENT_ORDER_EXCLUSION_HOURS,
    val posSalesMaxRowAgeHours: Int = DEFAULT_POS_SALES_MAX_ROW_AGE_HOURS,
    val brandDueFloor: Double = DEFAULT_BRAND_DUE_FLOOR,
    val perBrandCap: Int = DEFAULT_PER_BRAND_CAP,
    val firstNWindow: Int = DEFAULT_FIRST_N_WINDOW,
    val dlv2ScoreCacheTtlMinutes: Int = DEFAULT_DLV2_SCORE_CACHE_TTL_MINUTES,
) {
    fun meetsRenderGate(tileCount: Int): Boolean = tileCount >= renderGate

    fun meetsMinBrands(brandCount: Int): Boolean = brandCount >= minBrands

    fun toConfig(): CriticalRestocksConfig = CriticalRestocksConfig(
        recencyMonths = recencyMonths,
        posDueBandLow = posDueBandLow,
        posMaxDaysOfInventory = posMaxDaysOfInventory,
        posMinUnitsSold30d = posMinUnitsSold30d,
        posNoFaireOrderDays = posNoFaireOrderDays,
        renderGate = renderGate,
        minBrands = minBrands,
        cap = cap,
        maxScoreAgeHours = maxScoreAgeHours,
        recentOrderExclusionHours = recentOrderExclusionHours,
        posSalesMaxRowAgeHours = posSalesMaxRowAgeHours,
        brandDueFloor = brandDueFloor,
        perBrandCap = perBrandCap,
        firstNWindow = firstNWindow,
        dlv2ScoreCacheTtlMinutes = dlv2ScoreCacheTtlMinutes,
    )

    companion object {
        fun from(config: CriticalRestocksConfig): CriticalRestocksThresholds = CriticalRestocksThresholds(
            recencyMonths = config.recencyMonths ?: DEFAULT_RECENCY_MONTHS,
            posDueBandLow = config.posDueBandLow ?: DEFAULT_POS_DUE_BAND_LOW,
            posMaxDaysOfInventory = config.posMaxDaysOfInventory ?: DEFAULT_POS_MAX_DAYS_OF_INVENTORY,
            posMinUnitsSold30d = config.posMinUnitsSold30d ?: DEFAULT_POS_MIN_UNITS_SOLD_30D,
            posNoFaireOrderDays = config.posNoFaireOrderDays ?: DEFAULT_POS_NO_FAIRE_ORDER_DAYS,
            renderGate = config.renderGate ?: DEFAULT_RENDER_GATE,
            minBrands = config.minBrands ?: DEFAULT_MIN_BRANDS,
            cap = config.cap ?: DEFAULT_CAP,
            maxScoreAgeHours = config.maxScoreAgeHours ?: DEFAULT_MAX_SCORE_AGE_HOURS,
            recentOrderExclusionHours = config.recentOrderExclusionHours ?: DEFAULT_RECENT_ORDER_EXCLUSION_HOURS,
            posSalesMaxRowAgeHours = config.posSalesMaxRowAgeHours ?: DEFAULT_POS_SALES_MAX_ROW_AGE_HOURS,
            brandDueFloor = config.brandDueFloor ?: DEFAULT_BRAND_DUE_FLOOR,
            perBrandCap = config.perBrandCap ?: DEFAULT_PER_BRAND_CAP,
            firstNWindow = config.firstNWindow ?: DEFAULT_FIRST_N_WINDOW,
            dlv2ScoreCacheTtlMinutes = config.dlv2ScoreCacheTtlMinutes ?: DEFAULT_DLV2_SCORE_CACHE_TTL_MINUTES,
        )
    }
}
