package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.api.isInstanceOf
import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_BARCODE_SYNC_260410
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817
import com.faire.settings.FulfillmentSetting.SHIPBOB_PARENT_CHANNEL_ID
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.service.FaireAccount
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderItem
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.BrandAccount
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.ParentAccount
import com.faire.shipping.fulfillment.service.FulfillmentProductResponse
import com.faire.shipping.fulfillment.service.FulfillmentSearchQuery
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient.Companion.PAGE_SIZE_DEFAULT
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGetOrderTestHelpers
import com.faire.vendor.shipbob.ShipbobGson
import com.faire.vendor.shipbob.models.ShipbobBundleDefinition
import com.faire.vendor.shipbob.models.ShipbobChannel
import com.faire.vendor.shipbob.models.ShipbobDeactivateVariant.Companion.STATUS_ID_ACTIVE
import com.faire.vendor.shipbob.models.ShipbobDeactivateVariant.Companion.STATUS_ID_INACTIVE
import com.faire.vendor.shipbob.models.ShipbobInventoryLevelItem
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_CHANNEL_ID = 123
private const val BRAND_ACCESS_TOKEN = "access-token"
private const val BRAND_AUTHORIZATION = "Bearer $BRAND_ACCESS_TOKEN"
private const val PARENT_CHANNEL_ID = 347441L
private const val PAT_AUTHORIZATION = "Bearer test-pat-token"
private const val OPTION_NAME = "Old Option"
private const val BRAND_CODE = "OLD-SKU"

