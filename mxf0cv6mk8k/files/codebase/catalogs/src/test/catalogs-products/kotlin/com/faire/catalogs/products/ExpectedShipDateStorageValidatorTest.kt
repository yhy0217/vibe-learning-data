package com.faire.catalogs.products

import com.faire.api.BadRequestException
import com.faire.catalogs.products.service.ExpectedShipDateStorageValidator.requireStorableExpectedShipDate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.validation.rules.EpochTimestampBounds
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

// Mirrors ExpectedShipDateStorageValidator: the monolith stores expectedShipDate in a 4-byte MySQL TIMESTAMP.
private const val EXPECTED_SHIP_DATE_TIMESTAMP_BYTES = 4

// 3036-09-07T12:59:59Z — the value that poison-pilled MySQL replication in FD-354871.
private const val YEAR_3036_MILLIS = 33_661_313_999_000L

// 0027-02-15T12:59:59Z — the sibling malformed record: a negative epoch MySQL `TIMESTAMP` cannot store.
private const val YEAR_0027_MILLIS = -61_311_207_601_000L

@TagProductArea(ProductArea.PREORDERS)
internal class ExpectedShipDateStorageValidatorTest {
    private val maxStorableMillis = EpochTimestampBounds.maxEpochMillis(EXPECTED_SHIP_DATE_TIMESTAMP_BYTES)

    @Test
    fun `rejects a newly set date above the storable ceiling`() {
        assertThatThrownBy { requireStorableExpectedShipDate(YEAR_3036_MILLIS, storedMillis = null) }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("expectedShipDate")
    }

    @Test
    fun `rejects a newly set pre-epoch date`() {
        assertThatThrownBy { requireStorableExpectedShipDate(YEAR_0027_MILLIS, storedMillis = null) }
            .isInstanceOf(BadRequestException::class.java)
    }

    @Test
    fun `rejects the first milli past the ceiling`() {
        assertThatThrownBy { requireStorableExpectedShipDate(maxStorableMillis + 1, storedMillis = null) }
            .isInstanceOf(BadRequestException::class.java)
    }

    @Test
    fun `rejects the first milli before the epoch`() {
        assertThatThrownBy {
            requireStorableExpectedShipDate(EpochTimestampBounds.MIN_EPOCH_MILLIS - 1, storedMillis = null)
        }.isInstanceOf(BadRequestException::class.java)
    }

    @Test
    fun `accepts the storable boundaries`() {
        assertThatCode { requireStorableExpectedShipDate(EpochTimestampBounds.MIN_EPOCH_MILLIS, storedMillis = null) }
            .doesNotThrowAnyException()
        assertThatCode { requireStorableExpectedShipDate(maxStorableMillis, storedMillis = null) }
            .doesNotThrowAnyException()
    }

    @Test
    fun `accepts clearing an already-poisoned value to null`() {
        assertThatCode { requireStorableExpectedShipDate(newMillis = null, storedMillis = YEAR_3036_MILLIS) }
            .doesNotThrowAnyException()
    }

    @Test
    fun `skips an unchanged out-of-range value`() {
        // The re-hydrated / not-modified case: the stored poison is left as-is until the backfill clamps it.
        assertThatCode { requireStorableExpectedShipDate(YEAR_3036_MILLIS, storedMillis = YEAR_3036_MILLIS) }
            .doesNotThrowAnyException()
    }

    @Test
    fun `rejects changing a poisoned value to a different out-of-range value`() {
        assertThatThrownBy { requireStorableExpectedShipDate(YEAR_0027_MILLIS, storedMillis = YEAR_3036_MILLIS) }
            .isInstanceOf(BadRequestException::class.java)
    }

    @Test
    fun `accepts changing a poisoned value to an in-range value`() {
        assertThatCode { requireStorableExpectedShipDate(maxStorableMillis, storedMillis = YEAR_3036_MILLIS) }
            .doesNotThrowAnyException()
    }
}
