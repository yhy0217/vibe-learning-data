package com.faire.shipping.fulfillment.service.shipbob

import com.faire.address.AddressEvent
import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.FakeWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.FakeEnvModule
import com.faire.core.jobqueue.FakeJobLocker
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.TestClock
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.SecretString
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.Address
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FaireMoney
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_SHIPMENT_PUSH_261112
import com.faire.settings.SettingsMutator
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipments.backend_views.DbShippingBrandOrderView
import com.faire.shipments.event_consumers.ShippingAddressBatchReplicatedEntityEventConsumer
import com.faire.shipments.event_consumers.ShippingBrandOrderBatchReplicatedEntityEventConsumer
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPushJob
import com.faire.shipping.fulfillment.persistence.FulfillmentShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentShipmentPushExclusionReason
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FaireAccount
import com.faire.shipping.fulfillment.service.FakeFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.ParentAccount
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.RefusalType
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.BoxExcluded
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.PushOutcome
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.PushRun
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGetOrderTestHelpers
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import com.faire.vendor.shipbob.models.ShipbobShipment
import com.faire.vendor.shipbob.models.ShipbobShipmentStatus
import com.faire.vendor.shipbob.push.ShipbobShipmentPushJobHandler
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.Duration
import org.junit.After
import org.junit.Rule
import org.junit.Test

private const val EXTERNAL_ORDER_ID = "9001"
private const val RECOVERED_ORDER_ID = 9002L
private const val REPOINTED_ORDER_ID = "9003"
private const val BRAND_ACCESS_TOKEN = "brand-access-token"
private const val PARENT_ACCOUNT_TOKEN = "parent-account-token"

