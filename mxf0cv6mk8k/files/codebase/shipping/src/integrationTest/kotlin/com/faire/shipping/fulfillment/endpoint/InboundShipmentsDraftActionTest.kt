package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isNotFound
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalGetOwningBrandsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.Clock
import com.faire.fulfillment.FulfillmentTestCatalogsServiceClient
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.proto.shipping.CancelInboundShipmentRequest
import com.faire.proto.shipping.CancelInboundShipmentResponse
import com.faire.proto.shipping.CreateInboundShipmentDraftRequest
import com.faire.proto.shipping.CreateInboundShipmentDraftResponse
import com.faire.proto.shipping.DeleteInboundShipmentDraftRequest
import com.faire.proto.shipping.InboundShipmentContainer
import com.faire.proto.shipping.InboundShipmentDraft
import com.faire.proto.shipping.InboundShipmentPackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.proto.shipping.InboundShipmentSubmissionIssue
import com.faire.proto.shipping.SaveInboundShipmentDraftRequest
import com.faire.proto.shipping.SaveInboundShipmentDraftResponse
import com.faire.proto.shipping.SubmitInboundShipmentRequest
import com.faire.proto.shipping.SubmitInboundShipmentResponse
import com.faire.proto.shipping.UpdateInboundShipmentTrackingRequest
import com.faire.proto.shipping.UpdateInboundShipmentTrackingResponse
import com.faire.settings.FulfillmentSetting
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.users.BrandUserTester
import com.faire.vendor.shipbob.FakeShipbobReceivingBoxCarrier
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobReceivingOrderTestHelpers
import com.faire.vendor.shipbob.models.ShipbobReceivingBox
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEFAULT_FULFILLMENT_CENTER_ID = "81"
private const val PURCHASE_ORDER_NUMBER = "PO-1"
private const val UPDATED_PURCHASE_ORDER_NUMBER = "PO-2"
private const val EXPECTED_QUANTITY = 12L
private const val EXTERNAL_ID = 10290L
private const val BOX_ID = 20290L
private const val CARRIER = "Old Dominion"
private const val TRACKING_NUMBER = "1Z999AA10123456784"
private val PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()

