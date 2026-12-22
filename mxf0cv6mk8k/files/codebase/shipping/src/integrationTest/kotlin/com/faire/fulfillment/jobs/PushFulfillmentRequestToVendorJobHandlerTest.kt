package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.product.BrandProductUpdate
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.client.fulfillment.FulfillmentOrderTags
import com.faire.shipping.fulfillment.jobs.PushFulfillmentRequestToVendorJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.FulfillmentRequestService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.ParsedFulfillmentItem
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobChannel
import com.faire.vendor.shipbob.models.ShipbobInventoryLevelItem
import com.faire.vendor.shipbob.models.ShipbobOrderTag
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RECIPIENT_NAME = "Test Recipient"
private const val PARENT_CHANNEL_ID = "347441"
private const val PAT_AUTHORIZATION = "Bearer test-pat-token"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class PushFulfillmentRequestToVendorJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    lateinit var pushFulfillmentRequestToVendorJobHandler: PushFulfillmentRequestToVendorJobHandler

    @Inject
    lateinit var clock: TestClock

    @Inject
    lateinit var catalogsServiceClient: CatalogsServiceClient

    @Inject
    lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    @CrdbDefaultCustom
    lateinit var transactor: Transactor

    @Inject
    lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    lateinit var fulfillmentRequestService: FulfillmentRequestService

    @Inject
    lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    lateinit var shippingBrandSeeder: ShippingBrandSeeder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        shipbobServiceApi.clearCreateOrderRequests()

        brandToken = Token.generate<BRAND>()

        shippingBrandSeeder.create(token = brandToken)

        val productResponse = catalogsServiceClient.createProduct(
            CreateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brandToken.id,
                    name = "Test Product",
                    unitMultiplier = 1,
                ),
            ),
        )

        simulateBrandOnboarding(brandToken)

        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 123, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )

        productToken = productResponse.product!!.token!!.toToken()
        productOptionToken = productResponse.product!!.options.first().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = productOptionToken,
                vendorProductId = "123",
                vendorInventoryId = "456",
                syncedAt = clock.currentDateTime(),
            )
        }
    }

    @Test
    fun `successfully pushes order to Shipbob and updates database`() {
        val shippingAddressToken = shippingAddressSeeder.create()

        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime().minusDays(1),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 5),
            ),
            sourceOrderReferenceId = brandOrderToken.id,
            recipientName = RECIPIENT_NAME,
        )

        val result = pushFulfillmentRequestToVendorJobHandler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertRequestPushed(fulfillmentRequestToken)

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            with(dbFulfillmentRequest) {
                assertThat(sourceOrderReferenceId).isEqualTo(brandOrderToken.id)
                assertThat(pushedAt).isEqualTo(clock.currentDateTime())
            }
        }
    }

    @Test
    fun `fulfillment-order-referenced request pushes via parent account`() {
        val shippingAddressToken = shippingAddressSeeder.create()
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.ORDER_SYNC,
                enabled = false,
            )
        }

        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime().minusDays(1),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 5),
            ),
            sourceOrderReferenceId = fulfillmentOrderToken.id,
            recipientName = RECIPIENT_NAME,
        )

        pushFulfillmentRequestToVendorJobHandler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        assertRequestPushed(fulfillmentRequestToken)

        assertThat(shipbobServiceApi.getLastOrderAuthorization()).isEqualTo(PAT_AUTHORIZATION)
        assertThat(shipbobServiceApi.getLastOrderChannelId()).isEqualTo(PARENT_CHANNEL_ID)
        with(shipbobServiceApi.getLastCreateOrderRequest()) {
            assertThat(orderNumber).isEqualTo(fulfillmentOrderToken.id)
            assertThat(referenceId).isEqualTo(fulfillmentRequestToken.id)
        }
    }

    @Test
    fun `fulfillment-order-referenced request with items from multiple brands pushes via parent account`() {
        val secondBrandToken = shippingBrandSeeder.create()
        val secondProduct = catalogsServiceClient.createProduct(
            CreateProductRequest(
                product = BrandProductUpdate(
                    brandToken = secondBrandToken.id,
                    name = "Second Brand Product",
                    unitMultiplier = 1,
                ),
            ),
        ).product!!
        val secondProductToken = secondProduct.token!!.toToken<PRODUCT>()
        val secondProductOptionToken = secondProduct.options.first().token!!.toToken<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = secondProductToken,
                productOptionToken = secondProductOptionToken,
                vendorProductId = "789",
                vendorInventoryId = "101",
                syncedAt = clock.currentDateTime(),
            )
        }

        val shippingAddressToken = shippingAddressSeeder.create()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime().minusDays(1),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 5),
                ParsedFulfillmentItem(productOptionToken = secondProductOptionToken, quantity = 2),
            ),
            sourceOrderReferenceId = fulfillmentOrderToken.id,
            recipientName = RECIPIENT_NAME,
        )

        pushFulfillmentRequestToVendorJobHandler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        assertRequestPushed(fulfillmentRequestToken)

        assertThat(shipbobServiceApi.getLastOrderAuthorization()).isEqualTo(PAT_AUTHORIZATION)
        assertThat(shipbobServiceApi.getLastOrderChannelId()).isEqualTo(PARENT_CHANNEL_ID)
        with(shipbobServiceApi.getLastCreateOrderRequest()) {
            assertThat(orderNumber).isEqualTo(fulfillmentOrderToken.id)
            assertThat(referenceId).isEqualTo(fulfillmentRequestToken.id)
            assertThat(products.map { it.referenceId }).containsExactlyInAnyOrder(
                productOptionToken.id.lowercase(),
                secondProductOptionToken.id.lowercase(),
            )
        }
    }

    @Test
    fun `pushes order tags to ShipBob`() {
        val shippingAddressToken = shippingAddressSeeder.create()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime().minusDays(1),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 5),
            ),
            sourceOrderReferenceId = brandOrderToken.id,
            recipientName = RECIPIENT_NAME,
            orderTags = listOf(FulfillmentOrderTags.FIRST_ORDER),
        )

        pushFulfillmentRequestToVendorJobHandler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        assertThat(shipbobServiceApi.getCreateOrderRequests()).hasSize(1)
        assertThat(shipbobServiceApi.getLastCreateOrderRequest().tags).containsExactly(
            ShipbobOrderTag(
                name = FulfillmentOrderTags.FIRST_ORDER,
                value = ShipbobOrderTag.FLAG_VALUE,
            ),
        )
    }

    @Test
    fun `does not push order tags to ShipBob when fulfillment request has none`() {
        val shippingAddressToken = shippingAddressSeeder.create()
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime().minusDays(1),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 5),
            ),
            sourceOrderReferenceId = brandOrderToken.id,
            recipientName = RECIPIENT_NAME,
        )

        pushFulfillmentRequestToVendorJobHandler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        assertThat(shipbobServiceApi.getCreateOrderRequests()).hasSize(1)
        assertThat(shipbobServiceApi.getLastCreateOrderRequest().tags).isEmpty()
    }

    @Test
    fun `successfully pushes order with tester and regular items to Shipbob`() {
        val shippingAddressToken = shippingAddressSeeder.create()

        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime().minusDays(1),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 6, itemType = FulfillmentRequestItemType.REGULAR),
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
            ),
            sourceOrderReferenceId = brandOrderToken.id,
            recipientName = RECIPIENT_NAME,
        )

        pushFulfillmentRequestToVendorJobHandler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            with(dbFulfillmentRequest) {
                assertThat(externalOrderId).isNotNull()
                assertThat(pushStatus).isEqualTo(PushStatus.PUSHED)
            }

            val requestItems = dbFulfillmentRequest.getFulfillmentRequestItems()
            assertThat(requestItems).hasSize(2)

            val regularItem = requestItems.single { it.itemType == FulfillmentRequestItemType.REGULAR }
            assertThat(regularItem.fulfillmentQuantity).isEqualTo(6L)

            with(requestItems.single { it.itemType == FulfillmentRequestItemType.TESTER }) {
                assertThat(fulfillmentQuantity).isEqualTo(1L)
                assertThat(fulfillmentProductVendorMatchToken)
                    .isEqualTo(regularItem.fulfillmentProductVendorMatchToken)
            }
        }
    }

    @Test
    fun `skips order push when ORDER_SYNC is not enabled`() {
        val shippingAddressToken = shippingAddressSeeder.create()
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.ORDER_SYNC,
                enabled = false,
            )
        }

        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime().minusDays(1),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 5),
            ),
            sourceOrderReferenceId = null,
            recipientName = RECIPIENT_NAME,
        )

        val job = PushFulfillmentRequestToVendorJob(fulfillmentRequestToken)
        val result = pushFulfillmentRequestToVendorJobHandler.handle(job)

        assertThat(result.state).isEqualTo(RunState.SKIPPED)

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            with(dbFulfillmentRequest) {
                assertThat(externalOrderId).isNull()
                assertThat(pushStatus).isEqualTo(PushStatus.NOT_PUSHED)
                assertThat(fulfillmentStatus).isEqualTo(FulfillmentStatus.NOT_STARTED)
            }
        }
    }

    @Test
    fun `throws a clear error when the referenced product vendor match was soft-deleted`() {
        val shippingAddressToken = shippingAddressSeeder.create()

        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime().minusDays(1),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = 5),
            ),
            sourceOrderReferenceId = null,
            recipientName = RECIPIENT_NAME,
        )

        // Simulate the data seeder tombstoning this match (e.g. a reseed sharing its vendor inventory id) while
        // this request is still pending.
        transactor.callPrimary { session ->
            val match = FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = productToken,
                productOptionToken = productOptionToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            dbFulfillmentProductVendorMatchesFactory.delete(session, match)
        }

        assertThatThrownBy {
            pushFulfillmentRequestToVendorJobHandler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("isDeleted=true")
    }

    @Test
    fun `pushes prepack fulfillment request item with pack referenceId`() {
        val shippingAddressToken = shippingAddressSeeder.create()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val productCollectionToken = Token.generate<PREPACK>()
        val prepackVendorMatchToken = transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = null,
                vendorProductId = "9001",
                vendorInventoryId = "90010",
                syncedAt = clock.currentDateTime(),
                prepackRecipe = PrepackRecipe(mapOf(productOptionToken to 3L)),
            ).token
        }
        shipbobServiceApi.addInventoryLevel(
            ShipbobInventoryLevelItem(
                inventoryId = 90010,
                name = "pack-${prepackVendorMatchToken.id.lowercase()}",
                sku = "pack-${prepackVendorMatchToken.id.lowercase()}",
                totalOnHandQuantity = 5,
                totalCommittedQuantity = 0,
                totalFulfillableQuantity = 5,
                totalSellableQuantity = 5,
                totalBackorderedQuantity = 0,
                totalAwaitingQuantity = 0,
                totalExceptionQuantity = 0,
                totalInternalTransferQuantity = 0,
            ),
        )

        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = FaireMoney(amountCents = 10000, currency = CurrencyUnit.USD.code),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(
                    productOptionToken = productOptionToken,
                    quantity = 6L,
                    productCollectionToken = productCollectionToken,
                    productToken = productToken,
                ),
            ),
            sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id,
            recipientName = RECIPIENT_NAME,
        )

        val result = pushFulfillmentRequestToVendorJobHandler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertRequestPushed(fulfillmentRequestToken)
        val pushedProducts = shipbobServiceApi.getCreateOrderRequests().single().products
        assertThat(pushedProducts).hasSize(1)
        assertThat(pushedProducts.single().referenceId).isEqualTo("pack-${prepackVendorMatchToken.id.lowercase()}")
        assertThat(pushedProducts.single().quantity).isEqualTo(2)
    }

    @Inject
    lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    private fun assertRequestPushed(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>) {
        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            with(dbFulfillmentRequest) {
                assertThat(externalOrderId).isNotNull()
                assertThat(pushStatus).isEqualTo(PushStatus.PUSHED)
                assertThat(fulfillmentStatus).isEqualTo(FulfillmentStatus.PROCESSING)
            }
        }
    }

    // Pure test-state seeding: write credentials + sync settings directly via the session-based
    // createOrUpdate overload.
    private fun simulateBrandOnboarding(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("valid_access_token"),
                refreshToken = SecretString("valid_refresh_token"),
                accessTokenExpiresAt = clock.currentDateTime().plusSeconds(3600),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(30),
            )
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.ORDER_SYNC,
                enabled = true,
            )
        }
    }
}