private val DELIVERED_AT = DateTime.parse("2026-11-20T15:30:00Z")
private const val UPDATE_REJECTION_MESSAGE = "Updates not allowed to existing FBF shipments - [null]"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentPusherTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            EntitiesModule(DbShippingBrandOrderView::class),
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
            FakeEnvModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<FulfillmentShipmentEventsService>().to<FakeFulfillmentShipmentEventsService>()
                    install(FakeShippingCoreShipbobModule)
                    bind<SecretConfigVars>().to<FakeSecretConfigVars>()
                    bind<JobLocker>().to<FakeJobLocker>()
                    bind<WireAdapter>().toInstance(FakeWireAdapter)
                    bind<FulfillmentAuthenticationService>().toInstance(
                        mockk {
                            every { getAccessToken(any(), FulfillmentVendor.SHIPBOB) } returns
                                SecretString(BRAND_ACCESS_TOKEN)
                        },
                    )
                }
            },
        )
        .build()

    @Inject
    private lateinit var pusher: ShipbobShipmentPusher

    @Inject
    private lateinit var pushJobHandler: ShipbobShipmentPushJobHandler

    @Inject
    private lateinit var shipbobOrderResolver: ShipbobOrderResolver

    @Inject
    private lateinit var shipbobShipmentPushStore: ShipbobShipmentPushStore

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var jobLocker: FakeJobLocker

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandOrderConsumer: ShippingBrandOrderBatchReplicatedEntityEventConsumer

    @Inject
    private lateinit var addressConsumer: ShippingAddressBatchReplicatedEntityEventConsumer

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var fulfillmentShipmentEventsService: FakeFulfillmentShipmentEventsService

    @Inject
    private lateinit var fulfillmentShipmentDbSeeder: FulfillmentShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
    private val brandToken = Token.generate<BRAND>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @After
    fun releaseCreateLock() {
        jobLocker.reasonForNotAcquiringLock = null
    }

    @Test
    fun `does nothing when no box is waiting`() {
        val fulfillmentRequestToken = seedBatchedRequest()

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("No ShipBob boxes waiting for ${fulfillmentRequestToken.id}")
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
    }

    @Test
    fun `skips the run and leaves saved boxes waiting when the push is paused`() {
        settingsMutator.writeSingleValue(ENABLE_SHIPBOB_SHIPMENT_PUSH_261112, false)
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101)))

        val result = pushJobHandler.handle(ShipbobShipmentPushJob(fulfillmentRequestToken))

        assertThat(result).isEqualTo(JobRun.skip("ShipBob shipment push is paused"))
        assertThat(createdExternalShipmentIds()).isEmpty()
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThatRunOutcome(PushOutcome.PAUSED)
    }

    @Test
    fun `finishes without a retry when the fulfillment request has no fulfillment order`() {
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()

        val result = pushJobHandler.handle(ShipbobShipmentPushJob(fulfillmentRequestToken))

        assertThat(result).isEqualTo(
            JobRun.done("No fulfillment order found for fulfillment request ${fulfillmentRequestToken.id}"),
        )
        assertThatRunOutcome(PushOutcome.NO_FULFILLMENT_ORDER)
        assertThat(TestErrorAppender.takeLastMessage()).isEqualTo("No fulfillment order found for a ShipBob push")
    }

    @Test
    fun `retries later when another job holds the create lock`() {
        jobLocker.reasonForNotAcquiringLock = "held"
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101)))

        val result = pushJobHandler.handle(ShipbobShipmentPushJob(fulfillmentRequestToken))

        assertThat(result).isEqualTo(
            JobRun.tryLater(message = "ShipBob shipment create lock held for ${fulfillmentRequestToken.id}"),
        )
        assertThat(createdExternalShipmentIds()).isEmpty()
    }

    @Test
    fun `ignores boxes already excluded from the push`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        fulfillmentShipmentDbSeeder.seedExcluded(
            fulfillmentRequestToken = fulfillmentRequestToken,
            reason = FulfillmentShipmentPushExclusionReason.TRACKING_CODE_IN_USE,
        )
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101)))

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(createdExternalShipmentIds()).containsExactly("101")
    }

    @Test
    fun `creates billed batched boxes with Faire's parent account and no fee estimate`() {
        secretConfigVars.overrideSecret(BackendSecretConfigKey.SHIPBOB_PAT_TOKEN, PARENT_ACCOUNT_TOKEN)
        val fulfillmentRequestToken = seedRequest(fulfillmentOrderToken.id, addressToken = seedResidentialAddress())
        val boxIds = listOf("101", "102")
        seedSavedBoxes(fulfillmentRequestToken, boxIds)
        givenBilled(boxIds)
        givenOrder(boxIds.map { shipment(it.toLong(), carrier = "FedEx", carrierService = "Home Delivery®") })

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(createdPrices()).containsExactlyInAnyOrderElementsOf(boxIds.map { it to moneyOf(1000L, "USD") })
        assertThat(shipbobServiceApi.getLastGetOrderAuthorization()).isEqualTo("Bearer $PARENT_ACCOUNT_TOKEN")
        assertThat(exclusionReasons(fulfillmentRequestToken).values).containsOnlyNulls()
    }

    @Test
    fun `creates brand boxes with the brand account and estimates only the missing residential charge`() {
        val addressToken = seedResidentialAddress()
        val fulfillmentRequestToken = seedBrandRequest(trackingSyncEnabled = true, addressToken = addressToken)
        val boxIds = listOf("101", "102", "103", "104")
        seedSavedBoxes(fulfillmentRequestToken, boxIds)
        givenBilled(boxIds)
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(
                shipmentId = 102,
                amount = 3.20,
                transactionId = "residential_102",
                transactionFee = "Residential Surcharge",
            ),
        )
        givenOrder(
            boxIds.map { id ->
                shipment(id.toLong(), carrier = "FedEx", carrierService = if (id == "104") "Ground" else "Home Delivery®")
            },
        )

        push(fulfillmentRequestToken)

        assertThat(createdPrices()).containsExactlyInAnyOrder(
            "101" to moneyOf(1306L, "USD"),
            "102" to moneyOf(1320L, "USD"),
            "103" to moneyOf(1306L, "USD"),
            "104" to moneyOf(1000L, "USD"),
        )
        assertThat(shipbobServiceApi.getLastGetOrderAuthorization()).isEqualTo("Bearer $BRAND_ACCESS_TOKEN")
    }

    @Test
    fun `excludes every box when the brand has tracking sync off`() {
        val fulfillmentRequestToken = seedBrandRequest(trackingSyncEnabled = false)
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf(
                "101" to FulfillmentShipmentPushExclusionReason.TRACKING_SYNC_DISABLED,
                "102" to FulfillmentShipmentPushExclusionReason.TRACKING_SYNC_DISABLED,
            ),
        )
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
    }

    @Test
    fun `waits while any box is unbilled`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101), shipment(102)))

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Waiting for billing on ${fulfillmentRequestToken.id}")
        assertThat(createdExternalShipmentIds()).isEmpty()
        assertThat(exclusionReasons(fulfillmentRequestToken).values).containsOnlyNulls()
    }

    @Test
    fun `stops retrying a box unbilled for 15 days and creates its billed siblings on the next run`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101), shipment(102)))
        clock.advance(Duration.standardDays(15))

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo(
            "Stopped retrying ShipBob boxes 102 for ${fulfillmentRequestToken.id}: " +
                "Waiting for billing on ${fulfillmentRequestToken.id}",
        )
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to null, "102" to FulfillmentShipmentPushExclusionReason.RETRY_WINDOW_EXPIRED),
        )
        assertThat(createdExternalShipmentIds()).isEmpty()

        push(fulfillmentRequestToken)

        assertThat(createdExternalShipmentIds()).containsExactly("101")
    }

    @Test
    fun `stops retrying a saved box ShipBob has not labeled in 15 days`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenOrder(
            listOf(shipment(101, status = ShipbobShipmentStatus.PROCESSING, hasTracking = false)),
            status = ShipbobOrderStatus.PROCESSING,
        )
        clock.advance(Duration.standardDays(15))

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to FulfillmentShipmentPushExclusionReason.RETRY_WINDOW_EXPIRED),
        )
        assertThat(createdExternalShipmentIds()).isEmpty()
    }

    @Test
    fun `stops retrying a box that has kept failing for 15 days and rethrows the failure`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        clock.advance(Duration.standardDays(15))
        seedSavedBoxes(fulfillmentRequestToken, listOf("102"))
        givenBilled(listOf("101", "102"))
        givenOrder(listOf(shipment(101), shipment(102)))
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId("101", IllegalStateException("Backend down"))

        assertThatThrownBy { push(fulfillmentRequestToken) }.hasMessage("Backend down")

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to FulfillmentShipmentPushExclusionReason.RETRY_WINDOW_EXPIRED, "102" to null),
        )
    }

    @Test
    fun `excludes an unbilled box ShipBob cancelled and creates its billed siblings`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101"))
        givenOrder(
            listOf(shipment(101), shipment(102, status = ShipbobShipmentStatus.CANCELLED)),
            status = ShipbobOrderStatus.PARTIALLY_FULFILLED,
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to null, "102" to FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR),
        )
        assertThat(createdExternalShipmentIds()).containsExactly("101")
    }

    @Test
    fun `excludes every box when the ShipBob order is cancelled`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(listOf(shipment(101), shipment(102)), status = ShipbobOrderStatus.CANCELLED)

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf(
                "101" to FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR,
                "102" to FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR,
            ),
        )
        assertThat(createdExternalShipmentIds()).isEmpty()
    }

    @Test
    fun `creates billed labeled boxes before ShipBob ships the order`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(
            listOf(shipment(101, status = ShipbobShipmentStatus.LABELED_CREATED)),
            status = ShipbobOrderStatus.PROCESSING,
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(createdExternalShipmentIds()).containsExactly("101")
    }

    @Test
    fun `excludes cancelled and exception boxes, leaves a box missing from the order waiting and creates the rest`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102", "103", "104"))
        givenBilled(listOf("101", "102", "103", "104"))
        givenOrder(
            listOf(
                shipment(101),
                shipment(102, status = ShipbobShipmentStatus.CANCELLED),
                shipment(103, status = ShipbobShipmentStatus.EXCEPTION),
            ),
            status = ShipbobOrderStatus.PARTIALLY_FULFILLED,
        )

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf(
                "101" to null,
                "102" to FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR,
                "103" to FulfillmentShipmentPushExclusionReason.EXCEPTION_AT_VENDOR,
                "104" to null,
            ),
        )
        assertThat(createdExternalShipmentIds()).containsExactly("101")
        assertThatRunOutcome(PushOutcome.CREATED)
        MetricAssert.assertThatMetric(BoxExcluded)
            .withLabels(
                BoxExcluded.Labels.REASON withValue FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR,
                BoxExcluded.Labels.ALERTS withValue false,
            )
            .hasCountOf(1)
    }

    @Test
    fun `waits on a box the shipped webhook saved before the ShipBob order lists it`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(), status = ShipbobOrderStatus.PROCESSING)

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("ShipBob order $EXTERNAL_ORDER_ID does not list boxes 101 yet")
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThat(createdExternalShipmentIds()).isEmpty()
        assertThatRunOutcome(PushOutcome.WAITING_FOR_SHIPBOB)
    }

    @Test
    fun `creates a box once the ShipBob order lists it`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(
            listOf(shipment(101, status = ShipbobShipmentStatus.PROCESSING, hasTracking = false)),
            status = ShipbobOrderStatus.PROCESSING,
        )

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null, "102" to null))
        assertThat(createdExternalShipmentIds()).isEmpty()

        givenOrder(listOf(shipment(101), shipment(102)))

        push(fulfillmentRequestToken)

        assertThat(createdExternalShipmentIds()).containsExactlyInAnyOrder("101", "102")
    }

    @Test
    fun `excludes a box the ShipBob order has not listed for 6 hours and creates the rest`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(listOf(shipment(101)))
        clock.advance(Duration.standardHours(6))

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to null, "102" to FulfillmentShipmentPushExclusionReason.MISSING_FROM_VENDOR_ORDER),
        )
        assertThat(createdExternalShipmentIds()).containsExactly("101")
        MetricAssert.assertThatMetric(BoxExcluded)
            .withLabels(
                BoxExcluded.Labels.REASON withValue FulfillmentShipmentPushExclusionReason.MISSING_FROM_VENDOR_ORDER,
                BoxExcluded.Labels.ALERTS withValue true,
            )
            .hasCountOf(1)
    }

    @Test
    fun `excludes every box when the fulfillment request has no ShipBob order id`() {
        val fulfillmentRequestToken = seedRequest(fulfillmentOrderToken.id, externalOrderId = null)
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf(
                "101" to FulfillmentShipmentPushExclusionReason.MISSING_VENDOR_ORDER_ID,
                "102" to FulfillmentShipmentPushExclusionReason.MISSING_VENDOR_ORDER_ID,
            ),
        )
        assertThatRunOutcome(PushOutcome.EXCLUDED)
        MetricAssert.assertThatMetric(BoxExcluded)
            .withLabels(
                BoxExcluded.Labels.REASON withValue FulfillmentShipmentPushExclusionReason.MISSING_VENDOR_ORDER_ID,
                BoxExcluded.Labels.ALERTS withValue true,
            )
            .hasCountOf(2)
    }

    @Test
    fun `repoints the request at the order matching its reference id when ShipBob no longer finds the stored order`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101)), id = RECOVERED_ORDER_ID, referenceId = fulfillmentRequestToken.id)

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(createdExternalShipmentIds()).containsExactly("101")
        assertThat(storedExternalOrderId(fulfillmentRequestToken)).isEqualTo(RECOVERED_ORDER_ID.toString())
    }

    @Test
    fun `excludes every box when the order matching the reference id of a missing order is cancelled`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenOrder(
            listOf(shipment(101)),
            status = ShipbobOrderStatus.CANCELLED,
            id = RECOVERED_ORDER_ID,
            referenceId = fulfillmentRequestToken.id,
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("ShipBob order $RECOVERED_ORDER_ID is cancelled")
        assertThat(exclusionReasons(fulfillmentRequestToken))
            .isEqualTo(mapOf("101" to FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR))
        assertThat(storedExternalOrderId(fulfillmentRequestToken)).isEqualTo(RECOVERED_ORDER_ID.toString())
    }

    @Test
    fun `fails without excluding boxes when ShipBob finds no order for a request whose order is missing`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))

        assertThatThrownBy { push(fulfillmentRequestToken) }
            .hasMessage("ShipBob has no order $EXTERNAL_ORDER_ID for ${fulfillmentRequestToken.id}")

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThat(storedExternalOrderId(fulfillmentRequestToken)).isEqualTo(EXTERNAL_ORDER_ID)
    }

    @Test
    fun `skips without excluding boxes when the ShipBob order can't be read`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        shipbobServiceApi.setOrderUnreadable(EXTERNAL_ORDER_ID.toLong())

        val result = pushJobHandler.handle(ShipbobShipmentPushJob(fulfillmentRequestToken))

        assertThat(result).isEqualTo(
            JobRun.skip("Couldn't read ShipBob order $EXTERNAL_ORDER_ID for ${fulfillmentRequestToken.id}"),
        )
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThatRunOutcome(PushOutcome.UNREADABLE_VENDOR_ORDER)
        assertThat(TestErrorAppender.takeLastMessage())
            .isEqualTo("Couldn't read the ShipBob order for a push, not retrying until the next sweep")
    }

    @Test
    fun `recovering a missing order leaves a fulfillment request that another run already repointed`() {
        val fulfillmentRequestToken = seedRequest(fulfillmentOrderToken.id, externalOrderId = REPOINTED_ORDER_ID)
        givenOrder(listOf(shipment(101)), id = RECOVERED_ORDER_ID, referenceId = fulfillmentRequestToken.id)

        val resolution = shipbobOrderResolver.resolveOrder(
            credentialContext = ParentAccount(FaireAccount.SHIPBOB),
            fulfillmentRequestToken = fulfillmentRequestToken,
            storedExternalOrderId = EXTERNAL_ORDER_ID,
        )

        assertThat((resolution as ShipbobOrderResolver.Result.Found).order.id).isEqualTo(RECOVERED_ORDER_ID)
        assertThat(storedExternalOrderId(fulfillmentRequestToken)).isEqualTo(REPOINTED_ORDER_ID)
    }

    @Test
    fun `fails without excluding boxes when ShipBob has multiple live orders for a request whose order is missing`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101)), id = RECOVERED_ORDER_ID, referenceId = fulfillmentRequestToken.id)
        givenOrder(listOf(shipment(102)), id = RECOVERED_ORDER_ID + 1, referenceId = fulfillmentRequestToken.id)

        assertThatThrownBy { push(fulfillmentRequestToken) }.hasMessage(
            "ShipBob has no order $EXTERNAL_ORDER_ID but multiple live orders for ${fulfillmentRequestToken.id}: " +
                "$RECOVERED_ORDER_ID,${RECOVERED_ORDER_ID + 1}",
        )

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThat(createdExternalShipmentIds()).isEmpty()
        assertThat(storedExternalOrderId(fulfillmentRequestToken)).isEqualTo(EXTERNAL_ORDER_ID)
    }

    @Test
    fun `saves a labeled box it has not seen and waits for its billing`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101), shipment(102, status = ShipbobShipmentStatus.LABELED_CREATED)))

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Saved 1 new ShipBob boxes for $EXTERNAL_ORDER_ID")
        assertThat(exclusionReasons(fulfillmentRequestToken).keys).containsExactlyInAnyOrder("101", "102")
        assertThat(createdExternalShipmentIds()).isEmpty()
    }

    @Test
    fun `creates its boxes when a box on the order belongs to another fulfillment request`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        fulfillmentShipmentDbSeeder.seedLinked(Token.generate(), externalShipmentId = "102")
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101), shipment(102)))

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(createdExternalShipmentIds()).containsExactly("101")
    }

    @Test
    fun `does not save a box ShipBob has not labeled`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(
            listOf(shipment(101), shipment(102, status = ShipbobShipmentStatus.PROCESSING, hasTracking = false)),
            status = ShipbobOrderStatus.PARTIALLY_FULFILLED,
        )

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThat(createdExternalShipmentIds()).containsExactly("101")
    }

    @Test
    fun `creates the labeled boxes and leaves a saved box ShipBob has not labeled waiting`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101"))
        givenOrder(
            listOf(shipment(101), shipment(102, status = ShipbobShipmentStatus.PROCESSING, hasTracking = false)),
            status = ShipbobOrderStatus.PROCESSING,
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(createdExternalShipmentIds()).containsExactly("101")
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null, "102" to null))
    }

    @Test
    fun `waits without checking billing while no saved box has a label`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(
            listOf(shipment(101, status = ShipbobShipmentStatus.LABELED_CREATED, hasTracking = false)),
            status = ShipbobOrderStatus.PROCESSING,
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("ShipBob has not labeled or released the boxes of $EXTERNAL_ORDER_ID")
        assertThat(createdExternalShipmentIds()).isEmpty()
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
        assertThatRunOutcome(PushOutcome.WAITING_FOR_SHIPBOB)
    }

    @Test
    fun `waits on a labeled box ShipBob holds`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(
            listOf(shipment(101, status = ShipbobShipmentStatus.ON_HOLD)),
            status = ShipbobOrderStatus.PROCESSING,
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("ShipBob has not labeled or released the boxes of $EXTERNAL_ORDER_ID")
        assertThat(createdExternalShipmentIds()).isEmpty()
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThatRunOutcome(PushOutcome.WAITING_FOR_SHIPBOB)
    }

    @Test
    fun `creates the released labeled boxes and leaves a held box waiting`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(
            listOf(shipment(101), shipment(102, status = ShipbobShipmentStatus.ON_HOLD)),
            status = ShipbobOrderStatus.PROCESSING,
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(createdExternalShipmentIds()).containsExactly("101")
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null, "102" to null))
    }

    @Test
    fun `creates the shipped boxes when the ShipBob order is in exception`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(
            listOf(shipment(101), shipment(102, status = ShipbobShipmentStatus.EXCEPTION)),
            status = ShipbobOrderStatus.EXCEPTION,
        )

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to null, "102" to FulfillmentShipmentPushExclusionReason.EXCEPTION_AT_VENDOR),
        )
        assertThat(createdExternalShipmentIds()).containsExactly("101")
    }

    @Test
    fun `excludes boxes with no linkable products`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(listOf(shipment(101), shipment(102, referenceId = null)))

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to null, "102" to FulfillmentShipmentPushExclusionReason.NO_LINKABLE_PRODUCTS),
        )
        assertThat(createdExternalShipmentIds()).containsExactly("101")
    }

    @Test
    fun `excludes every box the backend refuses for the brand order state`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(listOf(shipment(101), shipment(102)))
        givenBrandOrderRefusal(listOf("101", "102"))

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Backend refused ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf(
                "101" to FulfillmentShipmentPushExclusionReason.BRAND_ORDER_REFUSED,
                "102" to FulfillmentShipmentPushExclusionReason.BRAND_ORDER_REFUSED,
            ),
        )
    }

    @Test
    fun `excludes with an alerting reason a box the backend refuses for a brand order fulfilled outside FBF`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101)))
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId(
            "101",
            badRequest("Cannot mix fulfillment methods. Brand order contains non-FBF shipments."),
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Backend refused ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(exclusionReasons(fulfillmentRequestToken))
            .isEqualTo(mapOf("101" to FulfillmentShipmentPushExclusionReason.FULFILLED_OUTSIDE_FBF))
        assertThat(FulfillmentShipmentPushExclusionReason.FULFILLED_OUTSIDE_FBF.alerts).isTrue()
        assertThat(TestErrorAppender.takeLastMessage()).isEqualTo(RefusalType.FULFILLED_OUTSIDE_FBF.logMessage)
    }

    @Test
    fun `marks a refused box added after the order shipped when another box is linked`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        fulfillmentShipmentDbSeeder.seedLinked(fulfillmentRequestToken, externalShipmentId = "101")
        seedSavedBoxes(fulfillmentRequestToken, listOf("102"))
        givenBilled(listOf("102"))
        givenOrder(listOf(shipment(101), shipment(102)))
        givenBrandOrderRefusal(listOf("102"))

        push(fulfillmentRequestToken)

        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to null, "102" to FulfillmentShipmentPushExclusionReason.ADDED_AFTER_ORDER_SHIPPED),
        )
    }

    @Test
    fun `excludes only the box whose tracking code is in use and counts the run as created`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(listOf(shipment(101), shipment(102)))
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId(
            "101",
            badRequest("Tracking code 1Z101 was used for another order"),
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to FulfillmentShipmentPushExclusionReason.TRACKING_CODE_IN_USE, "102" to null),
        )
        assertThat(createdExternalShipmentIds()).containsExactly("102")
    }

    @Test
    fun `links a box the backend refuses as an update once a delayed retry finds its shipment`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101"))
        givenBilled(listOf("101"))
        givenOrder(listOf(shipment(101)))
        fulfillmentShipmentEventsService.throwExceptionOnceForExternalShipmentId("101", badRequest(UPDATE_REJECTION_MESSAGE))
        val startedAt = clock.currentDateTime()

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(createdExternalShipmentIds()).containsExactly("101")
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
        assertThat(clock.currentDateTime()).isEqualTo(startedAt.plus(Duration.standardSeconds(30)))
    }

    @Test
    fun `excludes a box the backend still refuses as an update after the retry and creates the rest`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, listOf("101", "102"))
        givenBilled(listOf("101", "102"))
        givenOrder(listOf(shipment(101), shipment(102)))
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId("101", badRequest(UPDATE_REJECTION_MESSAGE))

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(exclusionReasons(fulfillmentRequestToken)).isEqualTo(
            mapOf("101" to FulfillmentShipmentPushExclusionReason.SHIPMENT_UPDATE_REJECTED, "102" to null),
        )
        assertThat(createdExternalShipmentIds()).containsExactly("102")
        MetricAssert.assertThatMetric(BoxExcluded)
            .withLabels(
                BoxExcluded.Labels.REASON withValue FulfillmentShipmentPushExclusionReason.SHIPMENT_UPDATE_REJECTED,
                BoxExcluded.Labels.ALERTS withValue true,
            )
            .hasCountOf(1)
    }

    @Test
    fun `forwards a delivery recorded before creation once it links the box`() {
        val fulfillmentRequestToken = seedBoxesDeliveredBeforeCreation(listOf("101", "102"))
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId(
            "102",
            badRequest("Tracking code 1Z102 was used for another order"),
        )

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(deliveredUpdates()).containsExactly("101" to DELIVERED_AT.millis)
        assertThat(pendingDeliveries(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null, "102" to DELIVERED_AT.millis))
    }

    @Test
    fun `forwards the pending delivery of a linked box even when the push throws`() {
        val fulfillmentRequestToken = seedBatchedRequest()
        val linkedBoxToken = fulfillmentShipmentDbSeeder.seedUnlinked(fulfillmentRequestToken, externalShipmentId = "101")
        markSavedBoxesDelivered(listOf("101"))
        fulfillmentShipmentDbSeeder.link(linkedBoxToken)
        seedSavedBoxes(fulfillmentRequestToken, listOf("102"))
        givenBilled(listOf("102"))
        givenOrder(listOf(shipment(101), shipment(102)))
        fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId("102", IllegalStateException("Backend down"))

        assertThatThrownBy { push(fulfillmentRequestToken) }.hasMessage("Backend down")

        assertThat(deliveredUpdates()).containsExactly("101" to DELIVERED_AT.millis)
        assertThat(pendingDeliveries(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null, "102" to null))
    }

    @Test
    fun `logs an error and keeps a delivery the backend could not take for the next run`() {
        val fulfillmentRequestToken = seedBoxesDeliveredBeforeCreation(listOf("101"))
        fulfillmentShipmentEventsService.throwExceptionOnNextDeliveredUpdate(IllegalStateException("Backend down"))

        val firstResult = push(fulfillmentRequestToken)
        val errorAfterFirstRun = TestErrorAppender.takeLastMessage()
        val pendingAfterFirstRun = pendingDeliveries(fulfillmentRequestToken)
        val secondResult = push(fulfillmentRequestToken)

        assertThat(firstResult.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(errorAfterFirstRun).isEqualTo("Couldn't forward a ShipBob delivery, retrying on the next push")
        assertThat(pendingAfterFirstRun).isEqualTo(mapOf("101" to DELIVERED_AT.millis))
        assertThat(secondResult.message).isEqualTo("No ShipBob boxes waiting for ${fulfillmentRequestToken.id}")
        assertThat(deliveredUpdates()).containsExactly("101" to DELIVERED_AT.millis)
        assertThat(pendingDeliveries(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
    }

    @Test
    fun `logs an error and drops a delivery the backend rejects`() {
        val fulfillmentRequestToken = seedBoxesDeliveredBeforeCreation(listOf("101"))
        fulfillmentShipmentEventsService.throwExceptionOnNextDeliveredUpdate(badRequest("Shipment s_1 is cancelled"))

        val result = push(fulfillmentRequestToken)

        assertThat(result.message).isEqualTo("Created ShipBob boxes for ${fulfillmentRequestToken.id}")
        assertThat(TestErrorAppender.takeLastMessage()).isEqualTo("Backend rejected a ShipBob delivery, dropping it")
        assertThat(pendingDeliveries(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
    }

    @Test
    fun `logs an error and drops a delivery the backend could not take for 15 days`() {
        val fulfillmentRequestToken = seedBoxesDeliveredBeforeCreation(listOf("101"))
        clock.setNow(DELIVERED_AT.plus(Duration.standardDays(15)))
        fulfillmentShipmentEventsService.throwExceptionOnNextDeliveredUpdate(IllegalStateException("Backend down"))

        push(fulfillmentRequestToken)

        assertThat(TestErrorAppender.takeLastMessage())
            .isEqualTo("Couldn't forward a ShipBob delivery within the retry window, dropping it")
        assertThat(deliveredUpdates()).isEmpty()
        assertThat(pendingDeliveries(fulfillmentRequestToken)).isEqualTo(mapOf("101" to null))
    }

    private fun push(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): JobRun {
        return pusher.push(fulfillmentRequestToken, fulfillmentOrderToken)
    }

    private fun seedBatchedRequest(): Token<FULFILLMENT_REQUEST> = seedRequest(fulfillmentOrderToken.id)

    private fun seedBrandRequest(
        trackingSyncEnabled: Boolean,
        addressToken: Token<ADDRESS> = Token.generate(),
    ): Token<FULFILLMENT_REQUEST> {
        val brandOrderToken = seedBrandOrder()
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.SHIPMENT_TRACKING_SYNC,
                enabled = trackingSyncEnabled,
            )
        }
        return seedRequest(brandOrderToken.id, addressToken = addressToken)
    }

    private fun seedResidentialAddress(): Token<ADDRESS> {
        val token = Token.generate<ADDRESS>()
        addressConsumer.consumeBatch(
            listOf(
                AddressEvent(
                    token = token,
                    version = 1,
                    active = true,
                    source = Address.Source.USER,
                    name = null,
                    address1 = "123 Main St",
                    address2 = null,
                    postalCode = "94105",
                    city = "San Francisco",
                    stateOrProvince = null,
                    country = Country.USA,
                    instructions = null,
                    uspsType = Address.UspsType.RESIDENTIAL,
                ),
            ),
        )
        return token
    }

    private fun seedBrandOrder(): Token<BRAND_ORDER> {
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        brandOrderConsumer.consumeBatch(
            listOf(
                BrandOrderEvent(
                    token = brandOrderToken,
                    retailerToken = Token.generate<RETAILER>(),
                    brandToken = brandToken,
                    state = BrandOrder.State.PROCESSING,
                    items = listOf(),
                    isPurchaseOrder = false,
                    isSampleOrder = false,
                    isElevateOrder = false,
                    version = 1,
                    createdAt = clock.currentDateTime(),
                    updatedAt = clock.currentDateTime(),
                    brandContactedAt = null,
                    shippedAt = null,
                    isInvoiceOrder = false,
                    shippingAddressCountry = Country.USA,
                    shipFromCountry = Country.USA,
                    brandDiscounts = listOf(),
                    deliveredAt = null,
                    fulfilledBy = BrandOrder.FulfilledBy.FAIRE,
                ),
            ),
        )
        return brandOrderToken
    }

    private fun seedRequest(
        sourceOrderReferenceId: String,
        externalOrderId: String? = EXTERNAL_ORDER_ID,
        addressToken: Token<ADDRESS> = Token.generate(),
    ): Token<FULFILLMENT_REQUEST> {
        return transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = fulfillmentOrderToken,
                shippingAddressToken = addressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10_000, "USD"),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalOrderId = externalOrderId,
                sourceOrderReferenceId = sourceOrderReferenceId,
            ).token
        }
    }

    private fun seedSavedBoxes(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>, externalShipmentIds: List<String>) {
        for (externalShipmentId in externalShipmentIds) {
            fulfillmentShipmentDbSeeder.seedUnlinked(fulfillmentRequestToken, externalShipmentId = externalShipmentId)
        }
    }

    private fun seedBoxesDeliveredBeforeCreation(externalShipmentIds: List<String>): Token<FULFILLMENT_REQUEST> {
        val fulfillmentRequestToken = seedBatchedRequest()
        seedSavedBoxes(fulfillmentRequestToken, externalShipmentIds)
        linkSavedBoxesOnCreate()
        markSavedBoxesDelivered(externalShipmentIds)
        givenBilled(externalShipmentIds)
        givenOrder(externalShipmentIds.map { shipment(it.toLong()) })
        return fulfillmentRequestToken
    }

    private fun linkSavedBoxesOnCreate() {
        fulfillmentShipmentEventsService.linkCreatedShipmentsWith { shipment ->
            val token = savedBoxToken(shipment.externalShipmentId)
            if (token != null) {
                fulfillmentShipmentDbSeeder.link(token)
            }
            token
        }
    }

    private fun markSavedBoxesDelivered(externalShipmentIds: List<String>) {
        for (externalShipmentId in externalShipmentIds) {
            shipbobShipmentPushStore.markSavedBoxDelivered(externalShipmentId, DELIVERED_AT)
        }
    }

    private fun givenBilled(externalShipmentIds: List<String>) {
        for (externalShipmentId in externalShipmentIds) {
            shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = externalShipmentId.toInt()))
        }
    }

    private fun givenOrder(
        shipments: List<ShipbobShipment>,
        status: ShipbobOrderStatus = ShipbobOrderStatus.FULFILLED,
        id: Long = EXTERNAL_ORDER_ID.toLong(),
        referenceId: String? = null,
    ) {
        shipbobServiceApi.addOrder(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = id,
                referenceId = referenceId,
                status = status,
                shipments = shipments,
            ),
        )
    }

    private fun storedExternalOrderId(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): String? {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken).externalOrderId
        }
    }

    private fun givenBrandOrderRefusal(externalShipmentIds: List<String>) {
        for (externalShipmentId in externalShipmentIds) {
            fulfillmentShipmentEventsService.throwExceptionForExternalShipmentId(
                externalShipmentId,
                badRequest("FBF shipment creation refused for brand order b_1 in state CANCELED"),
            )
        }
    }

    private fun shipment(
        id: Long,
        status: ShipbobShipmentStatus = ShipbobShipmentStatus.COMPLETED,
        hasTracking: Boolean = true,
        referenceId: String? = productOptionToken.id,
        carrier: String = "UPS",
        carrierService: String? = null,
    ): ShipbobShipment {
        return ShipbobGetOrderTestHelpers.createShipbobShipment(
            id = id,
            status = status,
            tracking = ShipbobGetOrderTestHelpers.createShipbobShipmentTracking(trackingNumber = "1Z$id", carrier = carrier)
                .copy(carrierService = carrierService)
                .takeIf { hasTracking },
            products = listOf(ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = referenceId)),
        )
    }

    private fun createdExternalShipmentIds(): List<String> {
        return fulfillmentShipmentEventsService.getCreatedShipments().map { it.externalShipmentId }
    }

    private fun createdPrices(): List<Pair<String, FaireMoney>> {
        return fulfillmentShipmentEventsService.getCreatedShipments().map { it.externalShipmentId to it.fulfillmentPrice }
    }

    private fun exclusionReasons(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    ): Map<String?, FulfillmentShipmentPushExclusionReason?> {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .associate { it.externalShipmentId to it.pushExclusionReason }
        }
    }

    private fun savedBoxToken(externalShipmentId: String): Token<FULFILLMENT_SHIPMENT>? {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.singleOrNullByVendorAndExternalShipmentId(
                session,
                FulfillmentVendor.SHIPBOB,
                externalShipmentId,
            )?.token
        }
    }

    private fun deliveredUpdates(): List<Pair<String?, Long>> {
        return fulfillmentShipmentEventsService.getDeliveredUpdatesByToken().map { update ->
            val externalShipmentId = transactor.callPrimaryReadOnly { session ->
                FulfillmentShipmentQueries.findByToken(session, update.fulfillmentShipmentToken).externalShipmentId
            }
            externalShipmentId to update.deliveredAt.millis
        }
    }

    private fun pendingDeliveries(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): Map<String?, Long?> {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .associate { it.externalShipmentId to it.pendingDeliveredAt?.millis }
        }
    }

    private fun assertThatRunOutcome(outcome: PushOutcome) {
        MetricAssert.assertThatMetric(PushRun).withLabels(PushRun.Labels.OUTCOME withValue outcome).hasCountOf(1)
    }

    private fun badRequest(message: String): ApiException {
        return ApiException.externalException(statusCode = 400, message = message)
    }
}
