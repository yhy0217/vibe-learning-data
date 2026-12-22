package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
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
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGson
import com.faire.vendor.shipbob.models.ShipbobChannel
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TESTER_PRODUCT_NAME = "Test Product - Tester"

private val CREATE_PRODUCT_REQUEST = FulfillmentCreateProductRequest(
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
internal class ShipbobFulfillmentVendorClientBarcodeTest {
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
        shipbobFulfillmentVendorClient = createClient()
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 123, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
    }

    @Test
    fun `createVendorProduct sends only fulfillment barcode and ignores SKU and GTIN`() {
        val barcodes = createProductBarcodesFor(fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"))

        assertThat(barcodes).containsExactly("FULFILLMENT-BARCODE")
    }

    @Test
    fun `createVendorProduct sends empty barcodes when there is no fulfillment barcode`() {
        val barcodes = createProductBarcodesFor(fulfillmentBarcodes = listOf())

        assertThat(barcodes).isEmpty()
    }

    @Test
    fun `createVendorProduct sends only suffixed fulfillment barcode for testers`() {
        val barcodes = createTesterProductBarcodesFor(fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"))

        assertThat(barcodes).containsExactly("FULFILLMENT-BARCODE-TESTER")
    }

    @Test
    fun `createVendorProduct sends empty tester barcodes when there is no fulfillment barcode`() {
        val barcodes = createTesterProductBarcodesFor(fulfillmentBarcodes = listOf())

        assertThat(barcodes).isEmpty()
    }

    @Test
    fun `createVendorProduct sends every fulfillment barcode`() {
        val barcodes = createProductBarcodesFor(
            fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE-1", "FULFILLMENT-BARCODE-2"),
        )

        assertThat(barcodes).containsExactly("FULFILLMENT-BARCODE-1", "FULFILLMENT-BARCODE-2")
    }

    @Test
    fun `createVendorProduct sends every suffixed fulfillment barcode for testers`() {
        val barcodes = createTesterProductBarcodesFor(
            fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE-1", "FULFILLMENT-BARCODE-2"),
        )

        assertThat(barcodes).containsExactly("FULFILLMENT-BARCODE-1-TESTER", "FULFILLMENT-BARCODE-2-TESTER")
    }

    @Test
    fun `createVendorProduct omits barcodes when barcode sync is disabled`() {
        every { settings.get(any<Token<BRAND>>(), DISABLE_SHIPBOB_BARCODE_SYNC_260410) } returns true

        val barcodes = createProductBarcodesFor(fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"))

        assertThat(barcodes).isEmpty()
    }

    @Test
    fun `updateVendorProduct sends every fulfillment barcode`() {
        val brandToken = Token.generate<BRAND>()
        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    CREATE_PRODUCT_REQUEST.options.first().copy(fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE-1")),
                ),
            ),
        )
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (createResponse.vendorId to shipbobOptionIds)
        val option = CREATE_PRODUCT_REQUEST.options.first()

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = CREATE_PRODUCT_REQUEST.productToken,
                name = CREATE_PRODUCT_REQUEST.name,
                unitMultiplier = 1,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = option.productOptionToken,
                        name = option.name,
                        hasTesters = false,
                        sku = option.sku,
                        gtin = option.gtin,
                        tariffCode = option.tariffCode,
                        fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE-1", "FULFILLMENT-BARCODE-2"),
                    ),
                ),
            ),
        )

        assertThat(shipbobServiceApi.getProducts().single().variants.single().barcodes.map { it.value })
            .containsExactly("FULFILLMENT-BARCODE-1", "FULFILLMENT-BARCODE-2")
    }

    @Test
    fun `createVendorProduct omits tester barcodes when tester barcode sync is disabled`() {
        every { settings.get(any<Token<BRAND>>(), DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817) } returns true

        val barcodes = createTesterProductBarcodesFor(fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"))

        assertThat(barcodes).isEmpty()
    }

    @Test
    fun `createVendorProduct keeps non-tester barcodes when tester barcode sync is disabled`() {
        every { settings.get(any<Token<BRAND>>(), DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817) } returns true

        createProductWithTesters(fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"))

        val mainProduct = shipbobServiceApi.getProducts().single { it.name != TESTER_PRODUCT_NAME }
        assertThat(mainProduct.variants.single().barcodes.map { it.value })
            .containsExactly("FULFILLMENT-BARCODE")
    }

    private fun createProductBarcodesFor(fulfillmentBarcodes: List<String>): List<String?> {
        val product = CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                CREATE_PRODUCT_REQUEST.options.first().copy(fulfillmentBarcodes = fulfillmentBarcodes),
            ),
        )
        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )
        return shipbobServiceApi.getLastCreatedProduct().variants.single().barcodes.map { it.value }
    }

    private fun createTesterProductBarcodesFor(fulfillmentBarcodes: List<String>): List<String?> {
        createProductWithTesters(fulfillmentBarcodes = fulfillmentBarcodes)
        val testerProduct = shipbobServiceApi.getProducts().single { it.name == TESTER_PRODUCT_NAME }
        return testerProduct.variants.single().barcodes.map { it.value }
    }

    private fun createProductWithTesters(fulfillmentBarcodes: List<String>) {
        val product = CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                CREATE_PRODUCT_REQUEST.options.first().copy(
                    hasTesters = true,
                    fulfillmentBarcodes = fulfillmentBarcodes,
                ),
            ),
        )
        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate(),
            product = product,
        )
    }

    private fun createClient(): ShipbobFulfillmentVendorClient {
        return createShipbobFulfillmentVendorClient(
            transactor = transactor,
            dbFulfillmentProductVendorMatchesFactory = dbFulfillmentProductVendorMatchesFactory,
            clock = clock,
            shipbobServiceApi = shipbobServiceApi,
            fulfillmentAuthenticationService = fulfillmentAuthenticationService,
            orderRequestConverter = orderRequestConverter,
            secretConfigVars = secretConfigVars,
            settings = settings,
            shipbobCustomsDescriptionAiSummarizer = shipbobCustomsDescriptionAiSummarizer,
            gson = gson,
            env = env,
            shipbobChannelResolver = ShipbobChannelResolver(shipbobServiceApi, env),
        )
    }
}
