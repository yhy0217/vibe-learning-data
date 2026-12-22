package com.faire.brand_page

import com.faire.address.AddressFixtures.UWATERLOO_ADDRESS
import com.faire.address.FaireEncodedH3Index
import com.faire.brand.BrandViewExclusivityData
import com.faire.brand.exclusivity.BrandPageExclusivityCardBuilder
import com.faire.brand.exclusivity.BrandPageExclusivityDataProducer
import com.faire.brand.exclusivity.BrandPageExclusivityGate
import com.faire.brand.exclusivity.BrandPageExclusivityInfo
import com.faire.brand.header.BrandViewHeaderExclusivityTagProducer
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT_REQUEST
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.exclusivity.BrandExclusivityMinimumEvent
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.exclusivity.ExclusivityAgreementRequestEvent
import com.faire.exclusivity.TestExclusivityCRUDService
import com.faire.exclusivity_access.ExclusivityAccessService
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.exclusivity.ExclusivityAgreementSummary
import com.faire.layout.exclusivity.LayoutExclusivityCommitmentSpendReader
import com.faire.layout.exclusivity.metrics.BrandPageExclusivityHiddenMetric
import com.faire.layout.exclusivity.metrics.BrandPageExclusivityHiddenMetric.Labels
import com.faire.layout.exclusivity.metrics.BrandPageExclusivityHiddenMetric.Reason
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Payment
import com.faire.proto.data.Retailer
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.proximity_insight.ProximityInsightDecision
import com.faire.retailers.RadiusCalculator
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val BRICK_AND_MORTAR = "Brick and mortar retail store"
private val AGREEMENT_GEO_INDEX = FaireEncodedH3Index("8f2830828052d25")
private val STATES_NEEDING_A_ROW = setOf(
    State.REQUESTED,
    State.ACTIVE,
    State.PENDING,
    State.UNSETTLED_AGREEMENT,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
@ExtendWith(TestMetricsExtension::class)
internal class LayoutBrandPageExclusivityInfoProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: LayoutBrandPageExclusivityInfoProducer

    @Inject
    private lateinit var cardBuilder: BrandPageExclusivityCardBuilder

    @Inject
    private lateinit var dataProducer: BrandPageExclusivityDataProducer

    @Inject
    private lateinit var tagProducer: BrandViewHeaderExclusivityTagProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Inject
    private lateinit var exclusivityCRUDService: TestExclusivityCRUDService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandPageExclusivityGate: BrandPageExclusivityGate

    @Inject
    private lateinit var exclusivityAccessService: ExclusivityAccessService

    @Inject
    private lateinit var sessionDataProvider: SessionDataProvider

    @Inject
    private lateinit var exclusivityCommitmentSpendReader: LayoutExclusivityCommitmentSpendReader

    private lateinit var retailerUser: RetailerUserTester
    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        testSetupHelper.createBrand(token = brandToken)
        retailerUser = givenRetailer()
    }

    @Test
    fun `an eligible retailer with no history is offered exclusivity and nothing else`() {
        val rendered = render()

        assertThat(rendered.info).isEqualTo(info(State.AVAILABLE))
        with(rendered.card!!.promoCard!!) {
            assertThat(title).isEqualTo("Exclusivity is available in your area")
        }
        assertThat(rendered.card.brandInfoCtaText).isNull()
        assertThat(rendered.card.brandInfoCtaLink).isNull()
        assertThat(rendered.tag!!.label).isEqualTo("Exclusivity available")
    }

    @Test
    fun `an active agreement with no orders reports its whole minimum as remaining, and renders the balance`() {
        val agreement = givenAgreement(ExclusivityAgreement.State.ACTIVE, minimumSpend = usd(2000_00L))

        val rendered = render()

        assertThat(rendered.info).isEqualTo(
            info(State.ACTIVE).copy(
                agreementToken = agreement.token,
                agreementEndAt = agreement.endAt,
                commitmentRemaining = usd(2000_00L),
            ),
        )
        assertThat(rendered.card!!.promoCard!!.title).startsWith("Exclusivity: $2,000 left to spend by ")
        assertThat(rendered.card.brandInfoCtaText).isEqualTo("Exclusivity details")
        assertThat(rendered.tag!!.label).isEqualTo(rendered.card.promoCard!!.title)
    }

    @Test
    fun `an active agreement with partial spend reports the minimum less the spend net of brand-funded discounts`() {
        givenAgreement(ExclusivityAgreement.State.ACTIVE, minimumSpend = usd(2000_00L))
        givenOrder(itemsTotalMinor = 200_00L, brandFundedDiscountsMinor = 20_00L)
        givenOrder(itemsTotalMinor = 50_00L)

        val rendered = render()

        assertThat(rendered.info!!.commitmentRemaining).isEqualTo(usd(1770_00L))
        assertThat(rendered.tag!!.label).startsWith("Exclusivity: $1,770 left to spend by ")
    }

    @Test
    fun `an active agreement with spend over its minimum reports nothing remaining, and renders spend met`() {
        givenAgreement(ExclusivityAgreement.State.ACTIVE, minimumSpend = usd(2000_00L))
        repeat(11) { givenOrder(itemsTotalMinor = 200_00L) }

        val rendered = render()

        assertThat(rendered.info!!.commitmentRemaining).isEqualTo(usd(0L))
        with(rendered.card!!.promoCard!!) {
            assertThat(title).startsWith("Exclusivity active until ")
            assertThat(note).isEqualTo("Required annual spend met")
        }
        assertThat(rendered.tag!!.label).startsWith("Exclusivity active until ")
    }

    @Test
    fun `the remaining spend leaves out canceled orders and orders outside the agreement window`() {
        givenAgreement(ExclusivityAgreement.State.ACTIVE)
        givenOrder(itemsTotalMinor = 30_00L, state = BrandOrder.State.CANCELED)
        givenOrder(itemsTotalMinor = 25_00L, createdAt = clock.currentDateTime().minusMonths(2))
        givenOrder(itemsTotalMinor = 10_00L, state = BrandOrder.State.NEW)

        assertThat(produce()!!.commitmentRemaining).isEqualTo(usd(190_00L))
    }

    @Test
    fun `an order in the courtesy period before a first agreement starts counts toward it`() {
        val startAt = clock.currentDateTime()
        givenAgreement(ExclusivityAgreement.State.ACTIVE, startAt = startAt)
        givenOrder(itemsTotalMinor = 10_00L, createdAt = startAt.minusHours(1))

        assertThat(produce()!!.commitmentRemaining).isEqualTo(usd(190_00L))
    }

    @Test
    fun `an order placed just before a renewal starts does not count toward it`() {
        val startAt = clock.currentDateTime()
        givenAgreement(
            ExclusivityAgreement.State.ACTIVE,
            startAt = startAt,
            previousAgreementToken = Token.generate(),
        )
        givenOrder(itemsTotalMinor = 10_00L, createdAt = startAt.minusHours(1))

        assertThat(produce()!!.commitmentRemaining).isEqualTo(usd(200_00L))
    }

    @Test
    fun `a split order counts when its original was placed in the agreement window, whatever its own date`() {
        givenAgreement(ExclusivityAgreement.State.ACTIVE)
        val now = clock.currentDateTime()
        val originalBeforeWindow = givenOrder(
            itemsTotalMinor = 0L,
            state = BrandOrder.State.CANCELED,
            createdAt = now.minusMonths(2),
        )
        val originalInWindow = givenOrder(
            itemsTotalMinor = 0L,
            state = BrandOrder.State.CANCELED,
            createdAt = now.minusDays(20),
        )
        givenOrder(itemsTotalMinor = 70_00L, originalBrandOrderToken = originalBeforeWindow)
        givenOrder(itemsTotalMinor = 40_00L, originalBrandOrderToken = originalInWindow)

        assertThat(produce()!!.commitmentRemaining).isEqualTo(usd(160_00L))
    }

    @Test
    fun `an employee's own retailer counts only orders the brand accepted, as the brand sees them`() {
        retailerUser = retailerUserTesterFactory.create(isEmployee = true)
        val agreement = givenAgreement(ExclusivityAgreement.State.ACTIVE)
        givenOrder(itemsTotalMinor = 10_00L, state = BrandOrder.State.NEW)
        givenOrder(itemsTotalMinor = 20_00L, state = BrandOrder.State.WAITING_ON_REVIEW)
        givenOrder(itemsTotalMinor = 40_00L)
        val agreementSummary = transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementSummary(ExclusivityAgreementQueries.findByToken(session, agreement.token))
        }

        val info = retailerUser.inSession {
            producerWithGraphAnswering(
                mapOf(
                    brandToken to LayoutRetailerBrandExclusivity(
                        state = State.ACTIVE,
                        agreement = agreementSummary,
                        agreementRequest = null,
                    ),
                ),
            ).produce(brandToken, retailer(), CurrencyUnit.USD)
        }

        assertThat(info!!.commitmentRemaining).isEqualTo(usd(160_00L))
    }

    @Test
    fun `a viewer with no currency gets no commitment spend, so an active agreement is hidden as in the monolith`() {
        givenAgreement(ExclusivityAgreement.State.ACTIVE)
        givenOrder(itemsTotalMinor = 40_00L)

        val rendered = render(produce(currencyUnit = null))

        assertThat(rendered.info).isNull()
        assertThat(rendered.card).isNull()
        assertThat(rendered.tag).isNull()
    }

    @Test
    fun `an active agreement whose spend cannot be computed hides exclusivity rather than failing the card`() {
        givenAgreement(ExclusivityAgreement.State.ACTIVE)
        givenOrder(itemsTotalMinor = null)

        val rendered = render()

        assertThat(rendered.info).isNull()
        assertThat(rendered.card).isNull()
        assertThat(rendered.tag).isNull()
        assertThatMetric(BrandPageExclusivityHiddenMetric)
            .withLabels(Labels.REASON withValue Reason.MISSING_COMMITMENT_SPEND)
            .hasCountOf(1)
    }

    @Test
    fun `a pending agreement reports its remaining spend, renders the pending tag and the balance card`() {
        val agreement = givenAgreement(ExclusivityAgreement.State.PENDING)
        givenOrder(itemsTotalMinor = 50_00L)

        val rendered = render()

        with(rendered.info!!) {
            assertThat(state).isEqualTo(State.PENDING)
            assertThat(agreementToken).isEqualTo(agreement.token)
            assertThat(agreementEndAt).isEqualTo(agreement.endAt)
            assertThat(commitmentRemaining).isEqualTo(usd(150_00L))
        }
        assertThat(rendered.tag!!.label).isEqualTo("Exclusivity: Pending")
        assertThat(rendered.card!!.promoCard!!.title).startsWith("Exclusivity: $150 left to spend by ")
    }

    @Test
    fun `a requested agreement is hidden while the request spend amounts are not replicated`() {
        givenRequest(state = ExclusivityAgreementRequest.State.WAITING_ON_RETAILER)

        val rendered = render()

        assertThat(rendered.info).isNull()
        assertThat(rendered.card).isNull()
        assertThat(rendered.tag).isNull()
    }

    @Test
    fun `an unsettled agreement reports its token, the passed end date and the spend owed, and renders it`() {
        val agreement = givenUnsettledAgreement()
        givenOrder(itemsTotalMinor = 50_00L, createdAt = clock.currentDateTime().minusMonths(6))

        val rendered = render()

        with(rendered.info!!) {
            assertThat(state).isEqualTo(State.UNSETTLED_AGREEMENT)
            assertThat(agreementToken).isEqualTo(agreement.token)
            assertThat(agreementEndAt).isEqualTo(agreement.endAt)
            assertThat(commitmentRemaining).isEqualTo(usd(150_00L))
        }
        assertThat(rendered.card!!.promoCard!!.title).isEqualTo("Exclusivity: $150.00 owed on agreement")
        assertThat(rendered.tag!!.label).isEqualTo("Exclusivity: $150.00 owed on agreement")
    }

    @Test
    fun `a brand blocked by a neighbour's agreement is offered nothing`() {
        val neighbour = retailerUserTesterFactory.create(
            bestAddressH3Index = retailerH3Index(),
            businessType = BRICK_AND_MORTAR,
        )
        val neighbourAgreement = givenAgreement(ExclusivityAgreement.State.ACTIVE, forRetailer = neighbour)
        givenAgreementInDynamo(neighbour, neighbourAgreement.token)

        val rendered = render()

        assertThat(rendered.info).isEqualTo(info(State.BLOCKED))
        assertThat(rendered.card).isNull()
        assertThat(rendered.tag).isNull()
    }

    @Test
    fun `a brand protected for the retailer's zip code is offered nothing`() {
        retailerUser = givenRetailer(bestPostalCode = "12345")
        testSetupHelper.createProtectedZipCode(zipCode = "12345", brandToken = brandToken)

        val rendered = render()

        assertThat(rendered.info).isEqualTo(info(State.ZIPCODE_BLOCKED))
        assertThat(rendered.card).isNull()
        assertThat(rendered.tag).isNull()
    }

    @Test
    fun `a retailer blocked from exclusivity is not available, and is offered nothing`() {
        retailerUser = givenRetailer(blockedFromExclusivity = true)

        val rendered = render()

        assertThat(rendered.info).isEqualTo(info(State.NOT_AVAILABLE))
        assertThat(rendered.card).isNull()
        assertThat(rendered.tag).isNull()
    }

    @Test
    fun `a brand that opted out of exclusivity is not available, and is offered nothing`() {
        eventBus.simulatePublish(
            BrandExclusivityMinimumEvent(
                version = 1L,
                brandToken = brandToken,
                amountMinor = null,
                currency = null,
                brandExclusivityEnabled = false,
                globalExclusivityThresholdEnabled = false,
                exclusivityRequestsEnabled = false,
                latestExclusivityOptInAt = null,
            ),
        )

        val rendered = render()

        assertThat(rendered.info).isEqualTo(info(State.NOT_AVAILABLE))
        assertThat(rendered.card).isNull()
        assertThat(rendered.tag).isNull()
    }

    @Test
    fun `an agreement and a pending request are both reported whatever the state says`() {
        val agreement = givenAgreement(ExclusivityAgreement.State.ACTIVE)
        givenRequest(state = ExclusivityAgreementRequest.State.REQUESTED)

        val info = produce()!!

        assertThat(info.state).isEqualTo(State.ACTIVE)
        assertThat(info.agreementToken).isEqualTo(agreement.token)
        assertThat(info.agreementRequestState).isEqualTo(ExclusivityAgreementRequest.State.REQUESTED)
        assertThat(info.retailerMinimumSpendProposal).isNull()
        assertThat(info.brandMinimumSpendCounterOffer).isNull()
    }

    @Test
    fun `a concluded agreement and a settled request are not reported`() {
        givenAgreement(ExclusivityAgreement.State.CONCLUDED)
        givenRequest(state = ExclusivityAgreementRequest.State.CONFIRMED)

        assertThat(produce()).isEqualTo(info(State.AVAILABLE))
    }

    @Test
    fun `a gated-out retailer is shown nothing, whatever agreement it has`() {
        givenAgreement(ExclusivityAgreement.State.ACTIVE)
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)

        val rendered = render()

        assertThat(rendered.info).isNull()
        assertThat(rendered.card).isNull()
        assertThat(rendered.tag).isNull()
    }

    @Test
    fun `a retailer with exclusivity switched off is shown nothing`() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)

        assertThat(produce()).isNull()
    }

    @Test
    fun `a viewer with no retailer is shown nothing`() {
        val info = retailerUser.inSession { producer.produce(brandToken = brandToken, retailer = null, currencyUnit = CurrencyUnit.USD) }

        assertThat(info).isNull()
    }

    @Test
    fun `the card builder would fail on the request that a missing proposal leaves`() {
        val withoutProposal = info(State.REQUESTED).copy(
            agreementRequestState = ExclusivityAgreementRequest.State.REQUESTED,
            retailerMinimumSpendProposal = null,
        )

        assertThatThrownBy {
            retailerUser.inSession {
                cardBuilder.build(info = withoutProposal, brandToken = brandToken, isMobile = false)
            }
        }.isInstanceOf(NullPointerException::class.java)
    }

    @Test
    fun `passes through every state the state machine can report`() {
        for (state in State.entries) {
            val info = retailerUser.inSession {
                producerWithGraphAnswering(
                    mapOf(brandToken to LayoutRetailerBrandExclusivity(state, agreement = null, agreementRequest = null)),
                ).produce(brandToken, retailer(), CurrencyUnit.USD)
            }

            if (state in STATES_NEEDING_A_ROW) {
                assertThat(info).describedAs(state.name).isNull()
            } else {
                assertThat(info).describedAs(state.name).isEqualTo(info(state))
            }
        }
        assertThatMetric(BrandPageExclusivityHiddenMetric)
            .withLabels(Labels.REASON withValue Reason.MISSING_AGREEMENT)
            .hasCountOf(3)
        assertThatMetric(BrandPageExclusivityHiddenMetric)
            .withLabels(Labels.REASON withValue Reason.MISSING_REQUEST)
            .hasCountOf(1)
    }

    @Test
    fun `falls back to the retailer's eligibility when the brand is not in the state machine's answer`() {
        givenAgreement(ExclusivityAgreement.State.ACTIVE)

        val info = retailerUser.inSession {
            producerWithGraphAnswering(mapOf()).produce(brandToken, retailer(), CurrencyUnit.USD)
        }

        assertThat(info).isEqualTo(info(State.AVAILABLE))
    }

    @Test
    fun `falls back to a not available state for a retailer that is not eligible`() {
        retailerUser = givenRetailer(blockedFromExclusivity = true)

        val info = retailerUser.inSession {
            producerWithGraphAnswering(mapOf()).produce(brandToken, retailer(), CurrencyUnit.USD)
        }

        assertThat(info).isEqualTo(info(State.NOT_AVAILABLE))
    }

    @Test
    fun `does not run the state machine for a retailer the gate turns away`() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)
        val stateMachineThatMustNotRun = object : LayoutBrandPageExclusivityProducerGraph {
            override fun produces(brandToken: Token<BRAND>): Map<Token<BRAND>, LayoutRetailerBrandExclusivity> {
                throw AssertionError("the state machine ran for a gated-out retailer")
            }
        }

        val info = retailerUser.inSession {
            producerWith(stateMachineThatMustNotRun).produce(brandToken, retailer(), CurrencyUnit.USD)
        }

        assertThat(info).isNull()
    }

    private fun producerWithGraphAnswering(
        answer: Map<Token<BRAND>, LayoutRetailerBrandExclusivity>,
    ): LayoutBrandPageExclusivityInfoProducer = producerWith(
        object : LayoutBrandPageExclusivityProducerGraph {
            override fun produces(brandToken: Token<BRAND>): Map<Token<BRAND>, LayoutRetailerBrandExclusivity> = answer
        },
    )

    private fun producerWith(graph: LayoutBrandPageExclusivityProducerGraph): LayoutBrandPageExclusivityInfoProducer =
        LayoutBrandPageExclusivityInfoProducer(
            brandPageExclusivityGate = brandPageExclusivityGate,
            layoutBrandPageExclusivityProducerGraph = graph,
            exclusivityAccessService = exclusivityAccessService,
            exclusivityCommitmentSpendReader = exclusivityCommitmentSpendReader,
            sessionDataProvider = sessionDataProvider,
            transactor = transactor,
        )

    private data class Rendered(
        val info: BrandPageExclusivityInfo?,
        val card: BrandViewExclusivityData?,
        val tag: HeaderTag?,
    )

    private fun retailer(): Retailer = Retailer(token = retailerUser.token.id)

    private fun produce(currencyUnit: CurrencyUnit? = CurrencyUnit.USD): BrandPageExclusivityInfo? {
        return retailerUser.inSession {
            producer.produce(brandToken = brandToken, retailer = retailer(), currencyUnit = currencyUnit)
        }
    }

    private fun render(info: BrandPageExclusivityInfo? = produce()): Rendered {
        return Rendered(info = info, card = card(info), tag = tag(info))
    }

    private fun card(info: BrandPageExclusivityInfo?): BrandViewExclusivityData? {
        return retailerUser.inSession { dataProducer.produce(brandToken = brandToken, exclusivityInfo = info) }
    }

    private fun tag(info: BrandPageExclusivityInfo?): HeaderTag? {
        return retailerUser.inSession {
            tagProducer.produce(
                exclusivityInfo = info,
                proximityInsightDecision = ProximityInsightDecision.NOT_EVALUATED,
                sessionData = sessionDataProvider.getOrThrow(),
            )
        }
    }

    private fun info(state: State): BrandPageExclusivityInfo = BrandPageExclusivityInfo(
        state = state,
        agreementToken = null,
        agreementEndAt = null,
        agreementRequestState = null,
        retailerMinimumSpendProposal = null,
        brandMinimumSpendCounterOffer = null,
        commitmentRemaining = null,
    )

    private fun usd(amountCents: Long): FaireMoney = moneyOf(amountCents, CurrencyUnit.USD)

    private fun retailerH3Index(): FaireEncodedH3Index {
        return radiusCalculator.getValidatedH3FromLatLong(UWATERLOO_ADDRESS.latitude, UWATERLOO_ADDRESS.longitude)!!
    }

    private fun givenRetailer(
        bestPostalCode: String? = null,
        blockedFromExclusivity: Boolean = false,
    ): RetailerUserTester {
        val user = retailerUserTesterFactory.create(
            bestAddressH3Index = retailerH3Index(),
            businessType = BRICK_AND_MORTAR,
            bestPostalCode = bestPostalCode,
        )
        if (blockedFromExclusivity) {
            testSetupHelper.updateRetailer(user.token) { it.copy(blockedFromExclusivity = true) }
        }
        return user
    }

    private fun givenAgreement(
        state: ExclusivityAgreement.State,
        forRetailer: RetailerUserTester = retailerUser,
        startAt: DateTime = clock.currentDateTime().minusMonths(1),
        minimumSpend: FaireMoney = usd(200_00L),
        previousAgreementToken: Token<EXCLUSIVITY_AGREEMENT>? = null,
    ): ExclusivityAgreementEvent = testSetupHelper.createExclusivityAgreement(
        retailerToken = forRetailer.token,
        brandToken = brandToken,
        state = state,
        startAt = startAt,
        endAt = clock.currentDateTime().plusMonths(6),
        applicableGeoIndex = AGREEMENT_GEO_INDEX,
        minimumSpend = minimumSpend,
        previousAgreementToken = previousAgreementToken,
    )

    private fun givenOrder(
        itemsTotalMinor: Long?,
        brandFundedDiscountsMinor: Long = 0L,
        state: BrandOrder.State = BrandOrder.State.PROCESSING,
        createdAt: DateTime = clock.currentDateTime(),
        originalBrandOrderToken: Token<BRAND_ORDER>? = null,
    ): Token<BRAND_ORDER> {
        return testSetupHelper.createBrandOrder(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            state = state,
            createdAt = createdAt,
            retailerItemsTotalAfterItemLevelDiscountMinor = itemsTotalMinor,
            retailerBrandFundedOrderLevelDiscountsMinor = brandFundedDiscountsMinor,
            originalBrandOrderToken = originalBrandOrderToken,
        ).token
    }

    private fun givenUnsettledAgreement(): ExclusivityAgreementEvent = testSetupHelper.createExclusivityAgreement(
        retailerToken = retailerUser.token,
        brandToken = brandToken,
        state = ExclusivityAgreement.State.RETAILER_PAYMENT_FAILED,
        startAt = clock.currentDateTime().minusMonths(13),
        endAt = clock.currentDateTime().minusDays(1),
        applicableGeoIndex = AGREEMENT_GEO_INDEX,
        retailerPaymentState = Payment.State.FAILED,
    )

    private fun givenAgreementInDynamo(
        agreementHolder: RetailerUserTester,
        agreementToken: Token<EXCLUSIVITY_AGREEMENT>,
    ) {
        val impactedIndexes = transactor.callPrimary { session ->
            val dbRetailer = RetailerQueries.findByToken(session, agreementHolder.token)
            val uberH3Index = radiusCalculator.decodeToH3StringFormat(dbRetailer.bestAddressH3Index!!)
            uberH3Index to radiusCalculator.getRawH3IndexesBasedOnZoneData(
                h3Index = uberH3Index,
                faireProtectionZoneParameters = radiusCalculator.getDefaultProtectionZoneData(null, settings),
            )
        }
        exclusivityCRUDService.addAgreementToNodes(
            originIndex = impactedIndexes.first,
            brandToken = brandToken,
            agreementToken = agreementToken,
            h3Indexes = impactedIndexes.second,
        )
    }

    private fun givenRequest(state: ExclusivityAgreementRequest.State) {
        eventBus.simulatePublish(
            ExclusivityAgreementRequestEvent(
                token = Token.generate<EXCLUSIVITY_AGREEMENT_REQUEST>(),
                version = 0L,
                retailerToken = retailerUser.token,
                brandToken = brandToken,
                state = state,
                retailerMessage = null,
            ),
        )
    }
}
