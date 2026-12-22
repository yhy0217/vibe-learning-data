package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.SHOW
import com.faire.alert_banner.EgregiousPricingAlertBannerData
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtension
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.queries.BrandPricingIssueDeadlineExtensionQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineFetcher
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineService
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.USER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val REASON = "Brand is waiting on a supplier price list"
private const val RESOLUTION_DEADLINE_DAYS = 8
private const val EXEMPTION_DAYS = 30

private val ACTOR_USER_TOKEN = Token.generate<USER>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementDeadlineServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: PricingEnforcementDeadlineService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    private lateinit var brandToken: Token<BRAND>
    private lateinit var now: DateTime
    private lateinit var readyForActionsAt: DateTime
    private lateinit var originalDeadlineAt: DateTime

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        now = clock.currentDateTime().withMillisOfSecond(0)
        readyForActionsAt = now.minusDays(1)
        originalDeadlineAt = readyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS)
    }

    @Test
    fun `extending a stored MSRP deadline moves the cycle deadline and records the grant`() {
        val cycleToken = createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)
        val requestedDeadlineAt = now.plusDays(14).withMillisOfSecond(999)

        extend(requestedDeadlineAt)

        val expectedDeadlineAt = requestedDeadlineAt.withMillisOfSecond(0)
        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(expectedDeadlineAt)
        assertThat(extensions(cycleToken)).containsExactly(
            extensionRow(MSRP_ENFORCEMENT, previousDeadlineAt = originalDeadlineAt, newDeadlineAt = expectedDeadlineAt),
        )
    }

    @Test
    fun `extending moves the open-cycle cooldown block to the new deadline and keeps a non-matching exemption`() {
        val cycleToken = createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)
        val exemptionExpiresAt = now.plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(WSP_ENFORCEMENT to exemptionExpiresAt))
        storeOpenCycleBlock(cycleToken, blockExpiresAt = originalDeadlineAt)
        assertThat(cooldownExpirations()).isEqualTo(
            expirationsForAllPrograms(originalDeadlineAt) + (WSP_ENFORCEMENT to exemptionExpiresAt),
        )
        val requestedDeadlineAt = now.plusDays(14)

        extend(requestedDeadlineAt)

        assertThat(cooldownBlockExpiresAt(cycleToken)).isEqualTo(requestedDeadlineAt)
        assertThat(cooldownExpirations()).isEqualTo(
            expirationsForAllPrograms(requestedDeadlineAt) + (WSP_ENFORCEMENT to exemptionExpiresAt),
        )
    }

    @Test
    fun `the first grant on an unstamped Amazon cycle records the derived deadline and stamps the cycle`() {
        val cycleToken = createOpenCycleWithStampedIssue(AMAZON_ENFORCEMENT, actionDeadlineAt = null)
        val requestedDeadlineAt = now.plusDays(14)

        extend(requestedDeadlineAt)

        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(requestedDeadlineAt)
        assertThat(extensions(cycleToken)).containsExactly(
            extensionRow(AMAZON_ENFORCEMENT, previousDeadlineAt = originalDeadlineAt, newDeadlineAt = requestedDeadlineAt),
        )
    }

    @Test
    fun `a later grant records the previous grant and can shorten back to the original deadline`() {
        val cycleToken = createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)
        val extendedDeadlineAt = now.plusDays(14)
        extend(extendedDeadlineAt)
        clock.advance(1, TimeUnit.MINUTES)

        extend(originalDeadlineAt)

        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(originalDeadlineAt)
        assertThat(extensions(cycleToken)).containsExactly(
            extensionRow(MSRP_ENFORCEMENT, previousDeadlineAt = extendedDeadlineAt, newDeadlineAt = originalDeadlineAt),
            extensionRow(MSRP_ENFORCEMENT, previousDeadlineAt = originalDeadlineAt, newDeadlineAt = extendedDeadlineAt),
        )
    }

    @Test
    fun `shortening below the original deadline is rejected without writing`() {
        val cycleToken = createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)
        val extendedDeadlineAt = now.plusDays(14)
        extend(extendedDeadlineAt)
        clock.advance(1, TimeUnit.MINUTES)

        assertThatThrownBy {
            extend(originalDeadlineAt.minusDays(1))
        }.isBadRequest("The new deadline can't be earlier than the original deadline")

        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(extendedDeadlineAt)
        assertThat(extensions(cycleToken)).hasSize(1)
    }

    @Test
    fun `the original-deadline floor comes from the oldest extension even past the history limit`() {
        val currentDeadlineAt = now.plusDays(20)
        val cycleToken = createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = currentDeadlineAt)
        val laterGrantDeadlines = (1..PricingEnforcementDeadlineFetcher.MAX_EXTENSIONS_PER_CYCLE).map { hours ->
            originalDeadlineAt.plusHours(hours)
        }
        createExtensionHistory(cycleToken, listOf(originalDeadlineAt) + laterGrantDeadlines + currentDeadlineAt)

        extend(originalDeadlineAt)

        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(originalDeadlineAt)
        assertThat(extensions(cycleToken).first()).isEqualTo(
            extensionRow(MSRP_ENFORCEMENT, previousDeadlineAt = currentDeadlineAt, newDeadlineAt = originalDeadlineAt),
        )
    }

    @Test
    fun `requesting the current deadline again writes no audit row`() {
        val cycleToken = createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)
        val extendedDeadlineAt = now.plusDays(14)
        extend(extendedDeadlineAt)
        clock.advance(1, TimeUnit.MINUTES)

        extend(extendedDeadlineAt)

        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(extendedDeadlineAt)
        assertThat(extensions(cycleToken)).hasSize(1)
    }

    @Test
    fun `extending is rejected while deadline extensions are disabled`() {
        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019, false)
        val cycleToken = createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)

        assertThatThrownBy {
            extend(now.plusDays(14))
        }.isBadRequest("Deadline changes are turned off")

        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(originalDeadlineAt)
        assertThat(extensions(cycleToken)).isEmpty()
    }

    @Test
    fun `extending is rejected while stored deadlines are disabled`() {
        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013, false)
        val cycleToken = createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)

        assertThatThrownBy {
            extend(now.plusDays(14))
        }.isBadRequest("Deadline changes are off until stored enforcement deadlines are enabled")

        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(originalDeadlineAt)
        assertThat(extensions(cycleToken)).isEmpty()
    }

    @Test
    fun `extending is rejected without an open cycle`() {
        createStampedPendingIssue(readyForActionsAt)

        assertThatThrownBy {
            extend(now.plusDays(14))
        }.isNotFound("The brand has no open MSRP or Amazon enforcement cycle")
    }

    @Test
    fun `extending is rejected for an open WSP cycle`() {
        val cycleToken = createOpenCycleWithStampedIssue(WSP_ENFORCEMENT, actionDeadlineAt = null)

        assertThatThrownBy {
            extend(now.plusDays(14))
        }.isNotFound("The brand has no open MSRP or Amazon enforcement cycle")

        assertThat(actionDeadlineAt(cycleToken)).isNull()
    }

    @Test
    fun `extending is rejected before the deadline is set`() {
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = MSRP_ENFORCEMENT,
            windowStart = readyForActionsAt,
        )

        assertThatThrownBy {
            extend(now.plusDays(14))
        }.isBadRequest("The brand's enforcement deadline isn't set yet")

        assertThat(actionDeadlineAt(cycleToken)).isNull()
    }

    @Test
    fun `a date before an in-cycle issue's own deadline is rejected and rolled back`() {
        val firstGrantPreviousDeadlineAt = now.plusDays(1)
        val storedDeadlineAt = now.plusDays(2)
        createStampedPendingIssue(readyForActionsAt)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = MSRP_ENFORCEMENT,
            windowStart = now.minusDays(10),
            actionDeadlineAt = storedDeadlineAt,
        )
        createExtension(cycleToken, previousDeadlineAt = firstGrantPreviousDeadlineAt, newDeadlineAt = storedDeadlineAt)

        assertThatThrownBy {
            extend(now.plusDays(4))
        }.isBadRequest(
            "The brand's open issues aren't due until ${originalDeadlineAt.withZone(DateTimeZone.UTC)}, " +
                "so the deadline can't be earlier than that",
        )

        assertThat(actionDeadlineAt(cycleToken)).isEqualTo(storedDeadlineAt)
        assertThat(extensions(cycleToken)).hasSize(1)
    }

    @Test
    fun `a grant republishes the banner with the new deadline`() {
        createOpenCycleWithStampedIssue(MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)
        val requestedDeadlineAt = now.plusDays(14)
        eventBus.clearAllEvents()

        extend(requestedDeadlineAt)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(SHOW)
        val data = gson.fromJson(event.data, EgregiousPricingAlertBannerData::class.java)
        assertThat(data.resolutionDueAtMillis).isEqualTo(requestedDeadlineAt.millis)
    }

    private fun extend(newDeadlineAt: DateTime) {
        service.extendDeadline(
            brandToken = brandToken,
            newDeadlineAt = newDeadlineAt,
            reason = REASON,
            actorUserToken = ACTOR_USER_TOKEN,
        )
    }

    private fun createOpenCycleWithStampedIssue(
        program: PricingProgram,
        actionDeadlineAt: DateTime?,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> {
        createStampedPendingIssue(readyForActionsAt)
        return cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = program,
            windowStart = readyForActionsAt,
            actionDeadlineAt = actionDeadlineAt,
        )
    }

    private fun createStampedPendingIssue(readyForActionsAt: DateTime) {
        priceTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = now,
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
    }

    private fun storeOpenCycleBlock(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>, blockExpiresAt: DateTime) {
        transactor.callPrimary { session ->
            val dbCycle = BrandPricingIssueCycleQueries.findByToken(session, cycleToken)
            dbCycle.metadata = dbCycle.metadata.copy(cooldownBlockExpiresAt = blockExpiresAt)
            session.update(dbCycle)
            cooldownService.blockForOpenCycle(session, brandToken, blockExpiresAt)
        }
    }

    private fun seedCooldown(expirations: Map<PricingProgram, DateTime>) {
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = expirations.keys,
                cooldownExpirations = expirations,
            )
        }
    }

    private fun createExtension(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        previousDeadlineAt: DateTime,
        newDeadlineAt: DateTime,
    ) {
        transactor.callPrimary { session ->
            DbBrandPricingIssueDeadlineExtension.Factory.create(
                session = session,
                brandToken = brandToken,
                cycleToken = cycleToken,
                program = MSRP_ENFORCEMENT,
                previousDeadlineAt = previousDeadlineAt,
                newDeadlineAt = newDeadlineAt,
                reason = REASON,
                grantedByUserToken = ACTOR_USER_TOKEN,
            )
        }
    }

    private fun createExtensionHistory(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>, deadlines: List<DateTime>) {
        transactor.callPrimary { session ->
            for ((previousDeadlineAt, newDeadlineAt) in deadlines.zipWithNext()) {
                DbBrandPricingIssueDeadlineExtension.Factory.create(
                    session = session,
                    brandToken = brandToken,
                    cycleToken = cycleToken,
                    program = MSRP_ENFORCEMENT,
                    previousDeadlineAt = previousDeadlineAt,
                    newDeadlineAt = newDeadlineAt,
                    reason = REASON,
                    grantedByUserToken = ACTOR_USER_TOKEN,
                )
                clock.advance(1, TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun actionDeadlineAt(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): DateTime? =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByToken(session, cycleToken).actionDeadlineAt
        }

    private fun cooldownBlockExpiresAt(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): DateTime? =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByToken(session, cycleToken).metadata.cooldownBlockExpiresAt
        }

    private fun cooldownExpirations(): Map<PricingProgram, DateTime> =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
                ?.cooldownExpirations
                .orEmpty()
        }

    private fun expirationsForAllPrograms(expiresAt: DateTime): Map<PricingProgram, DateTime> =
        PricingProgram.entries.associateWith { expiresAt }

    private fun extensions(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): List<ExtensionRow> =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueDeadlineExtensionQueries.findByCycleToken(
                session = session,
                cycleToken = cycleToken,
                maxResults = PricingEnforcementDeadlineFetcher.MAX_EXTENSIONS_PER_CYCLE,
            )
                .map { dbExtension ->
                    ExtensionRow(
                        brandToken = dbExtension.brandToken,
                        program = dbExtension.program,
                        previousDeadlineAt = dbExtension.previousDeadlineAt,
                        newDeadlineAt = dbExtension.newDeadlineAt,
                        reason = dbExtension.reason,
                        grantedByUserToken = dbExtension.grantedByUserToken,
                    )
                }
        }

    private fun extensionRow(
        program: PricingProgram,
        previousDeadlineAt: DateTime,
        newDeadlineAt: DateTime,
    ): ExtensionRow = ExtensionRow(
        brandToken = brandToken,
        program = program,
        previousDeadlineAt = previousDeadlineAt,
        newDeadlineAt = newDeadlineAt,
        reason = REASON,
        grantedByUserToken = ACTOR_USER_TOKEN,
    )

    private data class ExtensionRow(
        val brandToken: Token<BRAND>,
        val program: PricingProgram,
        val previousDeadlineAt: DateTime,
        val newDeadlineAt: DateTime,
        val reason: String,
        val grantedByUserToken: Token<USER>,
    )
}
