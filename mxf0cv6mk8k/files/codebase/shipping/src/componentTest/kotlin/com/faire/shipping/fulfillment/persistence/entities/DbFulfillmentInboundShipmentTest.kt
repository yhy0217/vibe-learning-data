package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test
import javax.persistence.PersistenceException

private const val EXTERNAL_ID = "wro_123"
private const val VENDOR_STATUS = "Awaiting"
private const val PURCHASE_ORDER_NUMBER = "PO-1"
private const val BOX_LABELS_URI = "https://shipbob.com/labels/100234.pdf"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class DbFulfillmentInboundShipmentTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    private lateinit var dbFulfillmentInboundShipmentFactory: DbFulfillmentInboundShipment.Factory

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Test
    fun `factory can create and round-trip a DbFulfillmentInboundShipment`() {
        val brand = Token.generate<BRAND>()
        val arrivalDate = LocalDate(2026, 7, 1)

        val token = transactor.callPrimary { session ->
            dbFulfillmentInboundShipmentFactory.create(
                session = session,
                brandToken = brand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                status = Status.DRAFT,
                packageType = PackageType.BOX,
                packagingStrategy = PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN,
                createdVia = CreatedVia.BRAND_PORTAL,
                vendorId = EXTERNAL_ID,
                vendorStatus = VENDOR_STATUS,
                expectedArrivalDate = arrivalDate,
                purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
                boxLabelsUri = BOX_LABELS_URI,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbInboundShipment = session.createYawnCriteria(DbFulfillmentInboundShipmentTable) {
                addEq(it.token, token)
            }.uniqueResult()!!

            with(dbInboundShipment) {
                assertThat(this.token).isEqualTo(token)
                assertThat(brandToken).isEqualTo(brand)
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(status).isEqualTo(Status.DRAFT)
                assertThat(packageType).isEqualTo(PackageType.BOX)
                assertThat(packagingStrategy).isEqualTo(PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN)
                assertThat(createdVia).isEqualTo(CreatedVia.BRAND_PORTAL)
                assertThat(vendorId).isEqualTo(EXTERNAL_ID)
                assertThat(vendorStatus).isEqualTo(VENDOR_STATUS)
                assertThat(expectedArrivalDate).isEqualTo(arrivalDate)
                assertThat(purchaseOrderNumber).isEqualTo(PURCHASE_ORDER_NUMBER)
                assertThat(boxLabelsUri).isEqualTo(BOX_LABELS_URI)
                assertThat(fulfillmentCenterToken).isNull()
                assertThat(originalInboundShipmentToken).isNull()
                assertThat(version).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `dangerous goods confirmation time round-trips`() {
        val confirmedAt = DateTime(2026, 10, 26, 14, 30, 15, 123, DateTimeZone.UTC)

        val token = fulfillmentInboundShipmentDbSeeder.seed(dangerousGoodsConfirmedAt = confirmedAt)

        transactor.callPrimaryReadOnly { session ->
            val dbInboundShipment = session.createYawnCriteria(DbFulfillmentInboundShipmentTable) {
                addEq(it.token, token)
            }.uniqueResult()!!

            assertThat(dbInboundShipment.dangerousGoodsConfirmedAt!!.millis).isEqualTo(confirmedAt.millis)
        }
    }

    @Test
    fun `a completed WRO can reference the WRO it resolves via original_inbound_shipment_token`() {
        val brand = Token.generate<BRAND>()

        val (originalToken, resolvingToken) = transactor.callPrimary { session ->
            val dbOriginalInboundShipment = dbFulfillmentInboundShipmentFactory.create(
                session = session,
                brandToken = brand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                status = Status.COMPLETED_WITH_DISCREPANCIES,
                packageType = PackageType.PALLET,
                packagingStrategy = PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
                createdVia = CreatedVia.VENDOR_PORTAL,
                vendorId = "wro_original",
            )
            val dbResolvingInboundShipment = dbFulfillmentInboundShipmentFactory.create(
                session = session,
                brandToken = brand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                status = Status.DRAFT,
                packageType = PackageType.PALLET,
                packagingStrategy = PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
                createdVia = CreatedVia.BRAND_PORTAL,
                originalInboundShipmentToken = dbOriginalInboundShipment.token,
            )
            dbOriginalInboundShipment.token to dbResolvingInboundShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbResolvingInboundShipment = session.createYawnCriteria(DbFulfillmentInboundShipmentTable) {
                addEq(it.token, resolvingToken)
            }.uniqueResult()!!

            with(dbResolvingInboundShipment) {
                assertThat(originalInboundShipmentToken).isEqualTo(originalToken)
                assertThat(status).isEqualTo(Status.DRAFT)
            }
        }
    }

    @Test
    fun `unique constraint on fulfillment_vendor and external_id rejects duplicates`() {
        transactor.callPrimary { session ->
            dbFulfillmentInboundShipmentFactory.create(
                session = session,
                brandToken = Token.generate<BRAND>(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                status = Status.AWAITING,
                packageType = PackageType.BOX,
                packagingStrategy = PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN,
                createdVia = CreatedVia.VENDOR_PORTAL,
                vendorId = "wro_dup",
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                dbFulfillmentInboundShipmentFactory.create(
                    session = session,
                    brandToken = Token.generate<BRAND>(),
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    status = Status.AWAITING,
                    packageType = PackageType.BOX,
                    packagingStrategy = PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN,
                    createdVia = CreatedVia.VENDOR_PORTAL,
                    vendorId = "wro_dup",
                )
            }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `multiple drafts with null external_id coexist under the unique key`() {
        val brand = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            repeat(2) {
                dbFulfillmentInboundShipmentFactory.create(
                    session = session,
                    brandToken = brand,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    status = Status.DRAFT,
                    packageType = PackageType.BOX,
                    packagingStrategy = PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN,
                    createdVia = CreatedVia.BRAND_PORTAL,
                    vendorId = null,
                )
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val drafts = session.createYawnCriteria(DbFulfillmentInboundShipmentTable) {
                addEq(it.status, Status.DRAFT)
            }.list()

            assertThat(drafts).hasSize(2)
            assertThat(drafts.map { it.vendorId }).containsExactly(null, null)
        }
    }
}
