package com.faire.catalogs.pricing_parity.backfill

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val WINDOW_START = DateTime.parse("2026-08-01T00:00:00Z")
private val WINDOW_END = DateTime.parse("2026-08-08T00:00:00Z")
private val FIRST_INGESTION = DateTime.parse("2026-08-01T18:00:00Z")
private val LAST_INGESTION = DateTime.parse("2026-08-07T18:00:00Z")
private val FIRST_CAPTURE_AT = DateTime.parse("2026-08-01T19:00:00Z")
private val LAST_CAPTURE_AT = DateTime.parse("2026-08-07T17:00:00Z")
private val ACTION_DEADLINE_AT = DateTime.parse("2026-08-15T00:00:00Z")
private val COOLDOWN_STARTS_AT = DateTime.parse("2026-08-08T00:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCycleCsvReaderTest {

    private val cycleBrandToken = Token.generate<BRAND>()
    private val existingCycleToken = Token.generate<BRAND_PRICING_ISSUE_CYCLE>()

    @Test
    fun `validateHeader rejects a header with columns out of order`() {
        assertThatThrownBy {
            BrandPricingIssueCycleCsvReader.validateHeader("program,brand_token")
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `parse populates a closed cycle including token and metadata with commas`() {
        val row = BrandPricingIssueCycleCsvReader.parse(closedRow())!!

        with(row) {
            assertThat(cycleToken).isEqualTo(existingCycleToken)
            assertThat(brandToken).isEqualTo(cycleBrandToken)
            assertThat(program).isEqualTo(PricingProgram.MSRP_ENFORCEMENT)
            assertThat(windowStart).isEqualTo(WINDOW_START)
            assertThat(windowEnd).isEqualTo(WINDOW_END)
            assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.INVALIDATED)
            assertThat(cooldownStartsAt).isEqualTo(COOLDOWN_STARTS_AT)
            assertThat(actionDeadlineAt).isEqualTo(ACTION_DEADLINE_AT)
            assertThat(countAsViolation).isTrue()
            assertThat(firstIngestion).isEqualTo(FIRST_INGESTION)
            assertThat(lastIngestion).isEqualTo(LAST_INGESTION)
            assertThat(firstCaptureAt).isEqualTo(FIRST_CAPTURE_AT)
            assertThat(lastCaptureAt).isEqualTo(LAST_CAPTURE_AT)
            assertThat(audit).isEqualTo(
                mapOf(
                    "batchSeq" to "2",
                    "issues" to "473",
                    "closeReason" to "completed all expired",
                ),
            )
            assertThat(cooldownBlockExpiresAt).isNull()
        }
    }

    @Test
    fun `parse reads cooldown_block_expires_at from metadata and leaves it out of audit`() {
        val row = BrandPricingIssueCycleCsvReader.parse(
            closedRow(metadata = """{"batchSeq":"2","cooldown_block_expires_at":"2026-08-01T00:00:00Z"}"""),
        )!!

        assertThat(row.cooldownBlockExpiresAt).isEqualTo(WINDOW_START)
        assertThat(row.audit).isEqualTo(mapOf("batchSeq" to "2"))
    }

    @Test
    fun `parse populates an open cycle with blank nullable fields`() {
        val row = BrandPricingIssueCycleCsvReader.parse(openRow())!!

        with(row) {
            assertThat(cycleToken).isNull()
            assertThat(brandToken).isEqualTo(cycleBrandToken)
            assertThat(windowEnd).isNull()
            assertThat(closeReason).isNull()
            assertThat(cooldownStartsAt).isNull()
            assertThat(actionDeadlineAt).isNull()
            assertThat(countAsViolation).isFalse()
            assertThat(audit).isEmpty()
            assertThat(cooldownBlockExpiresAt).isNull()
        }
    }

    @Test
    fun `parse returns null for a malformed row`() {
        assertThat(BrandPricingIssueCycleCsvReader.parse(closedRow(brandToken = "not-a-brand"))).isNull()
        assertThat(BrandPricingIssueCycleCsvReader.parse(closedRow(metadata = "{not-json"))).isNull()
        assertThat(
            BrandPricingIssueCycleCsvReader.parse(closedRow(metadata = """{"cooldown_block_expires_at":"soon"}""")),
        ).isNull()
    }

    @Test
    fun `parseCycleTokenLine skips a token header and blank lines`() {
        assertThat(BrandPricingIssueCycleCsvReader.parseCycleTokenLine("token")).isNull()
        assertThat(BrandPricingIssueCycleCsvReader.parseCycleTokenLine("TOKEN")).isNull()
        assertThat(BrandPricingIssueCycleCsvReader.parseCycleTokenLine("")).isNull()
        assertThat(BrandPricingIssueCycleCsvReader.parseCycleTokenLine("   ")).isNull()
    }

    @Test
    fun `parseCycleTokenLine returns a cycle token and skips malformed lines`() {
        assertThat(BrandPricingIssueCycleCsvReader.parseCycleTokenLine(existingCycleToken.id))
            .isEqualTo(existingCycleToken)
        assertThat(BrandPricingIssueCycleCsvReader.parseCycleTokenLine("  ${existingCycleToken.id}  "))
            .isEqualTo(existingCycleToken)
        assertThat(BrandPricingIssueCycleCsvReader.parseCycleTokenLine("not-a-token")).isNull()
        assertThat(BrandPricingIssueCycleCsvReader.parseCycleTokenLine(cycleBrandToken.id)).isNull()
    }

    private fun closedRow(
        brandToken: String = cycleBrandToken.id,
        metadata: String = """{"batchSeq":"2","issues":"473","closeReason":"completed all expired"}""",
    ): String {
        return listOf(
            existingCycleToken.id,
            brandToken,
            PricingProgram.MSRP_ENFORCEMENT.name,
            "2026-08-01T00:00:00Z",
            "2026-08-08T00:00:00Z",
            BrandPricingIssueCycleCloseReason.INVALIDATED.name,
            "2026-08-08T00:00:00Z",
            "2026-08-15T00:00:00Z",
            "true",
            "2026-08-01T18:00:00Z",
            "2026-08-07T18:00:00Z",
            "2026-08-01T19:00:00Z",
            "2026-08-07T17:00:00Z",
            metadata,
        ).joinToString(",")
    }

    private fun openRow(): String {
        return listOf(
            "",
            cycleBrandToken.id,
            PricingProgram.MSRP_ENFORCEMENT.name,
            "2026-08-01T00:00:00Z",
            "",
            "",
            "",
            "",
            "",
            "2026-08-01T18:00:00Z",
            "2026-08-07T18:00:00Z",
            "2026-08-01T19:00:00Z",
            "2026-08-07T17:00:00Z",
            "",
        ).joinToString(",")
    }
}