private val DRAFT = InboundShipmentDraft(
    purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
    packageType = InboundShipmentPackageType.PackageType.BOX,
    packagingStrategy = InboundShipmentPackagingStrategy.PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
    containers = listOf(
        InboundShipmentContainer(
            items = listOf(
                InboundShipmentContainer.Item(
                    productOptionToken = PRODUCT_OPTION_TOKEN.id,
                    productToken = PRODUCT_TOKEN.id,
                    expectedQuantity = EXPECTED_QUANTITY,
                ),
            ),
        ),
    ),
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class InboundShipmentsDraftActionTest {
    @MiskTestModule
    private val module = InboundShipmentsDraftTestModule()

    @Inject
    private lateinit var catalogsServiceClient: FulfillmentTestCatalogsServiceClient

    @Inject
    private lateinit var inboundShipmentsDraftAction: InboundShipmentsDraftAction

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var sessionBrandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandUserTester = brandUserTesterFactory.create()
        sessionBrandToken = brandUserTester.getBrandToken()
        settingsMutator.writeSingleValue(
            FulfillmentSetting.SHIPBOB_DEFAULT_INBOUND_FULFILLMENT_CENTER_ID,
            DEFAULT_FULFILLMENT_CENTER_ID,
        )
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = DEFAULT_FULFILLMENT_CENTER_ID)
    }

    @Test
    fun `create stores a draft for the session's brand and returns its details`() {
        brandUserTester.setUpSession()

        val inboundShipment = create().inboundShipment!!
        val inboundShipmentToken = inboundShipment.summary!!.token!!.toToken<FULFILLMENT_INBOUND_SHIPMENT>()

        assertThat(inboundShipment.containers.single().items.single().expectedQuantity).isEqualTo(EXPECTED_QUANTITY)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(brandToken).isEqualTo(sessionBrandToken)
            assertThat(purchaseOrderNumber).isEqualTo(PURCHASE_ORDER_NUMBER)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(single().expectedQuantity).isEqualTo(EXPECTED_QUANTITY.toInt())
        }
    }

    @Test
    fun `save updates the brand's draft and returns its details`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = sessionBrandToken)
        brandUserTester.setUpSession()

        val response = save(inboundShipmentToken, DRAFT.copy(purchaseOrderNumber = UPDATED_PURCHASE_ORDER_NUMBER))

        with(response.inboundShipment!!.summary!!) {
            assertThat(token).isEqualTo(inboundShipmentToken.id)
            assertThat(purchaseOrderNumber).isEqualTo(UPDATED_PURCHASE_ORDER_NUMBER)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(purchaseOrderNumber).isEqualTo(UPDATED_PURCHASE_ORDER_NUMBER)
        }
    }

    @Test
    fun `delete soft-deletes the brand's draft`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = sessionBrandToken)
        brandUserTester.setUpSession()

        delete(inboundShipmentToken)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) { assertThat(deletedAt).isNotNull() }
    }

    @Test
    fun `submit saves the draft and returns an issue for a product without a fulfillment barcode`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = sessionBrandToken)
        stubSessionBrandOwnsProduct()
        catalogsServiceClient.preferencesResponse = GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                PRODUCT_OPTION_TOKEN.id to FulfillmentPreferences(productOptionToken = PRODUCT_OPTION_TOKEN.id),
            ),
        )
        brandUserTester.setUpSession()

        val response = submit(inboundShipmentToken, submittableDraft())

        with(response.issues.single()) {
            assertThat(containerToken).isEqualTo(response.inboundShipment!!.containers.single().token)
            assertThat(productOptionToken).isEqualTo(PRODUCT_OPTION_TOKEN.id)
            assertThat(issueCode).isEqualTo(InboundShipmentSubmissionIssue.IssueCode.MISSING_BARCODE)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.DRAFT)
        }
    }

    @Test
    fun `submit does not find another brand's draft and leaves it a draft`() {
        val otherBrandDraftToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = Token.generate())
        stubSessionBrandOwnsProduct()
        brandUserTester.setUpSession()

        assertThatThrownBy { submit(otherBrandDraftToken, submittableDraft()) }.isNotFound("Inbound shipment not found")
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(otherBrandDraftToken) {
            assertThat(status).isEqualTo(Status.DRAFT)
        }
    }

    @Test
    fun `cancel cancels the brand's awaiting shipment in ShipBob and returns it as cancelled`() {
        fulfillmentTestHelper.simulateBrandOnboarding(sessionBrandToken)
        shipbobServiceApi.addReceivingOrder(
            ShipbobReceivingOrderTestHelpers.createShipbobWarehouseReceivingOrder(id = EXTERNAL_ID),
        )
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = sessionBrandToken,
            status = Status.AWAITING,
            externalId = EXTERNAL_ID.toString(),
        )
        brandUserTester.setUpSession()

        val response = cancel(inboundShipmentToken)

        assertThat(response.inboundShipment!!.summary!!.status).isEqualTo(Status.CANCELLED)
        assertThat(shipbobServiceApi.getCancelReceivingOrderIds()).containsExactly(EXTERNAL_ID.toString())
    }

    @Test
    fun `update-tracking sends the tracking to ShipBob and returns the shipment with it`() {
        fulfillmentTestHelper.simulateBrandOnboarding(sessionBrandToken)
        shipbobServiceApi.addReceivingOrder(
            ShipbobReceivingOrderTestHelpers.createShipbobWarehouseReceivingOrder(id = EXTERNAL_ID),
            boxes = listOf(
                ShipbobReceivingBox(
                    boxId = BOX_ID,
                    boxNumber = 1,
                    boxStatus = "Awaiting",
                    arrivedDate = null,
                    countingStartedDate = null,
                    receivedDate = null,
                    trackingNumber = null,
                    boxItems = null,
                ),
            ),
        )
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = sessionBrandToken,
            status = Status.AWAITING,
            externalId = EXTERNAL_ID.toString(),
        )
        val containerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 1,
        )
        brandUserTester.setUpSession()

        val response = updateTracking(inboundShipmentToken, containerToken)

        with(response.inboundShipment!!) {
            assertThat(carrier).isEqualTo(CARRIER)
            assertThat(containers.single().trackingNumber).isEqualTo(TRACKING_NUMBER)
        }
        assertThat(shipbobServiceApi.getReceivingBoxCarriers(EXTERNAL_ID)).isEqualTo(
            mapOf(1 to FakeShipbobReceivingBoxCarrier(vendorCarrierName = "Other", otherCarrierName = CARRIER)),
        )
    }

    private fun stubSessionBrandOwnsProduct() {
        catalogsServiceClient.owningBrandsResponse = InternalGetOwningBrandsResponse(
            owningBrandProducts = listOf(
                InternalGetOwningBrandsResponse.BrandProductPair(
                    brandToken = sessionBrandToken.id,
                    productToken = PRODUCT_TOKEN.id,
                ),
            ),
            owningBrandOptions = listOf(
                InternalGetOwningBrandsResponse.BrandOptionPair(
                    brandToken = sessionBrandToken.id,
                    optionToken = PRODUCT_OPTION_TOKEN.id,
                ),
            ),
        )
    }

    private fun submittableDraft(): InboundShipmentDraft = DRAFT.copy(
        expectedArrivalDate = clock.currentDateTime().toLocalDate().plusDays(7).toString(),
        dangerousGoodsConfirmed = true,
    )

    private fun create(): CreateInboundShipmentDraftResponse = actionScopedRequestInformationProvider.enteringActionScope {
        inboundShipmentsDraftAction.createInboundShipmentDraft(CreateInboundShipmentDraftRequest(inboundShipmentDraft = DRAFT))
    }

    private fun cancel(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>): CancelInboundShipmentResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            inboundShipmentsDraftAction.cancelInboundShipment(
                CancelInboundShipmentRequest(inboundShipmentToken = inboundShipmentToken.id),
            )
        }

    private fun updateTracking(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        containerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
    ): UpdateInboundShipmentTrackingResponse = actionScopedRequestInformationProvider.enteringActionScope {
        inboundShipmentsDraftAction.updateInboundShipmentTracking(
            UpdateInboundShipmentTrackingRequest(
                inboundShipmentToken = inboundShipmentToken.id,
                carrier = CARRIER,
                containers = listOf(
                    UpdateInboundShipmentTrackingRequest.ContainerTracking(
                        containerToken = containerToken.id,
                        trackingNumber = TRACKING_NUMBER,
                    ),
                ),
            ),
        )
    }

    private fun delete(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>) {
        actionScopedRequestInformationProvider.enteringActionScope {
            inboundShipmentsDraftAction.deleteInboundShipmentDraft(
                DeleteInboundShipmentDraftRequest(inboundShipmentToken = inboundShipmentToken.id),
            )
        }
    }

    private fun save(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        draft: InboundShipmentDraft,
    ): SaveInboundShipmentDraftResponse = actionScopedRequestInformationProvider.enteringActionScope {
        inboundShipmentsDraftAction.saveInboundShipmentDraft(
            SaveInboundShipmentDraftRequest(inboundShipmentToken = inboundShipmentToken.id, inboundShipmentDraft = draft),
        )
    }

    private fun submit(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        draft: InboundShipmentDraft,
    ): SubmitInboundShipmentResponse = actionScopedRequestInformationProvider.enteringActionScope {
        inboundShipmentsDraftAction.submitInboundShipment(
            SubmitInboundShipmentRequest(inboundShipmentToken = inboundShipmentToken.id, inboundShipmentDraft = draft),
        )
    }
}

private class InboundShipmentsDraftTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestShippingCrdbAppModule()).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<CatalogsServiceClient>().to<FulfillmentTestCatalogsServiceClient>()
                    }
                },
            ),
        )
    }
}
