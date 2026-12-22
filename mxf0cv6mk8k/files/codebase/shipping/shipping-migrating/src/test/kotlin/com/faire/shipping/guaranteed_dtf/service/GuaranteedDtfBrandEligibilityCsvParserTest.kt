package com.faire.shipping.guaranteed_dtf.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.csv.rows.NonEmptyRowSequence
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class GuaranteedDtfBrandEligibilityCsvParserTest {
    @Test
    fun `parses valid CSV with eligible brand`() {
        val csv = """
            brand_token,eligible_for_upfront_dtf
            b_abc123,true
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(1, results.size)
        val firstResult = results[0]
        assertTrue(firstResult is CsvResult.Success)
        val data = (firstResult as CsvResult.Success).value.data
        assertEquals("b_abc123", data.brandToken.id)
        assertTrue(data.eligibleForUpfrontDtf)
    }

    @Test
    fun `parses valid CSV with non-eligible brand`() {
        val csv = """
            brand_token,eligible_for_upfront_dtf
            b_xyz789,false
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(1, results.size)
        val data = (results[0] as CsvResult.Success).value.data
        assertEquals("b_xyz789", data.brandToken.id)
        assertFalse(data.eligibleForUpfrontDtf)
    }

    @Test
    fun `parses CSV with multiple brands`() {
        val csv = """
            brand_token,eligible_for_upfront_dtf
            b_brand1,true
            b_brand2,false
            b_brand3,true
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(3, results.size)
        for (result in results) {
            assertTrue(result is CsvResult.Success)
        }

        val data0 = (results[0] as CsvResult.Success).value.data
        assertEquals("b_brand1", data0.brandToken.id)
        assertTrue(data0.eligibleForUpfrontDtf)

        val data1 = (results[1] as CsvResult.Success).value.data
        assertEquals("b_brand2", data1.brandToken.id)
        assertFalse(data1.eligibleForUpfrontDtf)

        val data2 = (results[2] as CsvResult.Success).value.data
        assertEquals("b_brand3", data2.brandToken.id)
        assertTrue(data2.eligibleForUpfrontDtf)
    }

    @Test
    fun `rejects CSV with missing brand_token column`() {
        val csv = """
            eligible_for_upfront_dtf
            true
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(1, results.size)
        assertTrue(results[0] is CsvResult.Failure)
        val errors = (results[0] as CsvResult.Failure).error
        assertTrue(errors.any { it.contains("brand_token") && it.contains("required") })
    }

    @Test
    fun `rejects CSV with missing eligible_for_upfront_dtf column`() {
        val csv = """
            brand_token
            b_abc123
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(1, results.size)
        assertTrue(results[0] is CsvResult.Failure)
        val errors = (results[0] as CsvResult.Failure).error
        assertTrue(errors.any { it.contains("eligible_for_upfront_dtf") && it.contains("required") })
    }

    @Test
    fun `rejects row with blank brand_token`() {
        val csv = """
            brand_token,eligible_for_upfront_dtf
            ,true
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(1, results.size)
        assertTrue(results[0] is CsvResult.Failure)
        val errors = (results[0] as CsvResult.Failure).error
        assertTrue(errors.any { it.contains("brand_token is blank") })
    }

    @Test
    fun `rejects row with blank eligible_for_upfront_dtf`() {
        val csv = """
            brand_token,eligible_for_upfront_dtf
            b_abc123,
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(1, results.size)
        assertTrue(results[0] is CsvResult.Failure)
        val errors = (results[0] as CsvResult.Failure).error
        assertTrue(errors.any { it.contains("eligible_for_upfront_dtf is blank") })
    }

    @Test
    fun `ignores additional columns like updated_at and created_at`() {
        val csv = """
            brand_token,eligible_for_upfront_dtf,updated_at,created_at
            b_abc123,true,2026-01-01T00:00:00Z,2025-06-15T12:00:00Z
            b_xyz789,false,2026-03-15T08:30:00Z,2025-09-20T16:45:00Z
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(2, results.size)
        for (result in results) {
            assertTrue(result is CsvResult.Success)
        }

        val data0 = (results[0] as CsvResult.Success).value.data
        assertEquals("b_abc123", data0.brandToken.id)
        assertTrue(data0.eligibleForUpfrontDtf)

        val data1 = (results[1] as CsvResult.Success).value.data
        assertEquals("b_xyz789", data1.brandToken.id)
        assertFalse(data1.eligibleForUpfrontDtf)
    }

    @Test
    fun `rejects row with invalid boolean value`() {
        val csv = """
            brand_token,eligible_for_upfront_dtf
            b_abc123,maybe
        """.trimIndent()

        val results = parseCsv(csv).parse().toList()

        assertEquals(1, results.size)
        assertTrue(results[0] is CsvResult.Failure)
        val errors = (results[0] as CsvResult.Failure).error
        assertTrue(errors.any { it.contains("must be 'true' or 'false'") && it.contains("maybe") })
    }

    private fun parseCsv(csv: String): GuaranteedDtfBrandEligibilityCsvParser =
        GuaranteedDtfBrandEligibilityCsvParser(
            NonEmptyRowSequence(
                csv.lines()
                    .map { it.split(",").toTypedArray() }
                    .iterator(),
            ),
        )
}
