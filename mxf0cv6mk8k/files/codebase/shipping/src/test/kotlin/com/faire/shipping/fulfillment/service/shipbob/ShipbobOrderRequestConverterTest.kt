package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipping.client.fulfillment.FulfillmentOrderTags
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderItem
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderRequest
import com.faire.shipping.fulfillment.service.shipbob.ShipbobOrderRequestConverter.Companion.FAIRE_SALES_CHANNEL
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.vendor.shipbob.models.ShipbobOrderTag
import com.faire.vendor.shipbob.models.ShipbobOrderType
import misk.exceptions.BadRequestException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobOrderRequestConverterTest {
    private lateinit var converter: ShipbobOrderRequestConverter

    @BeforeEach
    fun setup() {
        converter = ShipbobOrderRequestConverter()
    }

    @Test
    fun `convert creates DTC order when total quantity is 75 or less`() {
        val request = createOrderRequest(items = listOf(createItem(quantity = 75)))

        val result = converter.convert(request)

        with(result) {
            assertThat(type).isEqualTo(ShipbobOrderType.DTC)
            assertThat(shippingTerms).isNull()
            assertThat(retailerProgramData).isNull()
            assertThat(salesChannel).isEqualTo(FAIRE_SALES_CHANNEL)
        }
    }

    @Test
    fun `convert creates B2B order when total quantity exceeds 75`() {
        val request = createOrderRequest(items = listOf(createItem(quantity = 76)))

        val result = converter.convert(request)

        with(result) {
            assertThat(type).isEqualTo(ShipbobOrderType.B2B)
            assertThat(shippingTerms).isNotNull()
            assertThat(shippingTerms?.carrierType).isEqualTo("Parcel")
            assertThat(shippingTerms?.paymentTerm).isEqualTo("Prepaid")
            assertThat(retailerProgramData).isNotNull()
            assertThat(retailerProgramData?.retailerProgramType).isEqualTo("SB-B2B")
            assertThat(salesChannel).isEqualTo(FAIRE_SALES_CHANNEL)
        }
    }

    @Test
    fun `convert maps products correctly from fulfillment items`() {
        val token1 = Token.generate<PRODUCT_OPTION>()
        val token2 = Token.generate<PRODUCT_OPTION>()
        val request = createOrderRequest(
            items = listOf(
                createItem(productOptionToken = token1, quantity = 10),
                createItem(productOptionToken = token2, quantity = 5),
            ),
        )

        val result = converter.convert(request)

        assertThat(result.products).hasSize(2)
        with(result.products[0]) {
            assertThat(referenceId).isEqualTo(token1.id.lowercase())
            assertThat(quantity).isEqualTo(10)
            assertThat(externalLineId).isEqualTo(0)
        }
        with(result.products[1]) {
            assertThat(referenceId).isEqualTo(token2.id.lowercase())
            assertThat(quantity).isEqualTo(5)
            assertThat(externalLineId).isEqualTo(1)
        }
    }

    @Test
    fun `convert maps address fields correctly`() {
        val request = createOrderRequest(
            shippingAddress = Address(
                name = "John Doe",
                address1 = "123 Main St",
                address2 = "Apt 4",
                city = "San Francisco",
                state = "CA",
                postalCode = "94105",
                iso3CountryCode = ISO3166Alpha3.USA,
            ),
        )

        val result = converter.convert(request)

        assertThat(result.recipient.name).isEqualTo("John Doe")
        with(result.recipient.address) {
            assertThat(address1).isEqualTo("123 Main St")
            assertThat(address2).isEqualTo("Apt 4")
            assertThat(city).isEqualTo("San Francisco")
            assertThat(state).isEqualTo("CA")
            assertThat(zipCode).isEqualTo("94105")
            assertThat(country).isEqualTo("US")
        }
    }

    @Test
    fun `convert sets financial information from total order value in USD dollars not cents`() {
        val request = createOrderRequest(totalOrderValue = FaireMoney(amountCents = 170_82L, currency = "USD"))

        val result = converter.convert(request)

        assertThat(result.financials?.totalPrice).isEqualTo(170.82)
    }

    @Test
    fun `convert sets reference ID and order number correctly`() {
        val requestToken: Token<FULFILLMENT_REQUEST> = Token.generate()
        val brandOrderToken: Token<BRAND_ORDER> = Token.generate()
        val request = createOrderRequest(
            fulfillmentRequestToken = requestToken,
            sourceOrderReferenceId = brandOrderToken.id,
        )

        val result = converter.convert(request)

        with(result) {
            assertThat(referenceId).isEqualTo(requestToken.id)
            assertThat(orderNumber).isEqualTo(brandOrderToken.id)
        }
    }

    @Test
    fun `convert uses default shipping method`() {
        val request = createOrderRequest()

        val result = converter.convert(request)

        assertThat(result.shippingMethod).isEqualTo("Standard")
    }

    @Test
    fun `convert sets purchase date from startFulfillmentAt`() {
        val startFulfillmentAt = DateTime(2024, 1, 15, 10, 30)
        val request = createOrderRequest(startFulfillmentAt = startFulfillmentAt)

        val result = converter.convert(request)

        assertThat(result.purchaseDate).isEqualTo(startFulfillmentAt.toDate())
    }

    @Test
    fun `convert uses sourceOrderReferenceId for B2B purchase order number`() {
        val brandOrderToken: Token<BRAND_ORDER> = Token.generate()
        val request = createOrderRequest(
            sourceOrderReferenceId = brandOrderToken.id,
            items = listOf(createItem(quantity = 76)), // B2B threshold
        )

        val result = converter.convert(request)

        assertThat(result.retailerProgramData?.purchaseOrderNumber).isEqualTo(brandOrderToken.id)
    }

    @Test
    fun `convert handles multiple items with combined quantity exceeding B2B threshold`() {
        val request = createOrderRequest(
            items = listOf(
                createItem(quantity = 40),
                createItem(quantity = 40),
            ),
        )

        val result = converter.convert(request)

        assertThat(result.type).isEqualTo(ShipbobOrderType.B2B)
    }

    @Test
    fun `convert sets locationId to null`() {
        val request = createOrderRequest()

        val result = converter.convert(request)

        assertThat(result.locationId).isNull()
    }

    @Test
    fun `convert includes order tags from request`() {
        val request = createOrderRequest(orderTags = listOf(FulfillmentOrderTags.FIRST_ORDER, "vip"))

        val result = converter.convert(request)

        assertThat(result.tags).containsExactly(
            ShipbobOrderTag(
                name = FulfillmentOrderTags.FIRST_ORDER,
                value = ShipbobOrderTag.FLAG_VALUE,
            ),
            ShipbobOrderTag(
                name = "vip",
                value = ShipbobOrderTag.FLAG_VALUE,
            ),
        )
    }

    @Test
    fun `convert does not include tags when request has no order tags`() {
        val request = createOrderRequest(orderTags = listOf())

        val result = converter.convert(request)

        assertThat(result.tags).isEmpty()
    }

    @Test
    fun `convert throws exception when currency is not USD`() {
        val request = createOrderRequest(totalOrderValue = FaireMoney(amountCents = 5000L, currency = "EUR"))

        assertThatThrownBy { converter.convert(request) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("must be USD")
            .hasMessageContaining("EUR")
    }

    @Test
    fun `convert maps phone number to recipient`() {
        val shipbobOrderRequest = createOrderRequest(
            shippingAddress = Address(
                name = "John Doe",
                address1 = "123 Main St",
                city = "San Francisco",
                postalCode = "94105",
                iso3CountryCode = ISO3166Alpha3.USA,
                phoneNumber = "+1 555-123-4567",
            ),
        )

        val result = converter.convert(shipbobOrderRequest)

        assertThat(result.recipient.phoneNumber).isEqualTo("+1 555-123-4567")
    }

    @Test
    fun `convert sets phone number to null when address has no phone number`() {
        val shipbobOrderRequest = createOrderRequest(
            shippingAddress = Address(
                name = "John Doe",
                address1 = "123 Main St",
                city = "San Francisco",
                postalCode = "94105",
                iso3CountryCode = ISO3166Alpha3.USA,
                phoneNumber = null,
            ),
        )

        val result = converter.convert(shipbobOrderRequest)

        assertThat(result.recipient.phoneNumber).isNull()
    }

    @Test
    fun `convert uses tester prefix for tester item referenceIds`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val request = createOrderRequest(
            items = listOf(
                createItem(productOptionToken = productOptionToken, quantity = 6, itemType = FulfillmentRequestItemType.REGULAR),
                createItem(productOptionToken = productOptionToken, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
            ),
        )

        val result = converter.convert(request)

        assertThat(result.products).hasSize(2)
        val regularProduct = result.products.single { !it.referenceId.startsWith("tester-") }
        val testerProduct = result.products.single { it.referenceId.startsWith("tester-") }
        assertThat(regularProduct.referenceId).isEqualTo(productOptionToken.id.lowercase())
        assertThat(testerProduct.referenceId).isEqualTo("tester-${productOptionToken.id.lowercase()}")
    }

    @Test
    fun `convert uses pack prefix for prepack item referenceIds`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val prepackVendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val request = createOrderRequest(
            items = listOf(
                FulfillmentCreateOrderItem(
                    quantity = 3,
                    itemType = FulfillmentRequestItemType.REGULAR,
                    prepackVendorMatchToken = prepackVendorMatchToken,
                ),
                createItem(productOptionToken = productOptionToken, quantity = 2, itemType = FulfillmentRequestItemType.REGULAR),
            ),
        )

        val result = converter.convert(request)

        assertThat(result.products).hasSize(2)
        with(result.products[0]) {
            assertThat(referenceId).isEqualTo("pack-${prepackVendorMatchToken.id.lowercase()}")
            assertThat(quantity).isEqualTo(3)
        }
        with(result.products[1]) {
            assertThat(referenceId).isEqualTo(productOptionToken.id.lowercase())
            assertThat(quantity).isEqualTo(2)
        }
    }

    @Test
    fun `convert includes tester items in B2B threshold calculation`() {
        val request = createOrderRequest(
            items = listOf(
                createItem(quantity = 55, itemType = FulfillmentRequestItemType.REGULAR),
                createItem(quantity = 25, itemType = FulfillmentRequestItemType.TESTER),
            ),
        )

        val result = converter.convert(request)
        assertThat(result.type).isEqualTo(ShipbobOrderType.B2B)
    }

    @Test
    fun `convert classifies as DTC when total items including testers are within threshold`() {
        val request = createOrderRequest(
            items = listOf(
                createItem(quantity = 40, itemType = FulfillmentRequestItemType.REGULAR),
                createItem(quantity = 5, itemType = FulfillmentRequestItemType.TESTER),
            ),
        )

        val result = converter.convert(request)
        assertThat(result.type).isEqualTo(ShipbobOrderType.DTC)
    }

    @Test
    fun `convert classifies as B2B when all regular items exceed threshold`() {
        val request = createOrderRequest(
            items = listOf(
                createItem(quantity = 55, itemType = FulfillmentRequestItemType.REGULAR),
                createItem(quantity = 25, itemType = FulfillmentRequestItemType.REGULAR),
            ),
        )

        val result = converter.convert(request)

        assertThat(result.type).isEqualTo(ShipbobOrderType.B2B)
    }

    @Test
    fun `convert uses recipientName as fallback when address name is null`() {
        val request = createOrderRequest(
            shippingAddress = Address(
                name = null,
                address1 = "123 Main St",
                city = "San Francisco",
                postalCode = "94105",
                iso3CountryCode = ISO3166Alpha3.USA,
            ),
            recipientName = "La Boite",
        )

        val result = converter.convert(request)

        assertThat(result.recipient.name).isEqualTo("La Boite")
    }

    @Test
    fun `convert prefers address name over recipientName`() {
        val request = createOrderRequest(
            shippingAddress = Address(
                name = "John Doe",
                address1 = "123 Main St",
                city = "San Francisco",
                postalCode = "94105",
                iso3CountryCode = ISO3166Alpha3.USA,
            ),
            recipientName = "Fallback Name",
        )

        val result = converter.convert(request)

        assertThat(result.recipient.name).isEqualTo("John Doe")
    }

    @Test
    fun `convert uses recipientName as fallback when address name is empty string`() {
        val request = createOrderRequest(
            shippingAddress = Address(
                name = "",
                address1 = "409 5th Ave",
                city = "Brooklyn",
                postalCode = "11215",
                iso3CountryCode = ISO3166Alpha3.USA,
            ),
            recipientName = "La Boite",
        )

        val result = converter.convert(request)

        assertThat(result.recipient.name).isEqualTo("La Boite")
    }

    @Test
    fun `convert throws when both address name and recipientName are null`() {
        val request = createOrderRequest(
            shippingAddress = Address(
                name = null,
                address1 = "123 Main St",
                city = "San Francisco",
                postalCode = "94105",
                iso3CountryCode = ISO3166Alpha3.USA,
            ),
            recipientName = null,
        )

        assertThatThrownBy { converter.convert(request) }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("address.name is required")
    }

    @Test
    fun `convert handles address without state`() {
        val request = createOrderRequest(
            shippingAddress = Address(
                name = "Jean Dupont",
                address1 = "123 Rue de Rivoli",
                address2 = null,
                city = "Paris",
                state = null,
                postalCode = "75001",
                iso3CountryCode = ISO3166Alpha3.FRA,
            ),
        )

        val result = converter.convert(request)

        assertThat(result.recipient.address.state).isNull()
        assertThat(result.recipient.address.country).isEqualTo("FR")
    }

    private fun createOrderRequest(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST> = Token.generate(),
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER> = Token.generate(),
        totalOrderValue: FaireMoney = FaireMoney(amountCents = 5000L, currency = "USD"),
        startFulfillmentAt: DateTime = DateTime(2024, 1, 1, 0, 0),
        items: List<FulfillmentCreateOrderItem> = listOf(createItem()),
        shippingAddress: Address = createDefaultAddress(),
        sourceOrderReferenceId: String? = Token.generate<BRAND_ORDER>().id,
        recipientName: String? = null,
        orderTags: List<String> = listOf(),
    ): FulfillmentCreateOrderRequest {
        return FulfillmentCreateOrderRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentOrderToken = fulfillmentOrderToken,
            totalOrderValue = totalOrderValue,
            startFulfillmentAt = startFulfillmentAt,
            items = items,
            shippingAddress = shippingAddress,
            sourceOrderReferenceId = sourceOrderReferenceId,
            recipientName = recipientName,
            orderTags = orderTags,
        )
    }

    private fun createItem(
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        quantity: Long = 1,
        itemType: FulfillmentRequestItemType = FulfillmentRequestItemType.REGULAR,
    ): FulfillmentCreateOrderItem {
        return FulfillmentCreateOrderItem(
            productOptionToken = productOptionToken,
            quantity = quantity,
            itemType = itemType,
        )
    }

    private fun createDefaultAddress(): Address {
        return Address(
            name = "Test Recipient",
            address1 = "123 Test St",
            address2 = null,
            city = "Test City",
            state = "CA",
            postalCode = "12345",
            iso3CountryCode = ISO3166Alpha3.USA,
        )
    }
}
