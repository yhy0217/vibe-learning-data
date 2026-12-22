package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.products.inventory_signals.metrics.ForecastAsOfAgeMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionWeeklyDemandForecastDecodeMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionWeeklyDemandForecastDecodeMetric.Outcome
import com.faire.common.fromJson
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val logger = Logger.getLogger(ProductArea.INVENTORY)
private val slowLogger = SlowLogger(logger)

private const val WEEKLY_FORECAST_UNITS_COLUMN = "weekly_forecast_units"
private const val WEEK_START_COLUMN = "week_start"
private const val MODEL_VERSION_COLUMN = "model_version"
private const val AS_OF_WEEK_COLUMN = "as_of_week"
private const val EMPTY_UNITS_JSON = "[]"
private val FORECAST_WEEK_COUNT_RANGE = 16..20
private val WEEK_DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE
private val ABSENT_FORECAST = OptionWeeklyDemandForecastPayload()

/**
 * Maps `shared.option_weekly_demand_forecast` rows to and from [OptionWeeklyDemandForecastPayload].
 *
 * `week_start` and `as_of_week` are ISO-8601 calendar dates (`yyyy-MM-dd`) in both DynamoDB and the
 * cached payload. Any other spelling — including locale-ordered forms such as `01/05/2026`, where
 * day and month are ambiguous — is read as absent rather than guessed at.
 *
 * [decodeDynamoItem] is the only place the row contract is enforced, so a payload carrying a
 * `weekStart` always holds between 16 and 20 ([FORECAST_WEEK_COUNT_RANGE]) non-null weekly values
 * anchored on a Monday. The demand forecast's V2 model writes 20 weeks and its V3 model writes 16;
 * both are accepted so either model can serve, including after a rollback from V3 to V2. Dates are
 * implicit by index: week `i` is `week_start + 7i` days, which holds only because the Data Science
 * export gates on that shape (see `fill_option_weekly_demand_forecast_dynamo_upserts.sql` in
 * Faire/datascience).
 *
 * Nothing enforces that contract across the DynamoDB handoff, so a rejected row is counted on
 * [OptionWeeklyDemandForecastDecodeMetric] and sampled into the logs. Without that, drift on the
 * Data Science side would surface only as forecasts quietly going missing, which reads exactly like
 * an option nobody has forecast yet. Only the read direction is instrumented: writes exist to seed
 * test fixtures (see `DynamoBackedDataProvider.putItem`), and catalogs never issues one in
 * production.
 */
