package com.faire.shipping.fulfillment.service

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.OTHER_PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentValidationIssue.Code
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test

private val NOW = DateTime(2026, 11, 7, 5, 0, DateTimeZone.UTC)
private val ARRIVAL_DATE = LocalDate(2026, 11, 7)
private const val FULFILLMENT_BARCODE = "012345678905"
private val CONTAINER_TOKEN = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentSubmitValidatorUnitTest {
    @Test
    fun `a draft arriving on the current UTC day passes before noon UTC`() {
        FulfillmentInboundShipmentSubmitValidator.validateRequest(draft(), NOW)
    }

    @Test
    fun `a draft with no containers is a bad request`() {
        assertThatThrownBy { FulfillmentInboundShipmentSubmitValidator.validateRequest(draft(containers = listOf()), NOW) }
            .isBadRequest("Inbound shipment has no containers")
    }

    @Test
    fun `an empty container is a bad request naming its number`() {
        val draft = draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(),
                FulfillmentInboundShipmentDraftFactory.container(items = listOf()),
            ),
        )

        assertThatThrownBy { FulfillmentInboundShipmentSubmitValidator.validateRequest(draft, NOW) }
            .isBadRequest("Container 2 has no items")
    }

    @Test
    fun `a floor-loaded shipment with two containers is a bad request`() {
        val draft = draft(
            packageType = PackageType.FLOOR_LOADED_CONTAINER,
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(),
                FulfillmentInboundShipmentDraftFactory.container(),
            ),
        )

        assertThatThrownBy { FulfillmentInboundShipmentSubmitValidator.validateRequest(draft, NOW) }
            .isBadRequest("Floor-loaded shipments must have exactly one container")
    }

    @Test
    fun `a container with two product options is a bad request when the strategy is one SKU per container`() {
        val draft = draft(
            packagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(),
                FulfillmentInboundShipmentDraftFactory.container(
                    items = listOf(
                        FulfillmentInboundShipmentDraftFactory.item(),
                        FulfillmentInboundShipmentDraftFactory.item(productOptionToken = OTHER_PRODUCT_OPTION_TOKEN),
                    ),
                ),
            ),
        )

        assertThatThrownBy { FulfillmentInboundShipmentSubmitValidator.validateRequest(draft, NOW) }
            .isBadRequest("Container 2 has more than one product option in a one SKU per container shipment")
    }

    @Test
    fun `a missing arrival date is a bad request`() {
        assertThatThrownBy {
            FulfillmentInboundShipmentSubmitValidator.validateRequest(draft(expectedArrivalDate = null), NOW)
        }.isBadRequest("Expected arrival date is required")
    }

    @Test
    fun `an arrival date whose noon UTC has passed is a bad request`() {
        assertThatThrownBy {
            FulfillmentInboundShipmentSubmitValidator.validateRequest(
                draft(expectedArrivalDate = LocalDate(2026, 11, 6)),
                NOW,
            )
        }.isBadRequest("Expected arrival date 2026-11-06 must be in the future at noon UTC")
    }

    @Test
    fun `unconfirmed dangerous goods are a bad request`() {
        assertThatThrownBy {
            FulfillmentInboundShipmentSubmitValidator.validateRequest(draft(dangerousGoodsConfirmed = false), NOW)
        }.isBadRequest("Dangerous goods must be confirmed")
    }

    @Test
    fun `a tracking number repeated in another container is a bad request where it repeats, ignoring case and spaces`() {
        val draft = draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(trackingNumber = "1Z999"),
                FulfillmentInboundShipmentDraftFactory.container(trackingNumber = "1Z888"),
                FulfillmentInboundShipmentDraftFactory.container(trackingNumber = " 1z999 "),
            ),
        )

        assertThatThrownBy { FulfillmentInboundShipmentSubmitValidator.validateRequest(draft, NOW) }
            .isBadRequest("Container 3 repeats tracking number 1z999")
    }

    @Test
    fun `containers without a tracking number are not treated as duplicates`() {
        val draft = draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(trackingNumber = null),
                FulfillmentInboundShipmentDraftFactory.container(trackingNumber = ""),
                FulfillmentInboundShipmentDraftFactory.container(trackingNumber = "  "),
            ),
        )

        FulfillmentInboundShipmentSubmitValidator.validateRequest(draft, NOW)
    }

    @Test
    fun `a line with no barcode is missing a barcode even without a ShipBob match`() {
        assertThat(findIssues(barcoded = setOf(), matched = setOf())).containsExactly(
            FulfillmentInboundShipmentValidationIssue(
                code = Code.MISSING_BARCODE,
                containerToken = CONTAINER_TOKEN,
                productOptionToken = PRODUCT_OPTION_TOKEN,
            ),
        )
    }

    @Test
    fun `a line with a barcode but no ShipBob match is still syncing`() {
        assertThat(findIssues(barcoded = setOf(PRODUCT_OPTION_TOKEN), matched = setOf())).containsExactly(
            FulfillmentInboundShipmentValidationIssue(
                code = Code.PRODUCT_NOT_SYNCED,
                containerToken = CONTAINER_TOKEN,
                productOptionToken = PRODUCT_OPTION_TOKEN,
            ),
        )
    }

    @Test
    fun `a line with a barcode and a ShipBob match has no issues`() {
        assertThat(findIssues(barcoded = setOf(PRODUCT_OPTION_TOKEN), matched = setOf(PRODUCT_OPTION_TOKEN))).isEmpty()
    }

    @Test
    fun `an option with a single fulfillment barcode is barcoded`() {
        assertThat(findBarcoded(FulfillmentPreferences(fulfillmentBarcodes = listOf(FULFILLMENT_BARCODE))))
            .containsExactly(PRODUCT_OPTION_TOKEN)
    }

    @Test
    fun `an option with a non-blank fulfillment barcode among blank ones is barcoded`() {
        assertThat(findBarcoded(FulfillmentPreferences(fulfillmentBarcodes = listOf(" ", FULFILLMENT_BARCODE))))
            .containsExactly(PRODUCT_OPTION_TOKEN)
    }

    @Test
    fun `an option with only blank fulfillment barcodes is not barcoded`() {
        assertThat(findBarcoded(FulfillmentPreferences(fulfillmentBarcodes = listOf("", " "))))
            .isEmpty()
    }

    @Test
    fun `an option with no fulfillment barcodes is not barcoded`() {
        assertThat(findBarcoded(FulfillmentPreferences())).isEmpty()
    }

    @Test
    fun `an option missing from the catalogs response is not barcoded`() {
        assertThat(FulfillmentInboundShipmentSubmitValidator.findBarcodedProductOptionTokens(mapOf())).isEmpty()
    }

    private fun findBarcoded(fulfillmentPreferences: FulfillmentPreferences): Set<Token<PRODUCT_OPTION>> =
        FulfillmentInboundShipmentSubmitValidator.findBarcodedProductOptionTokens(
            mapOf(PRODUCT_OPTION_TOKEN.id to fulfillmentPreferences),
        )

    private fun findIssues(
        barcoded: Set<Token<PRODUCT_OPTION>>,
        matched: Set<Token<PRODUCT_OPTION>>,
    ): List<FulfillmentInboundShipmentValidationIssue> = FulfillmentInboundShipmentSubmitValidator.findIssues(
        requestedDraft = draft(),
        savedContainerTokens = listOf(CONTAINER_TOKEN),
        barcodedProductOptionTokens = barcoded,
        shipbobMatchedProductOptionTokens = matched,
    )

    private fun draft(
        packageType: PackageType = PackageType.BOX,
        packagingStrategy: PackagingStrategy = PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
        expectedArrivalDate: LocalDate? = ARRIVAL_DATE,
        dangerousGoodsConfirmed: Boolean = true,
        containers: List<FulfillmentInboundShipmentDraft.Container> = listOf(
            FulfillmentInboundShipmentDraftFactory.container(),
        ),
    ): FulfillmentInboundShipmentDraft = FulfillmentInboundShipmentDraftFactory.draft(
        packageType = packageType,
        packagingStrategy = packagingStrategy,
        expectedArrivalDate = expectedArrivalDate,
        dangerousGoodsConfirmed = dangerousGoodsConfirmed,
        containers = containers,
    )
}
