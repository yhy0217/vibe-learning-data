package com.faire.client.fake

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer
import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentPreferences
import com.faire.catalogs.products.fulfillment.getProductOptionFulfillmentPreferencesOrNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FakeCatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer:
        FakeCatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer

    @Test
    fun `drops duplicate barcodes from the list field`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken: Token<PRODUCT> = Token.generate()
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        serviceEventFixture.createProductOptionFulfillmentPreferences(
            productOptionToken = productOptionToken,
            productToken = productToken,
            brandToken = brandToken,
            fulfillmentBarcodes = listOf("Old_Barcode"),
        )

        catalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer
            .UpdateProductOptionFulfillmentPreferences(
                UpdateProductFulfillmentPreferencesRequest(
                    updates = listOf(
                        FulfillmentPreferencesUpdate(
                            productOptionToken = productOptionToken.id,
                            fulfillmentBarcodes = listOf("Barcode_A", "", "Barcode_A", "Barcode_B"),
                            updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                                .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                                .build(),
                        ),
                    ),
                ),
            )

        val updated = serviceEventFixture.getProductOptionFulfillmentPreferencesOrNull(productOptionToken)!!
        with(updated) {
            assertThat(fulfillmentBarcodes).containsExactly("Barcode_A", "Barcode_B")
        }
    }
}