@Singleton
internal class OptionWeeklyDemandForecastCodec @Inject constructor(
    private val gson: Gson,
    private val clock: Clock,
) {
    /**
     * Reads [item] into a payload, or into [ABSENT_FORECAST] if the row cannot be trusted.
     *
     * A caller cannot tell the two apart, which is deliberate: every rejection here is a row a
     * consumer must not act on, and the alternative — throwing — would abandon the whole batch
     * `DynamoBackedDataProvider.loadFromDynamo` is filling, so one bad option would hide every
     * valid sibling read alongside it.
     */
    fun decodeDynamoItem(item: DynamoDBItem): OptionWeeklyDemandForecastPayload {
        // An option Data Science has not forecast arrives as a synthesized empty item, not as a
        // broken row, so it is not evidence of contract drift and is not counted as such.
        if (item.isNull()) {
            return ABSENT_FORECAST
        }

        val rawWeekStart = item.get<String>(WEEK_START_COLUMN)
            ?: return rejectRow(item, Outcome.MISSING_WEEK_START)
        val firstWeekStart = parseWeek(rawWeekStart)
            ?: return rejectRow(item, Outcome.MALFORMED_WEEK_START, rawWeekStart)
        if (firstWeekStart.dayOfWeek != DayOfWeek.MONDAY) {
            return rejectRow(item, Outcome.WEEK_START_NOT_MONDAY, rawWeekStart)
        }

        val rawWeeklyUnits = item.get<String>(WEEKLY_FORECAST_UNITS_COLUMN) ?: EMPTY_UNITS_JSON
        val parsedUnits = runCatching { gson.fromJson<List<Double?>>(rawWeeklyUnits) }
        val weeklyUnits = parsedUnits.getOrNull()
            ?: return rejectRow(item, Outcome.MALFORMED_UNITS_JSON, rawWeeklyUnits, parsedUnits.exceptionOrNull())
        if (weeklyUnits.size !in FORECAST_WEEK_COUNT_RANGE) {
            return rejectRow(item, Outcome.WRONG_WEEK_COUNT, weeklyUnits.size)
        }
        val firstNullWeek = weeklyUnits.indexOfFirst { it == null }
        if (firstNullWeek >= 0) {
            return rejectRow(item, Outcome.NULL_WEEKLY_UNIT, firstNullWeek)
        }

        val rawAsOfWeek = item.get<String>(AS_OF_WEEK_COLUMN)
            ?: return rejectRow(item, Outcome.MISSING_AS_OF_WEEK)
        val asOfWeek = parseWeek(rawAsOfWeek)
            ?: return rejectRow(item, Outcome.MALFORMED_AS_OF_WEEK, rawAsOfWeek)

        val modelVersion = item.get<String>(MODEL_VERSION_COLUMN)
        OptionWeeklyDemandForecastDecodeMetric.record(Outcome.DECODED)
        ForecastAsOfAgeMetric.record(
            ageDays = ChronoUnit.DAYS.between(
                asOfWeek,
                LocalDate.ofInstant(clock.currentInstant(), ZoneOffset.UTC),
            ),
            modelVersion = modelVersion,
        )
        return OptionWeeklyDemandForecastPayload(
            weekStart = firstWeekStart.format(WEEK_DATE_FORMAT),
            weeklyUnits = weeklyUnits.filterNotNull(),
            asOfWeek = asOfWeek.format(WEEK_DATE_FORMAT),
            modelVersion = modelVersion.orEmpty(),
        )
    }

    /**
     * Writes [payload] back into DynamoDB columns.
     *
     * Only test fixtures reach this: catalogs reads the Data Science dump and never publishes to it.
     * It stays here rather than in the tests so both directions agree on one date format by
     * construction.
     */
    fun encodeDynamoAttributes(payload: OptionWeeklyDemandForecastPayload): Map<String, Any> {
        return buildMap {
            put(WEEKLY_FORECAST_UNITS_COLUMN, gson.toJson(payload.weeklyUnits))
            payload.weekStart?.let { put(WEEK_START_COLUMN, it) }
            payload.asOfWeek?.let { put(AS_OF_WEEK_COLUMN, it) }
            if (payload.modelVersion.isNotEmpty()) {
                put(MODEL_VERSION_COLUMN, payload.modelVersion)
            }
        }
    }

    /**
     * Rehydrates the domain type, or null for the cached absent-forecast sentinel.
     *
     * The dates are re-parsed rather than trusted because a payload can arrive from the cache,
     * having been written by an older deploy under an older contract.
     */
    fun toForecast(payload: OptionWeeklyDemandForecastPayload): OptionWeeklyDemandForecast? {
        val firstWeekStart = parseWeek(payload.weekStart) ?: return null
        val asOfWeek = parseWeek(payload.asOfWeek) ?: return null
        return OptionWeeklyDemandForecast(
            firstWeekStart = firstWeekStart,
            weeklyUnits = payload.weeklyUnits,
            asOfWeek = asOfWeek,
            modelVersion = payload.modelVersion,
        )
    }

    /**
     * Counts the rejection, samples it into the logs, and hands back the absent-forecast sentinel.
     *
     * Throttled per [outcome] rather than per row: a contract break is almost never one bad option,
     * it is the whole export in a new shape, and one example per reason per minute is enough to see
     * which column moved. [offendingValue] carries that example — the value that failed, or the
     * count or index that made the series wrong.
     */
    private fun rejectRow(
        item: DynamoDBItem,
        outcome: Outcome,
        offendingValue: Any? = null,
        cause: Throwable? = null,
    ): OptionWeeklyDemandForecastPayload {
        OptionWeeklyDemandForecastDecodeMetric.record(outcome)
        slowLogger.warn(
            "option-weekly-demand-forecast-${outcome.name.lowercase()}",
            cause,
            { "Discarded an option weekly demand forecast row that breaks the Data Science export contract" },
        ) {
            CustomLogDetails.metadata(
                buildMap {
                    put("outcome", outcome.name)
                    put("productOptionToken", item.primaryKey.partition.second)
                    offendingValue?.let { put("offendingValue", it) }
                },
            )
        }
        return ABSENT_FORECAST
    }

    private fun parseWeek(value: String?): LocalDate? {
        return value?.let { runCatching { LocalDate.parse(it, WEEK_DATE_FORMAT) }.getOrNull() }
    }
}

/**
 * The cached shape of a forecast row.
 *
 * The shared caching Gson that serializes a provider's value type has no `java.time` adapters, so
 * weeks are held as ISO-8601 strings rather than [LocalDate]. A null `weekStart` means "no usable
 * row" and is cached deliberately, so a miss does not re-hit DynamoDB on every read.
 */
internal data class OptionWeeklyDemandForecastPayload(
    val weekStart: String? = null,
    val weeklyUnits: List<Double> = listOf(),
    val asOfWeek: String? = null,
    val modelVersion: String = "",
)
