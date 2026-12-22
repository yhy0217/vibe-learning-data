@file:TagProductArea(ProductArea.PREORDERS)

package com.faire.catalogs.products.service

import com.faire.api.requireRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.validation.rules.EpochTimestampBounds
import com.faire.validation.rules.EpochTimestampValidator
import faire.validation.MaxEpochTimestampBytesOption
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import kotlin.reflect.full.findAnnotation

/**
 * Rejects preorder `expectedShipDate` values that the monolith cannot store (FD-354871).
 *
 * The catalogs CockroachDB source of truth accepts any epoch-millis instant, but the monolith replicates
 * `expectedShipDate` into a 4-byte MySQL `TIMESTAMP` column (1970-01-01 .. 2038-01-19). An out-of-range
 * value (e.g. a year-3036 typo) truncates on replication and poison-pills the product replication
 * consumer, so we surface a customer-facing 400 instead of failing downstream.
 *
 * This is invoked from [ProductOrderabilityCalculator] at the point it resolves the value that will be
 * written to the option (or product) `expectedShipDate` column. That is the single choke point every
 * ingress funnels through -- brand portal, the external-API/shop-integration RPC actions, and the bulk
 * editor -- and it is DB-storage-aware: it sees the exact value (after the shared preorder time
 * normalization) that replicates, so an update mask that "specifies all fields" or a product-level value
 * that propagates down to the option are all covered without re-deriving that logic here.
 *
 * It only validates when the resolved value differs from the currently-stored value. An unchanged value --
 * an already-poisoned one that `InternalProductManager` merges back into the body, or a stale value on an
 * option being switched to IMMEDIATE where the calculator discards it -- passes untouched, so a benign
 * update is never turned into a 400 before the backfill clamps the row. Any genuinely new out-of-range
 * value is rejected regardless of the request's update mask or source.
 *
 * The bound is not reimplemented: this reuses the framework's per-field [EpochTimestampValidator], with the
 * byte width read from the field's own `(faire.validation.maxEpochTimestampBytes)` annotation, so the proto
 * stays the single source of truth and this tracks it automatically if catalogs later adopts the framework
 * wholesale.
 */
internal object ExpectedShipDateStorageValidator {
    private const val EXPECTED_SHIP_DATE_FIELD = "expectedShipDate"

    val maxBytes = requireNotNull(
        BrandProductOptionUpdate::expectedShipDate.findAnnotation<MaxEpochTimestampBytesOption>(),
    ) {
        "BrandProductOptionUpdate.$EXPECTED_SHIP_DATE_FIELD must carry (faire.validation.maxEpochTimestampBytes)"
    }.value

    private val validator = EpochTimestampValidator(maxBytes = maxBytes)

    // Human-readable bound for the customer-facing 400; derived from the same annotation so it never drifts.
    private val storableRange =
        "${utcDate(EpochTimestampBounds.MIN_EPOCH_MILLIS)} and ${utcDate(EpochTimestampBounds.maxEpochMillis(maxBytes))}"

    /**
     * Validates [newMillis] -- the `expectedShipDate` about to be persisted -- but only when it differs from
     * [storedMillis]. An unchanged value passes untouched (see the class doc) so re-hydrated or discarded
     * values never turn a benign update into a 400; a genuinely new out-of-range value throws a 400.
     */
    fun requireStorableExpectedShipDate(newMillis: Long?, storedMillis: Long?) {
        if (newMillis == storedMillis) return
        requireRequest(validator.validate(newMillis, EXPECTED_SHIP_DATE_FIELD) == null) {
            "$EXPECTED_SHIP_DATE_FIELD must be between $storableRange."
        }
    }

    private fun utcDate(epochMillis: Long): String = DateTime(epochMillis, DateTimeZone.UTC).toString("yyyy-MM-dd")
}
