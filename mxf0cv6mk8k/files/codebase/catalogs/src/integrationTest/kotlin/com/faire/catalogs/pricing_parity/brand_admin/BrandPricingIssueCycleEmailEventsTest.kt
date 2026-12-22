package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.GetBrandPricingIssueCycleAction
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendsTableDef
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.env.Env
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.pricing_parity.admin.CycleEvent
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Runs against real DynamoDB, since the fake can't evaluate the `list_append` writes that record email sends. */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCycleEmailEventsTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(Modules.override(TestCatalogsAppModule).with(FakeAmazonDynamoDbModule(useRealDynamo = true)))
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var msrpEmailSendTrackingService: MsrpEmailSendTrackingService

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    private lateinit var brand: BrandEvent
    private lateinit var admin: AdminUserTester
    private lateinit var now: DateTime

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTable(
            MsrpEmailSendsTableDef.entry.getTableName(env),
            MsrpEmailSendsTableDef.entry.getKeySchema(),
        )
        brand = serviceEventFixture.createBrand()
        admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS))
        now = clock.currentDateTime().withMillisOfSecond(0)
    }

    @Test
    fun `shows the cycle's enforcement emails, leaving out ones sent outside its window`() {
        val windowStart = now.minusDays(10)
        val windowEnd = now.minusDays(2)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            windowEnd = windowEnd,
            actionDeadlineAt = now.minusDays(3),
        )
        val outreachAt = windowStart.plusHours(1)
        val reminderAt = windowStart.plusDays(4)
        stampSend(MsrpEmailType.ENFORCEMENT_OUTREACH, windowStart.minusDays(30))
        stampSend(MsrpEmailType.ENFORCEMENT_OUTREACH, outreachAt)
        stampSend(MsrpEmailType.ENFORCEMENT_REMINDER_FIRST, reminderAt)
        stampSend(MsrpEmailType.ENFORCEMENT_RECURRING_REMINDER, now)
        stampSend(MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED, windowStart.plusDays(1))

        val events = admin.action<GetBrandPricingIssueCycleAction>()
            .getBrandPricingIssueCycle(brandToken = brand.token, cycleToken = cycleToken)
            .events

        assertThat(events.map { it.type to it.occurredAt }).containsExactly(
            CycleEvent.Type.CYCLE_OPENED to windowStart.millis,
            CycleEvent.Type.DEADLINE_SET to outreachAt.millis,
            CycleEvent.Type.OUTREACH_EMAIL_SENT to outreachAt.millis,
            CycleEvent.Type.REMINDER_EMAIL_SENT to reminderAt.millis,
            CycleEvent.Type.CYCLE_CLOSED to windowEnd.millis,
        )
    }

    private fun stampSend(emailType: MsrpEmailType, sentAt: DateTime) {
        msrpEmailSendTrackingService.stampSend(brand.token, emailType, sentAt)
    }
}
