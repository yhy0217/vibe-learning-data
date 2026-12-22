package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_BARCODE_SYNC_260410
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGson
import com.faire.vendor.shipbob.models.ShipbobChannel
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val COMMON_CREATE_PRODUCT_OPTION = FulfillmentCreateProductOption(
    productOptionToken = Token.generate<PRODUCT_OPTION>(),
    name = "Test Option",
    hasTesters = false,
    sku = "TEST-SKU",
    gtin = "TEST-GTIN",
    tariffCode = "1234567890",
)

private val COMMON_CREATE_PRODUCT_REQUEST = FulfillmentCreateProductRequest(
    productToken = Token.generate<PRODUCT>(),
    name = "Test Product",
    unitMultiplier = 1,
    madeInCountry = null,
    options = listOf(COMMON_CREATE_PRODUCT_OPTION),
)

private const val SHIPBOB_CUSTOMS_DESCRIPTION_MAX_LENGTH = 125
private val DESCRIPTION_AT_LIMIT = "a".repeat(SHIPBOB_CUSTOMS_DESCRIPTION_MAX_LENGTH)

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientCreateProductTest {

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

    private val clock = TestClock()

    private lateinit var shipbobFulfillmentVendorClient: ShipbobFulfillmentVendorClient

    @BeforeEach
    fun setup() {
        every { fulfillmentAuthenticationService.getAccessToken(any(), any()) } returns SecretString("access-token")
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
        shipbobFulfillmentVendorClient = createClient(shipbobServiceApi)
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 123, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
    }

    @Test
    fun `createVendorProduct successfully creates an 'each pick' product`() {
        // Given - A request to create a vendor product with a unit multiplier of 1
        val product = COMMON_CREATE_PRODUCT_REQUEST

        // When - Creating the vendor product
        val response = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        // Then - The product is created successfully as an 'each pick' product
        assertThat(response.vendorId).isNotNull()
        assertThat(response.name).isEqualTo("Each | Test Product")
        assertThat(response.options).hasSize(1)

        val option = response.options.single()
        assertThat(option.name).isEqualTo("Each | Test Option | Test Product | TEST-SKU")
        assertThat(option.sku)
            .isNotEqualTo("TEST-SKU") // We use the product option token for the SKU to ensure uniqueness in ShipBob
            .isEqualTo(COMMON_CREATE_PRODUCT_OPTION.productOptionToken.id)
        assertThat(option.gtin).isEqualTo("TEST-GTIN")
        assertThat(option.vendorInventoryId).isNotNull()
        assertThat(option.vendorOnHandQuantity).isEqualTo(0)
        assertThat(option.createdAt).isNotNull()
        assertThat(option.updatedAt).isNotNull()
    }

    @Test
    fun `createVendorProduct prepends 'CASE PICK' with unit multiplier for 'case pick' products`() {
        // Given - A request to create a vendor product with a unit multiplier greater than 1 (making it a 'case pick' product)
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(unitMultiplier = 2)

        // When - Creating the vendor product
        val response = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        // Then - The product and option names use the case pick format - `Case of $unitMultiplier $name`
        assertThat(response.name).isEqualTo("Case of 2 Test Product")
        assertThat(response.options.single().name).isEqualTo("Case of 2 Test Option | Test Product | TEST-SKU")
    }

    @Test
    fun `createVendorProduct omits barcodes when barcode sync is disabled for brand`() {
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, DISABLE_SHIPBOB_BARCODE_SYNC_260410) } returns true

        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                COMMON_CREATE_PRODUCT_OPTION.copy(
                    hasTesters = true,
                    fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"),
                ),
            ),
        )

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = product,
        )

        assertThat(shipbobServiceApi.getLastCreatedProduct().variants.single().barcodes).isEmpty()

        val testerProduct = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProduct.variants.single().barcodes).isEmpty()
    }

    @Test
    fun `createVendorProduct creates a separate product for each option with testers`() {
        val testerOption = COMMON_CREATE_PRODUCT_OPTION.copy(
            hasTesters = true,
            fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"),
        )
        val regularOption = FulfillmentCreateProductOption(
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            name = "Second Option",
            hasTesters = false,
            sku = "SECOND-SKU",
            gtin = "SECOND-GTIN",
            tariffCode = "1234567890",
        )
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            options = listOf(testerOption, regularOption),
        )

        val response = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        assertThat(response.vendorId).isNotNull()
        assertThat(response.name).isEqualTo("Each | Test Product")
        assertThat(response.options).hasSize(2)

        val optionsByToken = response.options.associateBy { it.productOptionToken }
        with(optionsByToken.getValue(testerOption.productOptionToken)) {
            assertThat(name).isEqualTo("Each | Test Option | Test Product | TEST-SKU")
            assertThat(sku).isEqualTo(testerOption.productOptionToken.id)
            assertThat(gtin).isEqualTo("TEST-GTIN")
        }
        with(optionsByToken.getValue(regularOption.productOptionToken)) {
            assertThat(name).isEqualTo("Each | Second Option | Test Product | SECOND-SKU")
            assertThat(sku).isEqualTo(regularOption.productOptionToken.id)
            assertThat(gtin).isEqualTo("SECOND-GTIN")
        }

        val testerProduct = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProduct.variants).hasSize(1)
        with(testerProduct.variants.single()) {
            assertThat(name).isEqualTo("Test Option - Tester")
            assertThat(sku).isEqualTo("tester-${testerOption.productOptionToken.id}")
            assertThat(gtin).isEqualTo("tester-TEST-GTIN")
            assertThat(barcodes.map { it.value }).containsExactly("FULFILLMENT-BARCODE-TESTER")
        }
    }

    @Test
    fun `createVendorProduct uses product name for option when option name is empty (single each product)`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                COMMON_CREATE_PRODUCT_OPTION.copy(name = ""),
            ),
        )

        val response = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        assertThat(response.name).isEqualTo("Each | Test Product")
        assertThat(response.options.single().name).isEqualTo("Each | Test Product | TEST-SKU")
    }

    @Test
    fun `createVendorProduct uses product name for option when option name is empty (single case product)`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                COMMON_CREATE_PRODUCT_OPTION.copy(name = ""),
            ),
            unitMultiplier = 3,
        )

        val response = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        assertThat(response.name).isEqualTo("Case of 3 Test Product")
        assertThat(response.options.single().name).isEqualTo("Case of 3 Test Product | TEST-SKU")
    }

    @Test
    fun `createVendorProduct sends description in customs when provided`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(description = "A delightful test product")

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        val customs = shipbobServiceApi.getLastCreatedProduct().variants.single().customs
        assertThat(customs?.description).isEqualTo("A delightful test product")
    }

    @Test
    fun `createVendorProduct sends null customs description when not provided`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(description = null)

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        val customs = shipbobServiceApi.getLastCreatedProduct().variants.single().customs
        assertThat(customs?.description).isNull()
    }

    @Test
    fun `createVendorProduct sends customs description when length is exactly 125`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(description = DESCRIPTION_AT_LIMIT)

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        val customs = shipbobServiceApi.getLastCreatedProduct().variants.single().customs
        assertThat(customs?.description).isEqualTo(DESCRIPTION_AT_LIMIT)
    }

    @Test
    fun `createVendorProduct sends wholesale price in whole dollars as customs value`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                COMMON_CREATE_PRODUCT_OPTION.copy(wholesalePriceCents = 1250L),
            ),
        )

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        val customs = shipbobServiceApi.getLastCreatedProduct().variants.single().customs
        assertThat(customs?.value).isEqualTo(13L) // 1250 cents = $12.50 -> rounds to $13
    }

    @Test
    fun `createVendorProduct multiplies wholesale price by unit multiplier for case pick customs value`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            unitMultiplier = 4,
            options = listOf(
                COMMON_CREATE_PRODUCT_OPTION.copy(wholesalePriceCents = 1250L),
            ),
        )

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        val customs = shipbobServiceApi.getLastCreatedProduct().variants.single().customs
        assertThat(customs?.value).isEqualTo(50L) // 1250 cents/each * 4 = $50.00/case
    }

    @Test
    fun `createVendorProduct sends null customs value when wholesale price is not provided`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                COMMON_CREATE_PRODUCT_OPTION.copy(wholesalePriceCents = null),
            ),
        )

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        val customs = shipbobServiceApi.getLastCreatedProduct().variants.single().customs
        assertThat(customs?.value).isNull()
    }

    @Test
    fun `createVendorProduct omits tester customs value when wholesale price is zero`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                COMMON_CREATE_PRODUCT_OPTION.copy(
                    hasTesters = true,
                    wholesalePriceCents = 0L,
                ),
            ),
        )

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        val testerProduct = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        val testerCustoms = testerProduct.variants.single().customs
        assertThat(testerCustoms?.value).isNull()
    }

    @Test
    fun `createVendorProduct sends tester customs description and wholesale value`() {
        val product = COMMON_CREATE_PRODUCT_REQUEST.copy(
            description = "Tester description",
            options = listOf(
                COMMON_CREATE_PRODUCT_OPTION.copy(
                    hasTesters = true,
                    wholesalePriceCents = 1499L,
                ),
            ),
        )

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )

        val testerProduct = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        val testerCustoms = testerProduct.variants.single().customs
        assertThat(testerCustoms?.description).isEqualTo("Tester description")
        assertThat(testerCustoms?.value).isEqualTo(15L)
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
}
