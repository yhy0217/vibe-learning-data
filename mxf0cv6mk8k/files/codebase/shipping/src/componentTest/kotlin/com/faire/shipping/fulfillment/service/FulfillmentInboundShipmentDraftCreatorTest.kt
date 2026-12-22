package com.faire.shipping.fulfillment.service

import com.faire.api.isBadRequest
import com.faire.api.isInternalServerError
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.settings.FulfillmentSetting
import com.faire.settings.SettingsMutator
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.FakeWireAdapterModule
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.CARRIER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.EXPECTED_ARRIVAL_DATE
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.EXPECTED_QUANTITY
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.OTHER_PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PRODUCT_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PURCHASE_ORDER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.TRACKING_NUMBER
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Instant

private const val DEFAULT_FULFILLMENT_CENTER_ID = "81"
private const val UNKNOWN_FULFILLMENT_CENTER_ID = "999"
private val NOW = DateTime(2026, 11, 2, 9, 0)
private val NOW_INSTANT = Instant.ofEpochMilli(NOW.millis)
private val BRAND_TOKEN = Token.generate<BRAND>()

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDraftCreatorTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            FakeWireAdapterModule,
        )
        .build()

    @Inject
    private lateinit var fulfillmentInboundShipmentDraftCreator: FulfillmentInboundShipmentDraftCreator

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private lateinit var defaultFulfillmentCenterToken: Token<FULFILLMENT_CENTER>

    @Before
    fun setUp() {
        clock.setNow(NOW)
        settingsMutator.writeSingleValue(
            FulfillmentSetting.SHIPBOB_DEFAULT_INBOUND_FULFILLMENT_CENTER_ID,
            DEFAULT_FULFILLMENT_CENTER_ID,
        )
        defaultFulfillmentCenterToken = fulfillmentCenterDbSeeder.seed(
            externalFulfillmentCenterId = DEFAULT_FULFILLMENT_CENTER_ID,
        )
    }

    @Test
    fun `create stores a brand portal draft with the default fulfillment center, its first status change, containers and items`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDraftCreator.create(
            brandToken = BRAND_TOKEN,
            requestedDraft = FulfillmentInboundShipmentDraftFactory.draft(
                packageType = PackageType.PALLET,
                packagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
                dangerousGoodsConfirmed = true,
                containers = listOf(
                    FulfillmentInboundShipmentDraftFactory.container(),
                    FulfillmentInboundShipmentDraftFactory.container(
                        trackingNumber = null,
                        items = listOf(
                            FulfillmentInboundShipmentDraftFactory.item(productOptionToken = OTHER_PRODUCT_OPTION_TOKEN),
                        ),
                    ),
                    FulfillmentInboundShipmentDraftFactory.container(items = listOf()),
                ),
            ),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(brandToken).isEqualTo(BRAND_TOKEN)
            assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
            assertThat(status).isEqualTo(Status.DRAFT)
            assertThat(createdVia).isEqualTo(CreatedVia.BRAND_PORTAL)
            assertThat(fulfillmentCenterToken).isEqualTo(defaultFulfillmentCenterToken)
            assertThat(packageType).isEqualTo(PackageType.PALLET)
            assertThat(packagingStrategy).isEqualTo(PackagingStrategy.ONE_SKU_PER_CONTAINER)
            assertThat(purchaseOrderNumber).isEqualTo(PURCHASE_ORDER_NUMBER)
            assertThat(expectedArrivalDate).isEqualTo(EXPECTED_ARRIVAL_DATE)
            assertThat(dangerousGoodsConfirmedAt).isEqualTo(NOW)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            with(single()) {
                assertThat(fromStatus).isNull()
                assertThat(toStatus).isEqualTo(Status.DRAFT)
                assertThat(recordedAt).isEqualTo(NOW_INSTANT)
            }
        }
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(map { it.containerNumber }).containsExactlyInAnyOrder(1, 2, 3)
            assertThat(map { it.containerType }).containsOnly(ContainerType.PALLET)
            assertThat(map { it.carrier }).containsOnly(CARRIER)
            assertThat(single { it.containerNumber == 1 }.trackingCode).isEqualTo(TRACKING_NUMBER)
            assertThat(single { it.containerNumber == 2 }.trackingCode).isNull()
        }
        val containerTokens = fulfillmentInboundShipmentTestHelper.findLiveContainerTokensByNumber(inboundShipmentToken)
        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(this).hasSize(2)
            assertThat(map { it.productToken }).containsOnly(PRODUCT_TOKEN)
            assertThat(map { it.expectedQuantity }).containsOnly(EXPECTED_QUANTITY)
            assertThat(single { it.productOptionToken == PRODUCT_OPTION_TOKEN }.inboundShipmentContainerToken)
                .isEqualTo(containerTokens.getValue(1))
            assertThat(single { it.productOptionToken == OTHER_PRODUCT_OPTION_TOKEN }.inboundShipmentContainerToken)
                .isEqualTo(containerTokens.getValue(2))
        }
    }

    @Test
    fun `create leaves the dangerous goods confirmation empty when the brand has not confirmed`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDraftCreator.create(
            brandToken = BRAND_TOKEN,
            requestedDraft = FulfillmentInboundShipmentDraftFactory.draft(dangerousGoodsConfirmed = false),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) { assertThat(dangerousGoodsConfirmedAt).isNull() }
    }

    @Test
    fun `create rejects a container token and writes nothing`() {
        val containerToken = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()
        val draft = FulfillmentInboundShipmentDraftFactory.draft(
            containers = listOf(FulfillmentInboundShipmentDraftFactory.container(inboundShipmentContainerToken = containerToken)),
        )

        assertThatThrownBy { fulfillmentInboundShipmentDraftCreator.create(brandToken = BRAND_TOKEN, requestedDraft = draft) }
            .isBadRequest("Container 1 has token ${containerToken.id}, which is not a live container of this shipment")
        fulfillmentInboundShipmentTestHelper.assertStoredHeaders(BRAND_TOKEN) { assertThat(this).isEmpty() }
    }

    @Test
    fun `create fails and writes nothing when no default fulfillment center is configured`() {
        settingsMutator.writeSingleValue(
            FulfillmentSetting.SHIPBOB_DEFAULT_INBOUND_FULFILLMENT_CENTER_ID,
            UNKNOWN_FULFILLMENT_CENTER_ID,
        )

        assertThatThrownBy {
            fulfillmentInboundShipmentDraftCreator.create(
                brandToken = BRAND_TOKEN,
                requestedDraft = FulfillmentInboundShipmentDraftFactory.draft(),
            )
        }
            .isInternalServerError("No active default inbound fulfillment center is configured")
        fulfillmentInboundShipmentTestHelper.assertStoredHeaders(BRAND_TOKEN) { assertThat(this).isEmpty() }
    }

    @Test
    fun `create rejects an invalid draft and writes nothing`() {
        val draft = FulfillmentInboundShipmentDraftFactory.draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(
                    items = List(2) { FulfillmentInboundShipmentDraftFactory.item() },
                ),
            ),
        )

        assertThatThrownBy { fulfillmentInboundShipmentDraftCreator.create(brandToken = BRAND_TOKEN, requestedDraft = draft) }
            .isBadRequest("Container 1 lists product option ${PRODUCT_OPTION_TOKEN.id} more than once")
        fulfillmentInboundShipmentTestHelper.assertStoredHeaders(BRAND_TOKEN) { assertThat(this).isEmpty() }
    }
}
