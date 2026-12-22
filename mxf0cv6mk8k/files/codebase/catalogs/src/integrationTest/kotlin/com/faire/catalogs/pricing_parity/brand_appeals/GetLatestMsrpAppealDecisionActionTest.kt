package com.faire.catalogs.pricing_parity.brand_appeals

import com.faire.api.isForbidden
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.brand_appeals.endpoint.GetLatestMsrpAppealDecisionAction
import com.faire.catalogs.pricing_parity.brand_appeals.service.AppealExpectedDecisionDateResolver
import com.faire.catalogs.pricing_parity.msrp_appeals.MsrpAppealsTestFixtures
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.AppealSystem
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.Status
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.VisibilityRestoration
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val RESOLUTION_DEADLINE_DAYS = 10L
private const val EXTENDED_DEADLINE_DAYS = 5

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetLatestMsrpAppealDecisionActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var msrpAppealsTestFixtures: MsrpAppealsTestFixtures

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, RESOLUTION_DEADLINE_DAYS)
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `returns no appeal when the brand has never appealed`() {
        assertThat(getLatestAppeal()).isNull()
    }

    @Test
    fun `reports an undecided appeal as in review, counting distinct appealed products`() {
        val twoOptionProduct = Token.generate<PRODUCT>()
        seedAppeal(
            brandToken = brand.token,
            priceTokensByProduct = mapOf(twoOptionProduct to 2, Token.generate<PRODUCT>() to 1),
        )
        val submittedAt = clock.currentDateTime()

        val appeal = getLatestAppeal()!!

        with(appeal) {
            assertThat(system).isEqualTo(AppealSystem.MSRP)
            assertThat(status).isEqualTo(Status.IN_REVIEW)
            assertThat(this.submittedAt).isEqualTo(submittedAt.millis)
            assertThat(decidedAt).isNull()
            assertThat(expectedDecisionAt)
                .isEqualTo(AppealExpectedDecisionDateResolver.expectedDecisionAt(submittedAt).millis)
            assertThat(productCount).isEqualTo(2L)
            assertThat(visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
        }
    }

    @Test
    fun `expects restored visibility when an approved appeal covered a product downranked during review`() {
        val appealToken = seedAppealOnPastDeadlineEgregiousIssue()
        clock.advance(TimeUnit.HOURS.toMillis(1))
        msrpAppealsTestFixtures.decideAppeal(appealToken, CatalogMsrpAppealDecision.APPROVED)

        val appeal = getLatestAppeal()!!

        with(appeal) {
            assertThat(status).isEqualTo(Status.APPROVED)
            assertThat(decidedAt).isEqualTo(clock.currentTimeMillis())
            assertThat(visibilityRestoration).isEqualTo(VisibilityRestoration.EXPECTED)
        }
    }

    @Test
    fun `does not expect restored visibility when an approved appeal covered no downranked product`() {
        val priceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brand.token,
            count = 1,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime(),
        )
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(brand.token, priceTokens)
        msrpAppealsTestFixtures.decideAppeal(appealToken, CatalogMsrpAppealDecision.APPROVED)

        val appeal = getLatestAppeal()!!

        assertThat(appeal.status).isEqualTo(Status.APPROVED)
        assertThat(appeal.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `uses the extended deadline of the enforcement cycle the approval closed`() {
        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013, true)
        val readyForActionsAt = clock.currentDateTime().minusDays(RESOLUTION_DEADLINE_DAYS.toInt() + 1)
        val appealToken = seedAppealOnPastDeadlineEgregiousIssue()
        msrpAppealsTestFixtures.decideAppeal(appealToken, CatalogMsrpAppealDecision.APPROVED)
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brand.token,
                program = PricingProgram.MSRP_ENFORCEMENT,
                windowStart = readyForActionsAt,
                computedAt = clock.currentDateTime(),
                windowEnd = clock.currentDateTime(),
                closeReason = BrandPricingIssueCycleCloseReason.APPEAL_APPROVED,
                actionDeadlineAt = clock.currentDateTime().plusDays(EXTENDED_DEADLINE_DAYS),
            )
        }

        val appeal = getLatestAppeal()!!

        assertThat(appeal.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `does not expect restored visibility when the appeal is rejected`() {
        val appealToken = seedAppealOnPastDeadlineEgregiousIssue()
        msrpAppealsTestFixtures.decideAppeal(appealToken, CatalogMsrpAppealDecision.REJECTED)

        val appeal = getLatestAppeal()!!

        assertThat(appeal.status).isEqualTo(Status.REJECTED)
        assertThat(appeal.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `returns the most recently submitted appeal`() {
        val olderAppealToken = seedSingleProductAppeal(brand.token)
        msrpAppealsTestFixtures.decideAppeal(olderAppealToken, CatalogMsrpAppealDecision.REJECTED)
        clock.advance(TimeUnit.DAYS.toMillis(1))
        seedSingleProductAppeal(brand.token)

        val appeal = getLatestAppeal()!!

        assertThat(appeal.status).isEqualTo(Status.IN_REVIEW)
        assertThat(appeal.submittedAt).isEqualTo(clock.currentTimeMillis())
    }

    @Test
    fun `does not return another brand's appeal`() {
        val otherBrandToken = brandBuilderProvider.get().build().token
        seedSingleProductAppeal(otherBrandToken)

        assertThat(getLatestAppeal()).isNull()
    }

    @Test
    fun `rejects a caller without a brand session`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUser.action<GetLatestMsrpAppealDecisionAction>().getLatestMsrpAppealDecision()
        }.isForbidden()
    }

    private fun getLatestAppeal(): BrandAppealDecision? =
        brandUser.action<GetLatestMsrpAppealDecisionAction>().getLatestMsrpAppealDecision().appeal

    private fun seedAppeal(
        brandToken: Token<BRAND>,
        priceTokensByProduct: Map<Token<PRODUCT>, Int>,
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        val priceTokens = priceTokensByProduct.flatMap { (productToken, optionCount) ->
            msrpAppealsTestFixtures.seedPriceRows(
                brandToken = brandToken,
                count = optionCount,
                productToken = productToken,
            )
        }
        return msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(brandToken = brandToken, priceTokens = priceTokens)
    }

    private fun seedSingleProductAppeal(brandToken: Token<BRAND>): Token<MSRP_REVIEW_AUDIT_APPEAL> =
        seedAppeal(brandToken = brandToken, priceTokensByProduct = mapOf(Token.generate<PRODUCT>() to 1))

    private fun seedAppealOnPastDeadlineEgregiousIssue(): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        val priceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brand.token,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(RESOLUTION_DEADLINE_DAYS.toInt() + 1),
        )
        return msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(brandToken = brand.token, priceTokens = priceTokens)
    }
}
