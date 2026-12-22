package com.faire.catalogs.products

import com.faire.api.BadRequestException
import com.faire.api.isBadRequest
import com.faire.catalogs.products.service.ProductUpdateConverter.toValidatedProductUpdate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductOptionUpdate
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val FULFILLMENT_BARCODE = "barcode-1"
private const val OTHER_FULFILLMENT_BARCODE = "barcode-2"

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductUpdateConverterTest {

    @Test
    fun `uses the passed productToken, not the proto token field`() {
        // The reason this converter takes an explicit productToken: the bulk-edit path resolves the
        // product from a selection rather than the proto. The legacy batch-update path always passes
        // the proto's own token, so no integration test can distinguish "uses param" from "uses
        // proto field" — only this unit test pins that behavior.
        val resolvedToken = Token.generate<PRODUCT>()
        val staleProtoToken = Token.generate<PRODUCT>()
        val productUpdate = ProductUpdate(token = staleProtoToken.id)

        val result = productUpdate.toValidatedProductUpdate(productToken = resolvedToken)

        assertThat(result.token).isEqualTo(resolvedToken)
    }

    @Test
    fun `rejects an option update with a null token`() {
        // The legacy API validates option tokens (with !!) before reaching the converter, so this
        // guard is only exercised here — it pins the converter's contract for the bulk-edit reuse.
        val productUpdate = ProductUpdate(
            options = listOf(ProductOptionUpdate(token = null)),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isInstanceOf(BadRequestException::class.java)
    }

    @Test
    fun `rejects customizations when not patching customizations`() {
        val productUpdate = ProductUpdate(
            customizations = listOf(ProductCustomization()),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isBadRequest("customizations must be empty when not patching")
    }

    @Test
    fun `allows empty customizations when patching customizations`() {
        val productUpdate = ProductUpdate(
            patchCustomizations = true,
        )

        assertThatCode {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects lead time config when not patching lead time config`() {
        val productUpdate = ProductUpdate(
            leadTimeConfig = ProductLeadTimeConfig(),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isBadRequest("leadTimeConfig must be null when not patching")
    }

    @Test
    fun `allows null lead time config when patching lead time config`() {
        val productUpdate = ProductUpdate(
            patchLeadTimeConfig = true,
        )

        assertThatCode {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects an option orderabilityType update with a null value when patching`() {
        val productUpdate = ProductUpdate(
            options = listOf(optionUpdate(orderabilityType = null, patchOrderabilityType = true)),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isBadRequest("orderabilityType cannot be null when patching")
    }

    @Test
    fun `rejects an option orderabilityType value when not patching`() {
        val productUpdate = ProductUpdate(
            options = listOf(optionUpdate(orderabilityType = PREORDER)),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isBadRequest("orderabilityType must be null when not patching")
    }

    @Test
    fun `rejects an option expectedShipDate value when not patching`() {
        val productUpdate = ProductUpdate(
            options = listOf(optionUpdate(expectedShipDate = 1L)),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isBadRequest("expectedShipDate must be null when not patching")
    }

    @Test
    fun `rejects an option expectedShipWindowDays value when not patching`() {
        val productUpdate = ProductUpdate(
            options = listOf(optionUpdate(expectedShipWindowDays = 1L)),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isBadRequest("expectedShipWindowDays must be null when not patching")
    }

    @Test
    fun `rejects an option stopSellingAt value when not patching`() {
        val productUpdate = ProductUpdate(
            options = listOf(optionUpdate(stopSellingAt = 1L)),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isBadRequest("stopSellingAt must be null when not patching")
    }

    @Test
    fun `rejects option fulfillmentBarcodes when not patching fulfillment barcodes`() {
        val productUpdate = ProductUpdate(
            options = listOf(optionUpdate(fulfillmentBarcodes = listOf(FULFILLMENT_BARCODE))),
        )

        assertThatThrownBy {
            productUpdate.toValidatedProductUpdate(productToken = Token.generate())
        }.isBadRequest("fulfillmentBarcodes must be empty when not patching")
    }

    @Test
    fun `carries option fulfillmentBarcodes when patching fulfillment barcodes`() {
        val productUpdate = ProductUpdate(
            options = listOf(
                optionUpdate(
                    fulfillmentBarcodes = listOf(FULFILLMENT_BARCODE, OTHER_FULFILLMENT_BARCODE),
                    patchFulfillmentBarcodes = true,
                ),
            ),
        )

        val result = productUpdate.toValidatedProductUpdate(productToken = Token.generate())

        assertThat(result.options.single().fulfillmentBarcodes)
            .containsExactly(FULFILLMENT_BARCODE, OTHER_FULFILLMENT_BARCODE)
    }

    private fun optionUpdate(
        orderabilityType: OrderabilityType? = null,
        patchOrderabilityType: Boolean = false,
        expectedShipDate: Long? = null,
        expectedShipWindowDays: Long? = null,
        stopSellingAt: Long? = null,
        fulfillmentBarcodes: List<String> = listOf(),
        patchFulfillmentBarcodes: Boolean = false,
    ): ProductOptionUpdate {
        return ProductOptionUpdate(
            token = Token.generate<PRODUCT_OPTION>().id,
            orderabilityType = orderabilityType,
            patchOrderabilityType = patchOrderabilityType,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            stopSellingAt = stopSellingAt,
            fulfillmentBarcodes = fulfillmentBarcodes,
            patchFulfillmentBarcodes = patchFulfillmentBarcodes,
        )
    }
}
