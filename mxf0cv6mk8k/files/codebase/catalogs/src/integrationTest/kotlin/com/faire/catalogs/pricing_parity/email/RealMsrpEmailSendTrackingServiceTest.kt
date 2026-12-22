package com.faire.catalogs.pricing_parity.email

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendsTableDef
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Runs against real DynamoDB rather than [com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient], which cannot
 * evaluate the `list_append` update expression that every write in this service depends on.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RealMsrpEmailSendTrackingServiceTest {

    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(
        FakeAmazonDynamoDbModule(useRealDynamo = true),
    )

    @Inject
    private lateinit var msrpEmailSendTrackingService: MsrpEmailSendTrackingService

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun recreateTable() {
        dynamoDBTableFactory.recreateTable(
            MsrpEmailSendsTableDef.entry.getTableName(env),
            MsrpEmailSendsTableDef.entry.getKeySchema(),
        )
    }

    @Test
    fun `brand has never been emailed - returns null`() {
        val lastSentAt = msrpEmailSendTrackingService.getLastSentAt(
            brandToken,
            MsrpEmailType.ENFORCEMENT_OUTREACH,
        )

        assertThat(lastSentAt).isNull()
    }

    @Test
    fun `stamped send is read back at the same instant`() {
        val sentAt = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, sentAt)

        val lastSentAt = msrpEmailSendTrackingService.getLastSentAt(
            brandToken,
            MsrpEmailType.ENFORCEMENT_OUTREACH,
        )
        assertThat(lastSentAt).isEqualTo(sentAt)
    }

    @Test
    fun `repeat sends accumulate and the most recent one is returned`() {
        val firstSentAt = DateTime(2026, 1, 1, 9, 0, 0, DateTimeZone.UTC)
        val secondSentAt = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, firstSentAt)
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, secondSentAt)

        val lastSentAt = msrpEmailSendTrackingService.getLastSentAt(
            brandToken,
            MsrpEmailType.ENFORCEMENT_OUTREACH,
        )
        assertThat(lastSentAt).isEqualTo(secondSentAt)
    }

    @Test
    fun `stamping one email type leaves the other types on the same brand intact`() {
        val outreachSentAt = DateTime(2026, 1, 1, 9, 0, 0, DateTimeZone.UTC)
        val reminderSentAt = DateTime(2026, 3, 1, 9, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, outreachSentAt)
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST, reminderSentAt)

        assertThat(msrpEmailSendTrackingService.getLastSentAt(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH))
            .isEqualTo(outreachSentAt)
        assertThat(msrpEmailSendTrackingService.getLastSentAt(brandToken, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST))
            .isEqualTo(reminderSentAt)
    }

    @Test
    fun `sends are tracked per brand`() {
        val otherBrandToken = Token.generate<BRAND>()
        val sentAt = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, sentAt)

        val lastSentAt = msrpEmailSendTrackingService.getLastSentAt(
            otherBrandToken,
            MsrpEmailType.ENFORCEMENT_OUTREACH,
        )
        assertThat(lastSentAt).isNull()
    }

    @Test
    fun `batch read returns the most recent send per brand and omits brands never sent`() {
        val otherBrandToken = Token.generate<BRAND>()
        val neverSentBrandToken = Token.generate<BRAND>()
        val firstSentAt = DateTime(2026, 1, 1, 9, 0, 0, DateTimeZone.UTC)
        val secondSentAt = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)
        val otherSentAt = DateTime(2026, 3, 1, 9, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, firstSentAt)
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, secondSentAt)
        msrpEmailSendTrackingService.stampSend(otherBrandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, otherSentAt)

        val lastSentAtByBrand = msrpEmailSendTrackingService.getLastSentAtByBrand(
            setOf(brandToken, otherBrandToken, neverSentBrandToken),
            MsrpEmailType.ENFORCEMENT_OUTREACH,
        )

        assertThat(lastSentAtByBrand).containsOnly(
            entry(brandToken, secondSentAt),
            entry(otherBrandToken, otherSentAt),
        )
    }

    @Test
    fun `batch read is scoped to the requested email type`() {
        val sentAt = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, sentAt)

        val lastSentAtByBrand = msrpEmailSendTrackingService.getLastSentAtByBrand(
            setOf(brandToken),
            MsrpEmailType.ENFORCEMENT_REMINDER_FIRST,
        )

        assertThat(lastSentAtByBrand).isEmpty()
    }

    @Test
    fun `window search still matches an earlier send after the brand was emailed again`() {
        val outreachDay = DateTime(2026, 1, 1, 9, 0, 0, DateTimeZone.UTC)
        val laterOutreach = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, outreachDay)
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, laterOutreach)

        val matched = msrpEmailSendTrackingService.findBrandTokensSentBetween(
            setOf(brandToken),
            MsrpEmailType.ENFORCEMENT_OUTREACH,
            startInclusive = outreachDay.withTimeAtStartOfDay(),
            endExclusive = outreachDay.withTimeAtStartOfDay().plusDays(1),
        )

        assertThat(matched).containsExactly(brandToken)
    }

    @Test
    fun `window search treats the start as inclusive and the end as exclusive`() {
        val sentAt = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, sentAt)

        val matchingStart = msrpEmailSendTrackingService.findBrandTokensSentBetween(
            setOf(brandToken),
            MsrpEmailType.ENFORCEMENT_OUTREACH,
            startInclusive = sentAt,
            endExclusive = sentAt.plusMillis(1),
        )
        val matchingEnd = msrpEmailSendTrackingService.findBrandTokensSentBetween(
            setOf(brandToken),
            MsrpEmailType.ENFORCEMENT_OUTREACH,
            startInclusive = sentAt.minusDays(1),
            endExclusive = sentAt,
        )

        assertThat(matchingStart).containsExactly(brandToken)
        assertThat(matchingEnd).isEmpty()
    }

    @Test
    fun `batch reads on an empty brand set return empty results`() {
        assertThat(
            msrpEmailSendTrackingService.getLastSentAtByBrand(setOf(), MsrpEmailType.ENFORCEMENT_OUTREACH),
        ).isEmpty()
        assertThat(
            msrpEmailSendTrackingService.findBrandTokensSentBetween(
                brandTokens = setOf(),
                emailType = MsrpEmailType.ENFORCEMENT_OUTREACH,
                startInclusive = DateTime(2026, 1, 1, 0, 0, 0, DateTimeZone.UTC),
                endExclusive = DateTime(2026, 6, 1, 0, 0, 0, DateTimeZone.UTC),
            ),
        ).isEmpty()
    }

    @Test
    fun `sent info fetches multiple email types for a brand in a single call`() {
        val outreachSentAt = DateTime(2026, 1, 1, 9, 0, 0, DateTimeZone.UTC)
        val reminderSentAt = DateTime(2026, 3, 1, 9, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, outreachSentAt)
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST, reminderSentAt)

        val sentInfoByBrand = msrpEmailSendTrackingService.getSentInfoByBrand(
            setOf(brandToken),
            setOf(MsrpEmailType.ENFORCEMENT_OUTREACH, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST),
        )

        val sentInfo = sentInfoByBrand.getValue(brandToken)
        assertThat(sentInfo.getLastSentAt(MsrpEmailType.ENFORCEMENT_OUTREACH)).isEqualTo(outreachSentAt)
        assertThat(sentInfo.getLastSentAt(MsrpEmailType.ENFORCEMENT_REMINDER_FIRST)).isEqualTo(reminderSentAt)
    }

    @Test
    fun `sent info omits brands with no send recorded for any requested email type`() {
        val otherBrandToken = Token.generate<BRAND>()
        msrpEmailSendTrackingService.stampSend(
            brandToken,
            MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED,
            DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC),
        )

        val sentInfoByBrand = msrpEmailSendTrackingService.getSentInfoByBrand(
            setOf(brandToken, otherBrandToken),
            setOf(MsrpEmailType.ENFORCEMENT_OUTREACH, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST),
        )

        assertThat(sentInfoByBrand).isEmpty()
    }

    @Test
    fun `sent info returns the most recent send per type when a type was sent multiple times`() {
        val firstSentAt = DateTime(2026, 1, 1, 9, 0, 0, DateTimeZone.UTC)
        val secondSentAt = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, firstSentAt)
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, secondSentAt)

        val sentInfoByBrand = msrpEmailSendTrackingService.getSentInfoByBrand(
            setOf(brandToken),
            setOf(MsrpEmailType.ENFORCEMENT_OUTREACH),
        )

        assertThat(sentInfoByBrand.getValue(brandToken).getLastSentAt(MsrpEmailType.ENFORCEMENT_OUTREACH))
            .isEqualTo(secondSentAt)
    }

    @Test
    fun `sent info fetches multiple brands in a single call and omits brands never sent`() {
        val otherBrandToken = Token.generate<BRAND>()
        val neverSentBrandToken = Token.generate<BRAND>()
        val outreachSentAt = DateTime(2026, 1, 1, 9, 0, 0, DateTimeZone.UTC)
        val otherOutreachSentAt = DateTime(2026, 2, 1, 9, 0, 0, DateTimeZone.UTC)
        val reminderSentAt = DateTime(2026, 3, 1, 9, 0, 0, DateTimeZone.UTC)

        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, outreachSentAt)
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST, reminderSentAt)
        msrpEmailSendTrackingService.stampSend(otherBrandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, otherOutreachSentAt)

        val sentInfoByBrand = msrpEmailSendTrackingService.getSentInfoByBrand(
            setOf(brandToken, otherBrandToken, neverSentBrandToken),
            setOf(MsrpEmailType.ENFORCEMENT_OUTREACH, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST),
        )

        assertThat(sentInfoByBrand.keys).containsExactlyInAnyOrder(brandToken, otherBrandToken)
        assertThat(sentInfoByBrand.getValue(brandToken).getLastSentAt(MsrpEmailType.ENFORCEMENT_OUTREACH))
            .isEqualTo(outreachSentAt)
        assertThat(sentInfoByBrand.getValue(brandToken).getLastSentAt(MsrpEmailType.ENFORCEMENT_REMINDER_FIRST))
            .isEqualTo(reminderSentAt)
        assertThat(sentInfoByBrand.getValue(otherBrandToken).getLastSentAt(MsrpEmailType.ENFORCEMENT_OUTREACH))
            .isEqualTo(otherOutreachSentAt)
        assertThat(sentInfoByBrand.getValue(otherBrandToken).getLastSentAt(MsrpEmailType.ENFORCEMENT_REMINDER_FIRST))
            .isNull()
    }

    @Test
    fun `sent info on an empty brand set or empty email type set returns empty results`() {
        msrpEmailSendTrackingService.stampSend(
            brandToken,
            MsrpEmailType.ENFORCEMENT_OUTREACH,
            DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC),
        )

        assertThat(
            msrpEmailSendTrackingService.getSentInfoByBrand(setOf(), setOf(MsrpEmailType.ENFORCEMENT_OUTREACH)),
        ).isEmpty()
        assertThat(
            msrpEmailSendTrackingService.getSentInfoByBrand(setOf(brandToken), setOf()),
        ).isEmpty()
    }
}
