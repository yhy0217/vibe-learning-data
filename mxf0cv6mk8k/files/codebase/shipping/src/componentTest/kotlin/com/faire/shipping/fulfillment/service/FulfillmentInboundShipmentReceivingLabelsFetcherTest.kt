package com.faire.shipping.fulfillment.service

import com.faire.api.isConflict
import com.faire.api.isNotFound
import com.faire.api.isUnavailable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream

private const val EXTERNAL_ID = "10290"
private const val OTHER_BRAND_EXTERNAL_ID = "10291"
private const val DELETED_EXTERNAL_ID = "10292"
private val PDF_BYTES = PDDocument().use { document ->
    document.addPage(PDPage())
    document.documentInformation.title = "${EXTERNAL_ID}_BoxLabel.pdf"
    val output = ByteArrayOutputStream()
    document.save(output)
    output.toByteArray()
}
private val DELETED_AT = DateTime(2026, 11, 3, 9, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentReceivingLabelsFetcherTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            MockVendorClientModule,
        )
        .build()

    private object MockVendorClientModule : KAbstractModule() {
        override fun configure() {
            bind<FulfillmentVendorClient>().toInstance(mockk())
        }
    }

    @Inject
    private lateinit var receivingLabelsFetcher: FulfillmentInboundShipmentReceivingLabelsFetcher

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentVendorClient: FulfillmentVendorClient

    private val brandToken = Token.generate<BRAND>()

    @Before
    fun setUp() {
        clearMocks(fulfillmentVendorClient)
    }

    @Test
    fun `returns the labels pdf for a submitted shipment`() {
        val inboundShipmentToken = seedSubmittedShipment()
        every {
            fulfillmentVendorClient.fetchInboundShipmentReceivingLabels(brandToken, EXTERNAL_ID)
        } returns PDF_BYTES

        val receivingLabelsPdf = receivingLabelsFetcher.fetch(brandToken, inboundShipmentToken)

        assertThat(receivingLabelsPdf.fileName).isEqualTo("${EXTERNAL_ID}_ReceivingLabel.pdf")
        PDDocument.load(receivingLabelsPdf.pdfBytes).use { document ->
            assertThat(document.documentInformation.title).isEqualTo("${EXTERNAL_ID}_ReceivingLabel.pdf")
        }
    }

    @Test
    fun `throws conflict while ShipBob is still generating the labels`() {
        val inboundShipmentToken = seedSubmittedShipment()
        every {
            fulfillmentVendorClient.fetchInboundShipmentReceivingLabels(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.ReceivingLabelsNotReady()

        assertThatThrownBy { receivingLabelsFetcher.fetch(brandToken, inboundShipmentToken) }
            .isConflict("Receiving labels for this inbound shipment are not ready yet")
    }

    @Test
    fun `throws service unavailable when ShipBob rate limits the labels request`() {
        val inboundShipmentToken = seedSubmittedShipment()
        every {
            fulfillmentVendorClient.fetchInboundShipmentReceivingLabels(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.RateLimited()

        assertThatThrownBy { receivingLabelsFetcher.fetch(brandToken, inboundShipmentToken) }
            .isUnavailable("Too many requests to the fulfillment partner, try again in a minute")
    }

    @Test
    fun `throws conflict for a draft without a WRO id`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = brandToken)

        assertThatThrownBy { receivingLabelsFetcher.fetch(brandToken, inboundShipmentToken) }
            .isConflict("Inbound shipment has not been submitted yet")
    }

    @Test
    fun `throws not found for another brand's or a deleted shipment`() {
        val otherBrandToken = fulfillmentInboundShipmentDbSeeder.seed(externalId = OTHER_BRAND_EXTERNAL_ID)
        val deletedToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            externalId = DELETED_EXTERNAL_ID,
            deletedAt = DELETED_AT,
        )

        assertThatThrownBy { receivingLabelsFetcher.fetch(brandToken, otherBrandToken) }
            .isNotFound("Inbound shipment not found")
        assertThatThrownBy { receivingLabelsFetcher.fetch(brandToken, deletedToken) }
            .isNotFound("Inbound shipment not found")
    }

    private fun seedSubmittedShipment(): Token<FULFILLMENT_INBOUND_SHIPMENT> =
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, externalId = EXTERNAL_ID)
}