private val COMMON_CREATE_PRODUCT_REQUEST = FulfillmentCreateProductRequest(
    productToken = "p_abc123".toToken(),
    name = "Test Product",
    unitMultiplier = 1,
    madeInCountry = null,
    options = listOf(
        FulfillmentCreateProductOption(
            productOptionToken = "po_a1b2c3".toToken(),
            name = "Test Option",
            hasTesters = false,
            sku = "TEST-SKU",
            gtin = "TEST-GTIN",
            tariffCode = "1234567890",
        ),
    ),
)

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientTest {
    private val transactor = mockk<Transactor>(relaxed = true)
    private val dbFulfillmentProductVendorMatchesFactory = DbFulfillmentProductVendorMatches.Factory()
    private val shipbobServiceApi = FakeShipbobServiceApi()
    private val fulfillmentAuthenticationService = mockk<FulfillmentAuthenticationService>()
    private val orderRequestConverter = ShipbobOrderRequestConverter()
    private val shipbobCustomsDescriptionAiSummarizer = mockk<ShipbobCustomsDescriptionAiSummarizer>(relaxed = true)
    private val secretConfigVars = mockk<SecretConfigVars>(relaxed = true)
    private val settings = mockk<Settings>()
    private val gson = ShipbobGson.create()
    private val env = FakeEnv()
    private val clock = mockk<Clock>(relaxed = true)
    private lateinit var shipbobFulfillmentVendorClient: ShipbobFulfillmentVendorClient

    @BeforeEach
    fun setup() {
        every { fulfillmentAuthenticationService.getAccessToken(any(), any()) } returns SecretString(BRAND_ACCESS_TOKEN)
        every {
            secretConfigVars.getSecretOrThrow(BackendSecretConfigKey.SHIPBOB_PAT_TOKEN)
        } returns RedactedString("test-pat-token")
        every {
            shipbobCustomsDescriptionAiSummarizer.toShipbobCustomsDescription(
                any(),
                any(),
                any(),
                any(),
            )
        } answers { arg<String?>(3) }
        every { settings.get(any<Token<BRAND>>(), DISABLE_SHIPBOB_BARCODE_SYNC_260410) } returns false
        every { settings.get(any<Token<BRAND>>(), DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817) } returns false
        every { settings.get(SHIPBOB_PARENT_CHANNEL_ID) } returns PARENT_CHANNEL_ID
        shipbobFulfillmentVendorClient = createClient(shipbobServiceApi)
        shipbobServiceApi.addChannel(
            ShipbobChannel(
                id = BRAND_CHANNEL_ID,
                name = "Faire",
                applicationName = "Fulfilled By Faire (Faire)",
                scopes = null,
            ),
        )
    }

    @Test
    fun `updateVendorProduct omits customs value when wholesale price is zero`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                    ),
                ),
            ),
        )

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Test Product",
                unitMultiplier = 1,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = productOptionToken,
                        name = "Test Option",
                        hasTesters = false,
                        sku = "TEST-SKU",
                        gtin = "TEST-GTIN",
                        tariffCode = "1234567890",
                        wholesalePriceCents = 0L,
                    ),
                ),
            ),
        )

        val customs = shipbobServiceApi.getProducts().single().variants.single().customs
        assertThat(customs?.value).isNull()
    }

    @Test
    fun `updateVendorProduct throws DuplicateVariantNames when ShipBob rejects a duplicate variant name`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                    ),
                ),
            ),
        )
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (createResponse.vendorId to shipbobOptionIds)

        shipbobServiceApi.setNextUpdateProductFailure(
            statusCode = 422,
            message = """
                {
                  "title": "The given request could not be processed due to the following validation errors",
                  "status": 422,
                  "error": "ValidationException",
                  "failed_validations": [
                    {
                      "property_name": "variants.name",
                      "error_message": "Variant names must be unique and not match with the Product name. Duplicate variant names: test option"
                    }
                  ]
                }
            """.trimIndent(),
        )

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.updateVendorProduct(
                brandToken = brandToken,
                product = FulfillmentUpdateProductRequest(
                    productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                    name = "Test Product",
                    unitMultiplier = 1,
                    madeInCountry = null,
                    options = listOf(
                        FulfillmentUpdateProductOption(
                            productOptionToken = productOptionToken,
                            name = "Test Option",
                            hasTesters = false,
                            sku = "TEST-SKU",
                            gtin = "TEST-GTIN",
                            tariffCode = "1234567890",
                            wholesalePriceCents = 0L,
                        ),
                    ),
                ),
            )
        }.isInstanceOf<FulfillmentVendorClientException.DuplicateVariantNames>()
    }

    @Test
    fun `searchVendorProducts fetches all pages when results exceed page size`() {
        val brandToken = Token.generate<BRAND>()
        val totalProducts = 51 // exceeds the default page size of 50

        repeat(totalProducts) { i ->
            shipbobFulfillmentVendorClient.createVendorProduct(
                brandToken = brandToken,
                product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                    productToken = Token.generate(),
                    name = "Product $i",
                    options = listOf(
                        COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                            productOptionToken = Token.generate(),
                            sku = "SKU-$i",
                            gtin = "GTIN-$i",
                        ),
                    ),
                ),
            )
        }

        val allProducts = mutableListOf<FulfillmentProductResponse>()
        var cursor: String? = null
        do {
            val response = shipbobFulfillmentVendorClient.searchVendorProducts(
                brandToken = brandToken,
                query = null,
                cursor = cursor,
            )
            allProducts.addAll(response.products)
            cursor = response.cursor
        } while (cursor != null)

        assertThat(allProducts).hasSize(totalProducts)
    }

    @Test
    fun `searchVendorProducts returns products matching the given SKUs`() {
        // Given - Products in the fake API
        val brandToken = Token.generate<BRAND>()
        repeat(3) { i ->
            shipbobFulfillmentVendorClient.createVendorProduct(
                brandToken = brandToken,
                product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                    productToken = "p_00000$i".toToken(),
                    name = "Product $i",
                    options = listOf(
                        COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                            productOptionToken = "po_00000$i".toToken(),
                            sku = "SKU-$i",
                            gtin = "GTIN-$i",
                        ),
                    ),
                ),
            )
        }

        // When - Searching for specific products (recall we set ShipBob `sku` to be the `productOptionToken` in `createVendorProduct`)
        val response = shipbobFulfillmentVendorClient.searchVendorProducts(
            brandToken = brandToken,
            query = FulfillmentSearchQuery(sku = "po_000001"),
        )

        // Then - Only the matching product is returned
        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().name).isEqualTo("Each | Product 1")
        assertThat(response.fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
        assertThat(response.cursor).isNull()
    }

    @Test
    fun `createOrder successfully creates order with channel ID`() {
        val brandToken = Token.generate<BRAND>()
        val request = createOrderRequest()

        val response = shipbobFulfillmentVendorClient.createOrder(
            credentialContext = brandAccount(brandToken),
            request = request,
        )

        assertThat(response.externalOrderId).isNotNull()
        with(shipbobServiceApi) {
            assertThat(getLastOrderAuthorization()).isEqualTo(BRAND_AUTHORIZATION)
            assertThat(getLastOrderChannelId()).isEqualTo(BRAND_CHANNEL_ID.toString())
        }
    }

    @Test
    fun `createOrder sends the create through the long-timeout client`() {
        val shipbobServiceApiWithLongTimeout = FakeShipbobServiceApi()

        createOrderClient(shipbobServiceApiWithLongTimeout).createOrder(
            credentialContext = brandAccount(),
            request = createOrderRequest(),
        )

        assertThat(shipbobServiceApiWithLongTimeout.getCreateOrderRequests()).hasSize(1)
        assertThat(shipbobServiceApi.getCreateOrderRequests()).isEmpty()
    }

    @Test
    fun `createOrder recovers existing ShipBob order when ReferenceId already exists`() {
        val request = createOrderRequest()
        val brandToken = Token.generate<BRAND>()

        val firstResponse = shipbobFulfillmentVendorClient.createOrder(
            credentialContext = brandAccount(brandToken),
            request = request,
        )

        val recoveredResponse = shipbobFulfillmentVendorClient.createOrder(
            credentialContext = brandAccount(brandToken),
            request = request,
        )

        assertThat(recoveredResponse.externalOrderId).isEqualTo(firstResponse.externalOrderId)
    }

    @Test
    fun `createOrder throws when no Faire channel exists`() {
        val apiWithoutFaireChannel = FakeShipbobServiceApi()
        apiWithoutFaireChannel.addChannel(
            ShipbobChannel(id = 456, name = "Other Channel", applicationName = "Other App", scopes = null),
        )
        val clientWithoutFaireChannel = createClient(apiWithoutFaireChannel)

        val request = createOrderRequest()

        assertThatThrownBy {
            clientWithoutFaireChannel.createOrder(
                credentialContext = brandAccount(),
                request = request,
            )
        }.isIllegalStateException(
            "No channel named 'Faire' found. " +
                "Available channels: [Other Channel (Other App)]",
        )
    }

    @Test
    fun `createOrder throws when Faire channel has null application name`() {
        val apiWithNullAppName = FakeShipbobServiceApi()
        apiWithNullAppName.addChannel(
            ShipbobChannel(id = 456, name = "Faire", applicationName = null, scopes = null),
        )
        val clientWithNullAppName = createClient(apiWithNullAppName)

        val request = createOrderRequest()

        assertThatThrownBy {
            clientWithNullAppName.createOrder(
                credentialContext = brandAccount(),
                request = request,
            )
        }.isIllegalStateException(
            "No channel named 'Faire' found. " +
                "Available channels: [Faire (null)]",
        )
    }

    @Test
    fun `createOrder matches channel name case-insensitively`() {
        val apiWithLowercaseChannel = FakeShipbobServiceApi()
        apiWithLowercaseChannel.addChannel(
            ShipbobChannel(id = 789, name = "faire", applicationName = "fulfilled by faire (Faire)", scopes = null),
        )
        val clientWithLowercaseChannel = createClient(apiWithLowercaseChannel)

        val request = createOrderRequest()

        val response = clientWithLowercaseChannel.createOrder(
            credentialContext = brandAccount(),
            request = request,
        )

        assertThat(response.externalOrderId).isNotNull()
    }

    @Test
    fun `createOrder skips channels with matching name but wrong application name`() {
        val wrongChannelId = 100
        val correctChannelId = 200
        val apiWithMultipleFaireChannels = FakeShipbobServiceApi()
        apiWithMultipleFaireChannels.addChannel(
            ShipbobChannel(id = wrongChannelId, name = "Faire", applicationName = "Trackstar", scopes = null),
        )
        apiWithMultipleFaireChannels.addChannel(
            ShipbobChannel(id = correctChannelId, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        val clientWithMultipleChannels = createClient(apiWithMultipleFaireChannels)

        val request = createOrderRequest()

        val response = clientWithMultipleChannels.createOrder(
            credentialContext = brandAccount(),
            request = request,
        )

        assertThat(response.externalOrderId).isNotNull()
        assertThat(apiWithMultipleFaireChannels.getLastOrderChannelId()).isEqualTo(correctChannelId.toString())
    }

    @Test
    fun `createOrder falls back to name-only match when application name differs`() {
        val apiWithUnknownApp = FakeShipbobServiceApi()
        apiWithUnknownApp.addChannel(
            ShipbobChannel(id = 999, name = "Faire", applicationName = "Staging App", scopes = null),
        )
        val clientWithUnknownApp = createClient(apiWithUnknownApp)

        val request = createOrderRequest()

        val response = clientWithUnknownApp.createOrder(
            credentialContext = brandAccount(),
            request = request,
        )

        assertThat(response.externalOrderId).isNotNull()
        assertThat(apiWithUnknownApp.getLastOrderChannelId()).isEqualTo("999")
    }

    @Test
    fun `createOrder throws when sourceOrderReferenceId is null`() {
        val request = createOrderRequest().copy(sourceOrderReferenceId = null)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createOrder(
                credentialContext = brandAccount(),
                request = request,
            )
        }.isIllegalArgumentException("sourceOrderReferenceId must be a valid brand order token, but was: null")
    }

    @Test
    fun `createOrder throws when sourceOrderReferenceId is not a brand order token`() {
        val request = createOrderRequest().copy(sourceOrderReferenceId = "invalid_token")

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createOrder(
                credentialContext = brandAccount(),
                request = request,
            )
        }.isIllegalArgumentException("sourceOrderReferenceId must be a valid brand order token, but was: invalid_token")
    }

    @Test
    fun `createOrder throws when BrandAccount sourceOrderReferenceId is a fulfillment order token`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val request = createOrderRequest().copy(sourceOrderReferenceId = fulfillmentOrderToken.id)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createOrder(
                credentialContext = brandAccount(),
                request = request,
            )
        }.isIllegalArgumentException(
            "sourceOrderReferenceId must be a valid brand order token, but was: ${fulfillmentOrderToken.id}",
        )
    }

    @Test
    fun `createOrder uses PAT and parent channel for ParentAccount`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val request = createOrderRequest().copy(sourceOrderReferenceId = fulfillmentOrderToken.id)

        val response = shipbobFulfillmentVendorClient.createOrder(
            credentialContext = parentAccount(),
            request = request,
        )

        val createOrderRequestBody = shipbobServiceApi.getLastCreateOrderRequest()
        assertThat(response.externalOrderId).isNotNull()
        with(shipbobServiceApi) {
            assertThat(getLastOrderAuthorization()).isEqualTo(PAT_AUTHORIZATION)
            assertThat(getLastOrderChannelId()).isEqualTo(PARENT_CHANNEL_ID.toString())
        }
        with(createOrderRequestBody) {
            assertThat(orderNumber).isEqualTo(fulfillmentOrderToken.id)
            assertThat(referenceId).isEqualTo(request.fulfillmentRequestToken.id)
        }
    }

    @Test
    fun `createOrder throws when ParentAccount sourceOrderReferenceId is null`() {
        val request = createOrderRequest().copy(sourceOrderReferenceId = null)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createOrder(
                credentialContext = parentAccount(),
                request = request,
            )
        }.isIllegalArgumentException("sourceOrderReferenceId must be a valid fulfillment order token, but was: null")
    }

    @Test
    fun `createOrder throws when ParentAccount sourceOrderReferenceId is a brand order token`() {
        val request = createOrderRequest()

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createOrder(
                credentialContext = parentAccount(),
                request = request,
            )
        }.isIllegalArgumentException(
            "sourceOrderReferenceId must be a valid fulfillment order token, but was: ${request.sourceOrderReferenceId}",
        )
    }

    @Test
    fun `createOrder throws when ParentAccount sourceOrderReferenceId is not a fulfillment order token`() {
        val request = createOrderRequest().copy(sourceOrderReferenceId = "invalid_token")

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createOrder(
                credentialContext = parentAccount(),
                request = request,
            )
        }.isIllegalArgumentException(
            "sourceOrderReferenceId must be a valid fulfillment order token, but was: invalid_token",
        )
    }

    @Test
    fun `findOrder uses brand OAuth for BrandAccount`() {
        val brandToken = Token.generate<BRAND>()
        val order = ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(id = 42L)
        shipbobServiceApi.addOrder(order)

        val response = createOrderClient().findOrder(
            credentialContext = brandAccount(brandToken),
            externalOrderId = order.id.toString(),
        )

        assertThat(response?.id).isEqualTo(order.id)
        assertThat(shipbobServiceApi.getLastGetOrderAuthorization()).isEqualTo(BRAND_AUTHORIZATION)
    }

    @Test
    fun `findOrder uses PAT for ParentAccount`() {
        val order = ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(id = 43L)
        shipbobServiceApi.addOrder(order)

        val response = createOrderClient().findOrder(
            credentialContext = parentAccount(),
            externalOrderId = order.id.toString(),
        )

        assertThat(response?.id).isEqualTo(order.id)
        assertThat(shipbobServiceApi.getLastGetOrderAuthorization()).isEqualTo(PAT_AUTHORIZATION)
    }

    @Test
    fun `resolveAuthorization by brand token returns brand authorization`() {
        val brandToken = Token.generate<BRAND>()

        val authorization = shipbobFulfillmentVendorClient.resolveAuthorization(brandToken)

        assertThat(authorization).isEqualTo(BRAND_AUTHORIZATION)
    }

    @Test
    fun `fetchVendorInventory fetches all pages including partial last page`() {
        val brandToken = Token.generate<BRAND>()

        // Add 3 items with pageSize=2 so the last page is partial (1 item), which previously caused early termination
        repeat(3) { i ->
            shipbobServiceApi.addInventoryLevel(
                createInventoryLevelItem(
                    inventoryId = i + 1,
                    name = "Product $i",
                    sku = "po_option_$i",
                    onHand = i * 10,
                ),
            )
        }

        val collected = mutableListOf<InventoryItem>()
        shipbobFulfillmentVendorClient.fetchVendorInventory(brandToken, pageSize = 2) { items ->
            collected.addAll(items)
        }

        assertThat(collected).hasSize(3)
        assertThat(collected.map { it.vendorInventoryId }).containsExactly("1", "2", "3")
    }

    @Test
    fun `fetchBundleComponentInventory reads credentials once when component inventory spans pages`() {
        var accessTokenReadCount = 0
        every { fulfillmentAuthenticationService.getAccessToken(any(), any()) } answers {
            accessTokenReadCount++
            SecretString("access-token")
        }
        val componentCount = PAGE_SIZE_DEFAULT + 10
        val onHandPerComponent = 7
        registerBundleWithComponents(
            componentCount = componentCount,
            onHandPerComponent = onHandPerComponent,
        )

        val bundle = shipbobFulfillmentVendorClient.fetchBundleComponentInventory(Token.generate<BRAND>()).single()

        assertThat(accessTokenReadCount).isEqualTo(1)
        assertThat(bundle.components).hasSize(componentCount)
        assertThat(bundle.components.map { it.onHandQuantity }.distinct())
            .containsExactly(onHandPerComponent.toLong())
    }

    @Test
    fun `fetchVendorInventory filters out tester inventory items`() {
        val brandToken = Token.generate<BRAND>()

        shipbobServiceApi.addInventoryLevel(
            createInventoryLevelItem(
                inventoryId = 111,
                name = "Regular Product Option 1",
                sku = "po_option_1",
                onHand = 50,
                committed = 5,
            ),
        )
        shipbobServiceApi.addInventoryLevel(
            createInventoryLevelItem(
                inventoryId = 222,
                name = "Tester Product - Tester",
                sku = "tester-po_option_1",
                onHand = 10,
            ),
        )
        shipbobServiceApi.addInventoryLevel(
            createInventoryLevelItem(
                inventoryId = 333,
                name = "Regular Product Option 2",
                sku = "po_option_2",
                onHand = 20,
                committed = 3,
            ),
        )

        val shipBobInventoryItems = mutableListOf<InventoryItem>()
        shipbobFulfillmentVendorClient.fetchVendorInventory(brandToken) { items ->
            shipBobInventoryItems.addAll(items)
        }
        assertThat(shipBobInventoryItems).hasSize(2)
        with(shipBobInventoryItems) {
            assertThat(map { it.vendorInventoryId }).containsExactly("111", "333")
            assertThat(map { it.sku }).containsExactly("po_option_1", "po_option_2")
        }
    }

    @Test
    fun `fetchVendorInventoryByIds maps fulfillable and exception quantities`() {
        shipbobServiceApi.addInventoryLevel(
            createInventoryLevelItem(inventoryId = 1, name = "Item", sku = "po_item", onHand = 50)
                .copy(totalFulfillableQuantity = 42, totalExceptionQuantity = 3),
        )

        val item = shipbobFulfillmentVendorClient
            .fetchVendorInventoryByIds(Token.generate<BRAND>(), listOf("1"))
            .single()

        assertThat(item.fulfillableQuantity).isEqualTo(42)
        assertThat(item.exceptionQuantity).isEqualTo(3)
    }

    @Test
    fun `fetchVendorInventory filters out inactive inventory items`() {
        val brandToken = Token.generate<BRAND>()

        shipbobServiceApi.addInventoryLevel(
            createInventoryLevelItem(inventoryId = 1, name = "Active Item", sku = "po_active", onHand = 10),
        )
        shipbobServiceApi.addInventoryLevel(
            createInventoryLevelItem(inventoryId = 2, name = "Deleted Item", sku = "po_deleted", onHand = 5, isActive = false),
        )

        val collected = mutableListOf<InventoryItem>()
        shipbobFulfillmentVendorClient.fetchVendorInventory(brandToken) { items ->
            collected.addAll(items)
        }

        assertThat(collected).hasSize(1)
        assertThat(collected.single().vendorInventoryId).isEqualTo("1")
    }

    @Test
    fun `updateVendorProduct creates tester product when option has testers enabled`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                    ),
                ),
            ),
        )

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Test Product",
                unitMultiplier = 1,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = productOptionToken,
                        name = "Test Option",
                        hasTesters = true,
                        sku = "TEST-SKU",
                        gtin = "TEST-GTIN",
                        tariffCode = "1234567890",
                        fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"),
                    ),
                ),
            ),
        )

        val testerProduct = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProduct.variants).hasSize(1)
        with(testerProduct.variants.single()) {
            assertThat(name).isEqualTo("Test Option - Tester")
            assertThat(sku).isEqualTo("tester-${productOptionToken.id}")
            assertThat(gtin).isEqualTo("tester-TEST-GTIN")
            assertThat(barcodes.map { it.value }).containsExactly("FULFILLMENT-BARCODE-TESTER")
        }
    }

    @Test
    fun `updateVendorProduct skips tester creation when no options have testers`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                    ),
                ),
            ),
        )

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Updated Product",
                unitMultiplier = 1,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = productOptionToken,
                        name = "Test Option",
                        hasTesters = false,
                        sku = "TEST-SKU",
                        gtin = "TEST-GTIN",
                        tariffCode = "1234567890",
                    ),
                ),
            ),
        )

        val allProducts = shipbobServiceApi.getProducts()
        assertThat(allProducts).hasSize(1)
        assertThat(allProducts.single().name).isEqualTo("Each | Updated Product")
    }

    @Test
    fun `updateVendorProduct handles already-existing tester product idempotently`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                        hasTesters = true,
                    ),
                ),
            ),
        )

        val testerProductsBefore = shipbobServiceApi.getProducts().filter { it.name == "Test Product - Tester" }
        assertThat(testerProductsBefore).hasSize(1)

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Test Product",
                unitMultiplier = 1,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = productOptionToken,
                        name = "Test Option",
                        hasTesters = true,
                        sku = "TEST-SKU",
                        gtin = "TEST-GTIN",
                        tariffCode = "1234567890",
                    ),
                ),
            ),
        )

        val testerProductsAfter = shipbobServiceApi.getProducts().filter { it.name == "Test Product - Tester" }
        assertThat(testerProductsAfter).hasSize(1)
    }

    @Test
    fun `updateVendorProduct preserves existing barcodes when barcode sync is disabled for brand`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                        fulfillmentBarcodes = listOf("EXISTING-BARCODE"),
                    ),
                ),
            ),
        )

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        val existingBarcodes = shipbobServiceApi.getProducts().single().variants.single().barcodes
        assertThat(existingBarcodes.map { it.value }).containsExactly("EXISTING-BARCODE")
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)
        every { settings.get(brandToken, DISABLE_SHIPBOB_BARCODE_SYNC_260410) } returns true

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Updated Product",
                unitMultiplier = 1,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = productOptionToken,
                        name = "Updated Option",
                        hasTesters = false,
                        sku = "UPDATED-SKU",
                        gtin = "UPDATED-GTIN",
                        tariffCode = "1234567890",
                        fulfillmentBarcodes = listOf("UPDATED-BARCODE"),
                    ),
                ),
            ),
        )

        assertThat(shipbobServiceApi.getProducts().single().variants.single().barcodes).isEqualTo(existingBarcodes)
    }

    @Test
    fun `deactivateVendorVariant sends PATCH with status_id 2 and a deleted variant name`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                    ),
                ),
            ),
        )
        val shipbobProductId = createResponse.vendorId
        val shipbobVariantId = createResponse.options.single().id.toString()
        val deletedVariantName = "deleted | $OPTION_NAME | $BRAND_CODE | ${productOptionToken.id}"

        every {
            transactor.callPrimaryReadOnly<Any>(any(), any())
        } returns (shipbobProductId to shipbobVariantId)

        shipbobFulfillmentVendorClient.deactivateVendorVariant(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            optionName = OPTION_NAME,
            brandCode = BRAND_CODE,
        )

        val request = shipbobServiceApi.getLastDeactivateVariantsRequest()!!
        assertThat(request.id).isEqualTo(shipbobProductId.toLong())
        with(request.variants.single()) {
            assertThat(id).isEqualTo(shipbobVariantId.toLong())
            assertThat(statusId).isEqualTo(STATUS_ID_INACTIVE)
            assertThat(name).isEqualTo(deletedVariantName)
        }
        assertThat(shipbobServiceApi.getVariantStatusId(shipbobVariantId.toLong())).isEqualTo(STATUS_ID_INACTIVE)
    }

    @Test
    fun `deactivateVendorVariant falls back to the option token when the option name and brand code are missing`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                    ),
                ),
            ),
        )
        every {
            transactor.callPrimaryReadOnly<Any>(any(), any())
        } returns (createResponse.vendorId to createResponse.options.single().id.toString())

        shipbobFulfillmentVendorClient.deactivateVendorVariant(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            optionName = null,
            brandCode = null,
        )

        val request = shipbobServiceApi.getLastDeactivateVariantsRequest()!!
        assertThat(request.variants.single().name).isEqualTo("deleted | ${productOptionToken.id}")
    }

    @Test
    fun `deactivateVendorVariant is a no-op when no vendor match exists for the option`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        every { transactor.callPrimaryReadOnly<Any>(any(), any()) } returns (null to null)

        shipbobFulfillmentVendorClient.deactivateVendorVariant(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            optionName = OPTION_NAME,
            brandCode = BRAND_CODE,
        )

        assertThat(shipbobServiceApi.getLastDeactivateVariantsRequest()).isNull()
        assertThat(shipbobServiceApi.getProducts()).isEmpty()
    }

    @Test
    fun `deactivateVendorVariant throws VariantHasInventory when ShipBob rejects due to inventory`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                    ),
                ),
            ),
        )
        val shipbobProductId = createResponse.vendorId
        val shipbobVariantId = createResponse.options.single().id.toString()

        every {
            transactor.callPrimaryReadOnly<Any>(any(), any())
        } returns (shipbobProductId to shipbobVariantId)

        shipbobServiceApi.setNextDeactivateVariantsFailure(
            statusCode = 422,
            message = """
                {
                  "title": "The given request could not be processed due to the following validation errors",
                  "status": 422,
                  "error": "ValidationException",
                  "message": "Unable to de-activate Variant TESTER | Natural Vine Zipper Pouch Bag - Ecofriendly, handmade | Mini (tester-po_jj5afjccxh) due to active quantity on hand. Inventory: 22400754 with Quantity of 9",
                  "failed_validations": [
                    {
                      "property_name": "variants.status_id",
                      "error_message": "Unable to de-activate Variant TESTER | Natural Vine Zipper Pouch Bag - Ecofriendly, handmade | Mini (tester-po_jj5afjccxh) due to active quantity on hand. Inventory: 22400754 with Quantity of 9"
                    }
                  ]
                }
            """.trimIndent(),
        )

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.deactivateVendorVariant(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                optionName = OPTION_NAME,
                brandCode = BRAND_CODE,
            )
        }.isInstanceOf<FulfillmentVendorClientException.VariantHasInventory>()

        val renameRequest = shipbobServiceApi.getLastDeactivateVariantsRequest()!!
        with(renameRequest.variants.single()) {
            assertThat(id).isEqualTo(shipbobVariantId.toLong())
            assertThat(statusId).isEqualTo(STATUS_ID_ACTIVE)
            assertThat(name).isEqualTo("deleted | $OPTION_NAME | $BRAND_CODE | ${productOptionToken.id}")
        }
        assertThat(shipbobServiceApi.getVariantStatusId(shipbobVariantId.toLong())).isEqualTo(STATUS_ID_ACTIVE)
    }

    private fun registerBundleWithComponents(
        componentCount: Int,
        onHandPerComponent: Int,
        bundleInventoryId: Long = 999L,
    ) {
        val componentDefinitions = (0 until componentCount).map { index ->
            val sku = "component-sku-$index"
            val inventoryId = 1_000L + index
            shipbobServiceApi.addProduct(sku = sku, inventoryId = inventoryId)
            shipbobServiceApi.addInventoryLevel(
                createInventoryLevelItem(
                    inventoryId = inventoryId.toInt(),
                    name = sku,
                    sku = sku,
                    onHand = onHandPerComponent,
                ),
            )
            ShipbobBundleDefinition(
                productId = inventoryId,
                variantId = inventoryId,
                variantSku = sku,
                quantity = 1,
            )
        }
        shipbobServiceApi.addBundleProduct(
            inventoryId = bundleInventoryId,
            sku = "bundle-sku",
            bundleDefinition = componentDefinitions,
        )
    }

    private fun createInventoryLevelItem(
        inventoryId: Int,
        name: String,
        sku: String,
        onHand: Int,
        committed: Int = 0,
        isActive: Boolean = true,
    ): ShipbobInventoryLevelItem {
        return ShipbobInventoryLevelItem(
            inventoryId = inventoryId,
            name = name,
            sku = sku,
            isActive = isActive,
            totalOnHandQuantity = onHand,
            totalCommittedQuantity = committed,
            totalFulfillableQuantity = 0,
            totalSellableQuantity = 0,
            totalBackorderedQuantity = 0,
            totalAwaitingQuantity = 0,
            totalExceptionQuantity = 0,
            totalInternalTransferQuantity = 0,
        )
    }

    private fun createClient(api: FakeShipbobServiceApi = shipbobServiceApi): ShipbobFulfillmentVendorClient {
        return createShipbobFulfillmentVendorClient(
            transactor = transactor,
            dbFulfillmentProductVendorMatchesFactory = dbFulfillmentProductVendorMatchesFactory,
            clock = clock,
            shipbobServiceApi = api,
            fulfillmentAuthenticationService = fulfillmentAuthenticationService,
            orderRequestConverter = orderRequestConverter,
            secretConfigVars = secretConfigVars,
            settings = settings,
            shipbobCustomsDescriptionAiSummarizer = shipbobCustomsDescriptionAiSummarizer,
            gson = gson,
            env = env,
            shipbobChannelResolver = ShipbobChannelResolver(api, env),
        )
    }

    private fun createOrderClient(
        shipbobServiceApiWithLongTimeout: FakeShipbobServiceApi = shipbobServiceApi,
    ): ShipbobOrderClient =
        ShipbobOrderClient(
            shipbobServiceApi = shipbobServiceApi,
            shipbobServiceApiWithLongTimeout = shipbobServiceApiWithLongTimeout,
            shipbobAuthorizationResolver = ShipbobAuthorizationResolver(
                fulfillmentAuthenticationService = fulfillmentAuthenticationService,
                secretConfigVars = secretConfigVars,
            ),
            orderRequestConverter = orderRequestConverter,
            settings = settings,
            env = env,
            shipbobChannelResolver = ShipbobChannelResolver(shipbobServiceApi, env),
        )

    private fun brandAccount(brandToken: Token<BRAND> = Token.generate()): BrandAccount =
        BrandAccount(brandToken)

    private fun parentAccount(): ParentAccount = ParentAccount(FaireAccount.SHIPBOB)

    private fun createOrderRequest(): FulfillmentCreateOrderRequest {
        return FulfillmentCreateOrderRequest(
            fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>(),
            fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
            totalOrderValue = FaireMoney(amountCents = 5000L, currency = "USD"),
            startFulfillmentAt = DateTime(2024, 1, 1, 0, 0),
            items = listOf(
                FulfillmentCreateOrderItem(productOptionToken = Token.generate(), quantity = 1, itemType = FulfillmentRequestItemType.REGULAR),
            ),
            shippingAddress = Address(
                name = "Test Recipient",
                address1 = "123 Test St",
                address2 = null,
                city = "Test City",
                state = "CA",
                postalCode = "12345",
                iso3CountryCode = ISO3166Alpha3.USA,
            ),
            sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id,
        )
    }
}
