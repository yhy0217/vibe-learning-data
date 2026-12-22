package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.BrandInventoryAlertEvent
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERTS_ENABLED_261006
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_XP_261006
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransitionTable
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.catalogs.products.inventory_signals.jobs.BrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric.DeliveryAction
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric.ExperimentArm
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestMetric
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestMetric.Outcome
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.MAX_PENDING_ROWS
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_INVENTORY_STATUS_TRANSITION
import com.faire.common.toToken
import com.faire.core.event.Event
import com.faire.core.event.EventPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

private object BrandInventoryAlertDigestJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<EventPublisher>().to<RecordingEventPublisher>()
                    }
                },
            ),
        )
    }
}

@Singleton
private class RecordingEventPublisher @Inject constructor() : EventPublisher {
    val events: MutableList<Event> = CopyOnWriteArrayList()

    override fun <E : Event> publish(event: E) {
        events += event
    }

    override fun <E : Event> publishAsync(event: E) {
        events += event
    }

    override fun <E : Event> publishBatch(events: List<E>, publishedAt: DateTime) {
        this.events += events
    }

    override fun <E : Event> publishBatchAsync(events: List<E>, publishedAt: DateTime) {
        this.events += events
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class BrandInventoryAlertDigestJobHandlerTest {

    @MiskTestModule
    private val module = BrandInventoryAlertDigestJobHandlerTestModule

    @Inject
    private lateinit var dbInventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var eventPublisher: RecordingEventPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var handler: BrandInventoryAlertDigestJobHandler

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productLifecycleStateManager: ProductLifecycleStateManager

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        settingsMutator.writeSingleValue(INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204, true)
        jobPublisher.clearAllJobs()
        jobPublisher.clearDelayedJobQueue()
    }

    @Test
    fun `alertable rows are marked sent with the published digest and suppressed rows keep their reason`() {
        val product = createProduct()
        val older = seedPending(product)
        clock.advance(1, TimeUnit.MINUTES)
        val newer = seedPending(product)

        runDigest()

        val event = publishedEvents().single()
        assertThat(event.products.map { it.productToken }).containsExactly(product)
        assertThat(rowOf(newer)).isEqualTo(ProductInventoryStatusTransitionReason.SENT to event.digestToken)
        assertThat(rowOf(older)).isEqualTo(ProductInventoryStatusTransitionReason.SUPERSEDED to event.digestToken)
    }

    @Test
    fun `digest within the brand push cap defers until the cap ends`() {
        val notifiedAt = seedNotified(createProduct())
        clock.advance(1, TimeUnit.HOURS)
        val transition = seedPending(createProduct())

        runDigest()

        assertThat(rowOf(transition).first).isNull()
        assertThat(publishedEvents()).isEmpty()
        val delayed = jobPublisher.getDelayedJobsByType<BrandInventoryAlertDigestJob>().single()
        assertThat(delayed.job).isEqualTo(BrandInventoryAlertDigestJob(brandToken = brand.token))
        assertThat(delayed.publishAt.millis).isEqualTo(notifiedAt.plusHours(4).millis)
    }

    @Test
    fun `control assignment marks rows without publishing`() {
        settingsMutator.writeSingleValue(INVENTORY_ALERT_PUSH_XP_261006, false)
        val transition = seedPending(createProduct())

        runDigest()

        assertThat(rowOf(transition).first).isEqualTo(ProductInventoryStatusTransitionReason.EXPERIMENT_CONTROL)
        assertThat(publishedEvents()).isEmpty()
    }

    @Test
    fun `toggle off leaves rows pending`() {
        val transition = seedPending(createProduct())
        settingsMutator.writeSingleValue(INVENTORY_ALERTS_ENABLED_261006, false)

        runDigest()

        assertThat(rowOf(transition).first).isNull()
        assertThat(publishedEvents()).isEmpty()
    }

    @Test
    fun `brand push cap defers when the last sent transition is on a soft-deleted product`() {
        val deletedProduct = createProduct()
        seedNotified(deletedProduct)
        softDeleteProduct(deletedProduct)
        clock.advance(1, TimeUnit.HOURS)
        val transition = seedPending(createProduct())

        runDigest()

        assertThat(rowOf(transition).first).isNull()
        assertThat(publishedEvents()).isEmpty()
        val delayed = jobPublisher.getDelayedJobsByType<BrandInventoryAlertDigestJob>().single()
        assertThat(delayed.publishAt.millis).isEqualTo(clock.currentDateTime().plusHours(3).millis)
    }

    @Test
    fun `full pending page of suppressed rows requeues digest immediately`() {
        jobPublisher.clearAllJobs()
        jobPublisher.clearDelayedJobQueue()
        repeat(MAX_PENDING_ROWS) {
            seedTransition(Token.generate(), ProductInventoryStatus.OUT_OF_STOCK)
        }

        runDigest()

        assertThat(jobPublisher.getDelayedJobsByType<BrandInventoryAlertDigestJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobsCount(BrandInventoryAlertDigestJob::class.java)).isEqualTo(1)
        assertThatMetric(BrandInventoryAlertDigestMetric)
            .withLabels(BrandInventoryAlertDigestMetric.Labels.OUTCOME withValue Outcome.ALL_SUPPRESSED)
            .hasCountOf(1)
    }

    @Test
    fun `full pending page after sent digest requeues after push cap`() {
        jobPublisher.clearAllJobs()
        jobPublisher.clearDelayedJobQueue()
        val product = createProduct()
        repeat(MAX_PENDING_ROWS) {
            seedTransition(product, ProductInventoryStatus.OUT_OF_STOCK)
        }

        runDigest()

        val delayed = jobPublisher.getDelayedJobsByType<BrandInventoryAlertDigestJob>().single()
        assertThat(delayed.publishAt.millis).isEqualTo(clock.currentDateTime().plusHours(4).millis)
        assertThatMetric(BrandInventoryAlertDigestMetric)
            .withLabels(BrandInventoryAlertDigestMetric.Labels.OUTCOME withValue Outcome.SENT)
            .hasCountOf(1)
    }

    @Test
    fun `missing catalog products do not publish or record sent`() {
        configureAbTest(treatmentRatioPercent = 100)
        val transition = seedTransition(Token.generate(), ProductInventoryStatus.OUT_OF_STOCK)

        runDigest()

        assertThat(publishedEvents()).isEmpty()
        assertThat(rowOf(transition).first).isEqualTo(ProductInventoryStatusTransitionReason.UNPUBLISHED)
        assertThatMetric(BrandInventoryAlertDigestMetric)
            .withLabels(BrandInventoryAlertDigestMetric.Labels.OUTCOME withValue Outcome.SENT)
            .recordedNoMetrics()
        assertThatMetric(BrandInventoryAlertDigestMetric)
            .withLabels(BrandInventoryAlertDigestMetric.Labels.OUTCOME withValue Outcome.ALL_SUPPRESSED)
            .hasCountOf(1)
        settingAssignmentRecorder.assertNotBucketed(INVENTORY_ALERT_PUSH_XP_261006, brand.token.id)
    }

    @Test
    fun `treatment abTest assignment sends push and records eligibility and assignment`() {
        configureAbTest(treatmentRatioPercent = 100)
        val transition = seedPending(createProduct())

        runDigest()

        assertThat(publishedEvents()).hasSize(1)
        assertThat(rowOf(transition).first).isEqualTo(ProductInventoryStatusTransitionReason.SENT)
        settingAssignmentRecorder.assertBucketed(INVENTORY_ALERT_PUSH_XP_261006, brand.token.id, "default-treatment")
        assertEligibilityCount(ExperimentArm.TREATMENT, DeliveryAction.SENT, priorExposed = false)
    }

    @Test
    fun `control abTest assignment suppresses push while recording eligibility and assignment`() {
        configureAbTest(treatmentRatioPercent = 0)
        val transition = seedPending(createProduct())

        runDigest()

        assertThat(publishedEvents()).isEmpty()
        assertThat(rowOf(transition).first).isEqualTo(ProductInventoryStatusTransitionReason.EXPERIMENT_CONTROL)
        settingAssignmentRecorder.assertBucketed(INVENTORY_ALERT_PUSH_XP_261006, brand.token.id, "default-control")
        assertEligibilityCount(ExperimentArm.CONTROL, DeliveryAction.CONTROL_SUPPRESSED, priorExposed = false)
    }

    @Test
    fun `fifty-fifty abTest assigns brands into both arms and stays sticky across later digests`() {
        configureAbTest(treatmentRatioPercent = 50)
        val brands = (1..40).map { brandBuilderProvider.get().build() }
        val firstOutcomes = brands.associateWith { candidate ->
            val transition = seedPending(createProduct(candidate), candidate.token)
            runDigest(candidate.token)
            rowOf(transition).first!!
        }

        val treatmentBrand = firstOutcomes.entries.first { it.value == ProductInventoryStatusTransitionReason.SENT }.key
        val controlBrand = firstOutcomes.entries
            .first { it.value == ProductInventoryStatusTransitionReason.EXPERIMENT_CONTROL }
            .key

        val initialTreatmentCount = publishedEvents(treatmentBrand.token).size

        clock.advance(5, TimeUnit.HOURS)
        val secondTreatmentTransition = seedPending(createProduct(treatmentBrand), treatmentBrand.token)
        val secondControlTransition = seedPending(createProduct(controlBrand), controlBrand.token)
        runDigest(treatmentBrand.token)
        runDigest(controlBrand.token)

        assertThat(rowOf(secondTreatmentTransition).first).isEqualTo(ProductInventoryStatusTransitionReason.SENT)
        assertThat(publishedEvents(treatmentBrand.token)).hasSize(initialTreatmentCount + 1)
        assertThat(rowOf(secondControlTransition).first)
            .isEqualTo(ProductInventoryStatusTransitionReason.EXPERIMENT_CONTROL)
        assertThat(publishedEvents(controlBrand.token)).isEmpty()
    }

    @Test
    fun `prior exposure flag marks brands sent before cutover for both treatment and control`() {
        val controlBrand = brandBuilderProvider.get().build()
        seedNotified(createProduct())
        seedNotified(createProduct(controlBrand), controlBrand.token)
        clock.advance(1, TimeUnit.HOURS)
        settingsMutator.writeSingleValue(INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS, clock.currentTimeMillis())
        clock.advance(4, TimeUnit.HOURS)

        configureAbTest(treatmentRatioPercent = 100)
        seedPending(createProduct())
        runDigest()

        configureAbTest(treatmentRatioPercent = 0)
        seedPending(createProduct(controlBrand), controlBrand.token)
        runDigest(controlBrand.token)

        assertEligibilityCount(ExperimentArm.TREATMENT, DeliveryAction.SENT, priorExposed = true)
        assertEligibilityCount(ExperimentArm.CONTROL, DeliveryAction.CONTROL_SUPPRESSED, priorExposed = true)
    }

    @Test
    fun `prior exposure is false when cutover epoch is unset or brand was first sent at cutover`() {
        seedNotified(createProduct())
        clock.advance(5, TimeUnit.HOURS)
        configureAbTest(treatmentRatioPercent = 100)
        seedPending(createProduct())
        runDigest()

        val postCutoverBrand = brandBuilderProvider.get().build()
        settingsMutator.writeSingleValue(INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS, clock.currentTimeMillis())
        seedNotified(createProduct(postCutoverBrand), postCutoverBrand.token)
        clock.advance(5, TimeUnit.HOURS)
        seedPending(createProduct(postCutoverBrand), postCutoverBrand.token)
        runDigest(postCutoverBrand.token)

        assertEligibilityCount(ExperimentArm.TREATMENT, DeliveryAction.SENT, priorExposed = false, count = 2)
    }

    @Test
    fun `delivery kill switch suppresses treatment pushes while preserving assignment and preventing catch-up burst`() {
        configureAbTest(treatmentRatioPercent = 100)
        settingsMutator.writeSingleValue(INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204, false)
        val transition = seedPending(createProduct())

        runDigest()

        assertThat(publishedEvents()).isEmpty()
        assertThat(rowOf(transition).first).isEqualTo(ProductInventoryStatusTransitionReason.DELIVERY_DISABLED)
        settingAssignmentRecorder.assertBucketed(INVENTORY_ALERT_PUSH_XP_261006, brand.token.id, "default-treatment")
        assertOutcomeCount(Outcome.DELIVERY_DISABLED)
        assertEligibilityCount(ExperimentArm.TREATMENT, DeliveryAction.KILL_SWITCH_SUPPRESSED, priorExposed = false)

        settingsMutator.writeSingleValue(INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204, true)
        runDigest()

        assertThat(publishedEvents()).isEmpty()
        assertOutcomeCount(Outcome.EMPTY)
    }

    @Test
    fun `delivery kill switch still records control assignment and control suppression`() {
        configureAbTest(treatmentRatioPercent = 0)
        settingsMutator.writeSingleValue(INVENTORY_ALERT_PUSH_DELIVERY_ENABLED_261204, false)
        val transition = seedPending(createProduct())

        runDigest()

        assertThat(publishedEvents()).isEmpty()
        assertThat(rowOf(transition).first).isEqualTo(ProductInventoryStatusTransitionReason.EXPERIMENT_CONTROL)
        settingAssignmentRecorder.assertBucketed(INVENTORY_ALERT_PUSH_XP_261006, brand.token.id, "default-control")
        assertOutcomeCount(Outcome.CONTROL)
    }

    @Test
    fun `aged pending rows send when cutover epoch is unset and are marked stale once cutover is set`() {
        configureAbTest(treatmentRatioPercent = 100)
        val unsetTransition = seedPending(createProduct())
        clock.advance(7, TimeUnit.HOURS)
        runDigest()

        assertThat(publishedEvents()).hasSize(1)
        assertThat(rowOf(unsetTransition).first).isEqualTo(ProductInventoryStatusTransitionReason.SENT)

        val staleBrand = brandBuilderProvider.get().build()
        settingsMutator.writeSingleValue(INVENTORY_ALERT_PUSH_XP_CUTOVER_EPOCH_MILLIS, clock.currentTimeMillis())
        val staleTransition = seedPending(createProduct(staleBrand), staleBrand.token)
        clock.advance(7, TimeUnit.HOURS)
        runDigest(staleBrand.token)

        assertThat(publishedEvents(staleBrand.token)).isEmpty()
        assertThat(rowOf(staleTransition).first).isEqualTo(ProductInventoryStatusTransitionReason.STALE)
        settingAssignmentRecorder.assertNotBucketed(INVENTORY_ALERT_PUSH_XP_261006, staleBrand.token.id)
    }

    private fun assertOutcomeCount(outcome: Outcome, count: Int = 1) {
        assertThatMetric(BrandInventoryAlertDigestMetric)
            .withLabels(BrandInventoryAlertDigestMetric.Labels.OUTCOME withValue outcome)
            .hasCountOf(count)
    }

    private fun assertEligibilityCount(
        arm: ExperimentArm,
        deliveryAction: DeliveryAction,
        priorExposed: Boolean,
        count: Int = 1,
    ) {
        assertThatMetric(BrandInventoryAlertDigestEligibilityMetric)
            .withLabels(
                BrandInventoryAlertDigestEligibilityMetric.Labels.ARM withValue arm,
                BrandInventoryAlertDigestEligibilityMetric.Labels.PRIOR_EXPOSED withValue priorExposed,
                BrandInventoryAlertDigestEligibilityMetric.Labels.DELIVERY_ACTION withValue deliveryAction,
            )
            .hasCountOf(count)
    }

    private fun configureAbTest(treatmentRatioPercent: Int) {
        settingsMutator.writeConfiguration(INVENTORY_ALERT_PUSH_XP_261006) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = percent(treatmentRatioPercent.toLong())
            }
        }
    }

    private fun createProduct(targetBrand: BrandEvent = brand): Token<PRODUCT> {
        val productToken = productBuilderProvider.get().build(targetBrand).token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            dbInventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = ProductInventoryStatus.OUT_OF_STOCK,
            )
        }
        return productToken
    }

    private fun softDeleteProduct(productToken: Token<PRODUCT>) {
        productLifecycleStateManager.softDelete(
            productToken = productToken,
            changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
        )
    }

    private fun seedPending(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND> = brand.token,
    ): Token<PRODUCT_INVENTORY_STATUS_TRANSITION> =
        seedTransition(productToken, ProductInventoryStatus.OUT_OF_STOCK, brandToken)

    private fun seedNotified(productToken: Token<PRODUCT>, brandToken: Token<BRAND> = brand.token): DateTime {
        val notifiedAt = clock.currentDateTime()
        transactor.callPrimary { session ->
            val transition = DbProductInventoryStatusTransition(
                brandToken = brandToken,
                productToken = productToken,
                fromStatus = ProductInventoryStatus.IN_STOCK,
                toStatus = ProductInventoryStatus.OUT_OF_STOCK,
                now = clock.currentDateTime(),
            )
            transition.markNotified(
                notifiedAt = notifiedAt,
                digestToken = "previous",
                reason = ProductInventoryStatusTransitionReason.SENT,
            )
            session.save(transition)
        }
        return notifiedAt
    }

    private fun seedTransition(
        productToken: Token<PRODUCT>,
        toStatus: ProductInventoryStatus,
        brandToken: Token<BRAND> = brand.token,
    ): Token<PRODUCT_INVENTORY_STATUS_TRANSITION> = transactor.callPrimary { session ->
        val transition = DbProductInventoryStatusTransition(
            brandToken = brandToken,
            productToken = productToken,
            fromStatus = ProductInventoryStatus.IN_STOCK,
            toStatus = toStatus,
            now = clock.currentDateTime(),
        )
        session.save(transition)
        transition.token
    }

    private fun runDigest(brandToken: Token<BRAND> = brand.token) {
        handler.handle(BrandInventoryAlertDigestJob(brandToken = brandToken))
    }

    private fun publishedEvents(brandToken: Token<BRAND> = brand.token): List<BrandInventoryAlertEvent> =
        eventPublisher.events.filterIsInstance<BrandInventoryAlertEvent>().filter { it.brandToken == brandToken }

    private fun rowOf(
        token: Token<PRODUCT_INVENTORY_STATUS_TRANSITION>,
    ): Pair<ProductInventoryStatusTransitionReason?, String?> = transactor.callPrimaryReadOnly { session ->
        val transition = session.createYawnCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
            addEq(transitions.token, token)
        }.uniqueResult()!!
        transition.reason to transition.digestToken
    }
}
