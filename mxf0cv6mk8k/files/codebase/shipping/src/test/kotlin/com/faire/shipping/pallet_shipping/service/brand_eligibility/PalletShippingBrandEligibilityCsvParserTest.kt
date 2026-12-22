package com.faire.shipping.pallet_shipping.service.brand_eligibility

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.csv.rows.NonEmptyRowSequence
import com.faire.csv.rows.ParsedRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityCsvParserTest {
    @Test
    fun `parses valid CSV with eligible brand`() {
        val results = parse(
            """
            brand_token,eligible_for_pallet_shipping
            b_abc123,true
            """,
        )

        assertThat(results).hasSize(1)
        assertParsedRow(results[0], "b_abc123", eligible = true)
    }

    @Test
    fun `parses valid CSV with non-eligible brand`() {
        val results = parse(
            """
            brand_token,eligible_for_pallet_shipping
            b_xyz789,false
            """,
        )

        assertThat(results).hasSize(1)
        assertParsedRow(results[0], "b_xyz789", eligible = false)
    }

    @Test
    fun `parses CSV with multiple brands`() {
        val results = parse(
            """
            brand_token,eligible_for_pallet_shipping
            b_brand1,true
            b_brand2,false
            b_brand3,true
            """,
        )

        assertThat(results).satisfiesExactly(
            { assertParsedRow(it, "b_brand1", eligible = true) },
            { assertParsedRow(it, "b_brand2", eligible = false) },
            { assertParsedRow(it, "b_brand3", eligible = true) },
        )
    }

    @Test
    fun `rejects CSV with missing brand_token column`() {
        val results = parse(
            """
            eligible_for_pallet_shipping
            true
            """,
        )

        assertThat(results).hasSize(1)
        assertThat(failureErrors(results[0]))
            .anySatisfy { assertThat(it).contains("brand_token", "required") }
    }

    @Test
    fun `rejects CSV with missing eligible_for_pallet_shipping column`() {
        val results = parse(
            """
            brand_token
            b_abc123
            """,
        )

        assertThat(results).hasSize(1)
        assertThat(failureErrors(results[0]))
            .anySatisfy { assertThat(it).contains("eligible_for_pallet_shipping", "required") }
    }

    @Test
    fun `rejects row with blank brand_token`() {
        val results = parse(
            """
            brand_token,eligible_for_pallet_shipping
            ,true
            """,
        )

        assertThat(results).hasSize(1)
        assertThat(failureErrors(results[0]))
            .anySatisfy { assertThat(it).contains("brand_token is blank") }
    }

    @Test
    fun `rejects row with blank eligible_for_pallet_shipping`() {
        val results = parse(
            """
            brand_token,eligible_for_pallet_shipping
            b_abc123,
            """,
        )

        assertThat(results).hasSize(1)
        assertThat(failureErrors(results[0]))
            .anySatisfy { assertThat(it).contains("eligible_for_pallet_shipping is blank") }
    }

    @Test
    fun `ignores additional columns like updated_at and created_at`() {
        val results = parse(
            """
            brand_token,eligible_for_pallet_shipping,updated_at,created_at
            b_abc123,true,2026-01-01T00:00:00Z,2025-06-15T12:00:00Z
            b_xyz789,false,2026-03-15T08:30:00Z,2025-09-20T16:45:00Z
            """,
        )

        assertThat(results).satisfiesExactly(
            { assertParsedRow(it, "b_abc123", eligible = true) },
            { assertParsedRow(it, "b_xyz789", eligible = false) },
        )
    }

    @Test
    fun `rejects row with invalid boolean value`() {
        val results = parse(
            """
            brand_token,eligible_for_pallet_shipping
            b_abc123,maybe
            """,
        )

        assertThat(results).hasSize(1)
        assertThat(failureErrors(results[0]))
            .anySatisfy { assertThat(it).contains("must be 'true' or 'false'", "maybe") }
    }

    private fun assertParsedRow(
        result: CsvResult<ParsedRow<PalletShippingBrandEligibilityData>, List<String>>,
        brandToken: String,
        eligible: Boolean,
    ) {
        assertThat(result).isInstanceOf(CsvResult.Success::class.java)
        with((result as CsvResult.Success).value.data) {
            assertThat(this.brandToken.id).isEqualTo(brandToken)
            assertThat(eligibleForPalletShipping).isEqualTo(eligible)
        }
    }

    private fun failureErrors(result: CsvResult<ParsedRow<PalletShippingBrandEligibilityData>, List<String>>): List<String> {
        assertThat(result).isInstanceOf(CsvResult.Failure::class.java)
        return (result as CsvResult.Failure).error
    }

    private fun parse(csv: String): List<CsvResult<ParsedRow<PalletShippingBrandEligibilityData>, List<String>>> {
        return PalletShippingBrandEligibilityCsvParser(
            NonEmptyRowSequence(
                csv.trimIndent().lines()
                    .map { it.split(",").toTypedArray() }
                    .iterator(),
            ),
        ).parse().toList()
    }
}
