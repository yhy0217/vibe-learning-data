package com.faire.shipping.fulfillment.service.shipbob

import com.faire.address.Country
import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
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
import com.faire.shipping.fulfillment.service.FulfillmentProductResponse
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGson
import com.faire.vendor.shipbob.models.ShipbobChannel
import com.faire.vendor.shipbob.models.ShipbobCreateProductResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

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
internal class ShipbobFulfillmentVendorClientTesterSyncTest {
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
        shipbobFulfillmentVendorClient = createShipbobFulfillmentVendorClient(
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
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 123, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
    }

    @Test
    fun `updateVendorProduct updates existing tester product country of origin`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                madeInCountry = null,
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                        hasTesters = true,
                    ),
                ),
            ),
        )

        val testerProductBefore = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProductBefore.variants.single().customs?.countryCodeOfOrigin).isNull()

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Test Product",
                unitMultiplier = 1,
                madeInCountry = Country.CHN,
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

        val testerProductAfter = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProductAfter.variants.single().customs?.countryCodeOfOrigin).isEqualTo("CN")
    }

    @Test
    fun `updateVendorProduct adds tester variant when testers enabled on second option later`() {
        val brandToken = Token.generate<BRAND>()
        val firstOptionToken = Token.generate<PRODUCT_OPTION>()
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = firstOptionToken,
                        name = "First Option",
                        hasTesters = true,
                        sku = "FIRST-SKU",
                        gtin = "FIRST-GTIN",
                    ),
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = secondOptionToken,
                        name = "Second Option",
                        hasTesters = false,
                        sku = "SECOND-SKU",
                        gtin = "SECOND-GTIN",
                    ),
                ),
            ),
        )

        val testerProductBefore = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProductBefore.variants).hasSize(1)
        assertThat(testerProductBefore.variants.single().sku).isEqualTo("tester-${firstOptionToken.id}")

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Test Product",
                unitMultiplier = 1,
                madeInCountry = Country.CHN,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = firstOptionToken,
                        name = "First Option",
                        hasTesters = true,
                        sku = "FIRST-SKU",
                        gtin = "FIRST-GTIN",
                        tariffCode = "1234567890",
                    ),
                    FulfillmentUpdateProductOption(
                        productOptionToken = secondOptionToken,
                        name = "Second Option",
                        hasTesters = true,
                        sku = "SECOND-SKU",
                        gtin = "SECOND-GTIN",
                        tariffCode = "1234567890",
                    ),
                ),
            ),
        )

        val testerProductAfter = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProductAfter.variants).hasSize(2)
        assertThat(testerProductAfter.variants.map { it.sku }).containsExactlyInAnyOrder(
            "tester-${firstOptionToken.id}",
            "tester-${secondOptionToken.id}",
        )
        assertThat(testerProductAfter.variants).allMatch { it.customs?.countryCodeOfOrigin == "CN" }
    }

    @Test
    fun `updateVendorProduct completes when tester create conflicts with skus not found by lookup`() {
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

        val productsBeforeUpdate = shipbobServiceApi.getProducts()
        assertThat(productsBeforeUpdate).hasSize(1)
        assertThat(productsBeforeUpdate.single().name).isEqualTo("Each | Test Product")

        val testerSku = "tester-${productOptionToken.id}"
        shipbobServiceApi.setNextCreateProductFailure(
            statusCode = 422,
            message = """
                {
                  "title": "The given request could not be processed due to the following validation errors",
                  "status": 422,
                  "error": "ValidationException",
                  "message": "Following sku/seller_sku already exist in the product catalog: $testerSku",
                  "failed_validations": [
                    {
                      "property_name": "variants.sku",
                      "error_message": "Following sku/seller_sku already exist in the product catalog: $testerSku"
                    }
                  ]
                }
            """.trimIndent(),
        )

        val updateResponse = shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Updated Product",
                unitMultiplier = 1,
                madeInCountry = Country.CHN,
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

        assertThat(updateResponse.name).isEqualTo("Each | Updated Product")
        assertThat(shipbobServiceApi.getProducts()).hasSize(1)
    }

    @Test
    fun `createVendorProduct disambiguates tester variant names when options share a name`() {
        val brandToken = Token.generate<BRAND>()
        val firstOptionToken = Token.generate<PRODUCT_OPTION>()
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = firstOptionToken,
                        name = "Blue",
                        hasTesters = true,
                        sku = "FIRST-SKU",
                        gtin = "FIRST-GTIN",
                    ),
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = secondOptionToken,
                        name = "Blue",
                        hasTesters = true,
                        sku = "SECOND-SKU",
                        gtin = "SECOND-GTIN",
                    ),
                ),
            ),
        )

        val testerProduct = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProduct.variants.map { it.name }).containsExactlyInAnyOrder(
            "Blue - Tester | tester-${firstOptionToken.id}",
            "Blue - Tester | tester-${secondOptionToken.id}",
        )
    }

    @Test
    fun `updateVendorProduct disambiguates tester variant names when options share a name`() {
        val brandToken = Token.generate<BRAND>()
        val firstOptionToken = Token.generate<PRODUCT_OPTION>()
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = firstOptionToken,
                        name = "Blue",
                        hasTesters = true,
                        sku = "FIRST-SKU",
                        gtin = "FIRST-GTIN",
                    ),
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = secondOptionToken,
                        name = "Blue",
                        hasTesters = false,
                        sku = "SECOND-SKU",
                        gtin = "SECOND-GTIN",
                    ),
                ),
            ),
        )

        val testerProductBefore = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProductBefore.variants.single().name).isEqualTo("Blue - Tester")

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Test Product",
                unitMultiplier = 1,
                madeInCountry = Country.CHN,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = firstOptionToken,
                        name = "Blue",
                        hasTesters = true,
                        sku = "FIRST-SKU",
                        gtin = "FIRST-GTIN",
                        tariffCode = "1234567890",
                    ),
                    FulfillmentUpdateProductOption(
                        productOptionToken = secondOptionToken,
                        name = "Blue",
                        hasTesters = true,
                        sku = "SECOND-SKU",
                        gtin = "SECOND-GTIN",
                        tariffCode = "1234567890",
                    ),
                ),
            ),
        )

        val testerProductAfter = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProductAfter.variants).hasSize(2)
        assertThat(testerProductAfter.variants.map { it.name }).containsExactlyInAnyOrder(
            "Blue - Tester | tester-${firstOptionToken.id}",
            "Blue - Tester | tester-${secondOptionToken.id}",
        )
    }

    @Test
    fun `updateVendorProduct leaves existing tester barcodes untouched when tester barcode sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                        hasTesters = true,
                        fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"),
                    ),
                ),
            ),
        )

        val testerProductBefore = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProductBefore.variants.single().barcodes.map { it.value })
            .containsExactly("FULFILLMENT-BARCODE-TESTER")

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)
        every { settings.get(brandToken, DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817) } returns true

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
                        sku = "NEW-SKU",
                        gtin = "NEW-GTIN",
                        tariffCode = "1234567890",
                        fulfillmentBarcodes = listOf("NEW-FULFILLMENT-BARCODE"),
                    ),
                ),
            ),
        )

        val testerProductAfter = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProductAfter.variants.single().barcodes.map { it.value })
            .containsExactly("FULFILLMENT-BARCODE-TESTER")

        val mainProduct = shipbobServiceApi.getProducts().single { it.name != "Test Product - Tester" }
        assertThat(mainProduct.variants.single().barcodes.map { it.value })
            .containsExactly("NEW-FULFILLMENT-BARCODE")
    }

    @Test
    fun `updateVendorProduct omits barcodes on a tester product it creates when tester barcode sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                        hasTesters = false,
                    ),
                ),
            ),
        )

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)
        every { settings.get(brandToken, DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817) } returns true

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
        assertThat(testerProduct.variants.single().barcodes).isEmpty()
    }

    @Test
    fun `updateVendorProduct updates each tester variant in the tester product that already holds it`() {
        val fixture = createTwoTesterProducts()
        assertThat(testerProductsInShipbob()).hasSize(2)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = fixture.brandToken,
            product = buildUpdateRequest(
                madeInCountry = Country.CHN,
                testerUpdateOption(fixture.firstOptionToken, "First"),
                testerUpdateOption(fixture.secondOptionToken, "Second"),
            ),
        )

        with(testerProductsInShipbob()) {
            assertThat(this).hasSize(2)
            assertThat(map { product -> product.variants.map { it.sku } }).containsExactlyInAnyOrder(
                listOf("tester-${fixture.firstOptionToken.id}"),
                listOf("tester-${fixture.secondOptionToken.id}"),
            )
            assertThat(flatMap { it.variants }).allMatch { it.customs?.countryCodeOfOrigin == "CN" }
        }
    }

    @Test
    fun `updateVendorProduct adds a new tester variant to the first existing tester product`() {
        val fixture = createTwoTesterProducts()
        val newOptionToken = Token.generate<PRODUCT_OPTION>()

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = fixture.brandToken,
            product = buildUpdateRequest(
                madeInCountry = null,
                testerUpdateOption(newOptionToken, "Third"),
                testerUpdateOption(fixture.firstOptionToken, "First"),
                testerUpdateOption(fixture.secondOptionToken, "Second"),
            ),
        )

        with(testerProductsInShipbob()) {
            assertThat(this).hasSize(2)
            assertThat(map { product -> product.variants.map { it.sku } }).containsExactlyInAnyOrder(
                listOf("tester-${fixture.firstOptionToken.id}", "tester-${newOptionToken.id}"),
                listOf("tester-${fixture.secondOptionToken.id}"),
            )
        }
    }

    @Test
    fun `updateVendorProduct finds existing tester product when newly enabled option is listed first`() {
        val brandToken = Token.generate<BRAND>()
        val firstOptionToken = Token.generate<PRODUCT_OPTION>()
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = firstOptionToken,
                        name = "First Option",
                        hasTesters = true,
                        sku = "FIRST-SKU",
                        gtin = "FIRST-GTIN",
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
                        productOptionToken = secondOptionToken,
                        name = "Second Option",
                        hasTesters = true,
                        sku = "SECOND-SKU",
                        gtin = "SECOND-GTIN",
                        tariffCode = "1234567890",
                    ),
                    FulfillmentUpdateProductOption(
                        productOptionToken = firstOptionToken,
                        name = "First Option",
                        hasTesters = true,
                        sku = "FIRST-SKU",
                        gtin = "FIRST-GTIN",
                        tariffCode = "1234567890",
                    ),
                ),
            ),
        )

        val testerProduct = shipbobServiceApi.getProducts().single { it.name == "Test Product - Tester" }
        assertThat(testerProduct.variants).hasSize(2)
        assertThat(testerProduct.variants.map { it.sku }).containsExactlyInAnyOrder(
            "tester-${firstOptionToken.id}",
            "tester-${secondOptionToken.id}",
        )
    }

    private fun testerProductsInShipbob(): List<ShipbobCreateProductResponse> =
        shipbobServiceApi.getProducts().filter { it.name.endsWith("- Tester") }

    private fun testerUpdateOption(
        productOptionToken: Token<PRODUCT_OPTION>,
        label: String,
    ): FulfillmentUpdateProductOption = FulfillmentUpdateProductOption(
        productOptionToken = productOptionToken,
        name = "$label Option",
        hasTesters = true,
        sku = "${label.uppercase()}-SKU",
        gtin = "${label.uppercase()}-GTIN",
        tariffCode = "1234567890",
    )

    private fun buildUpdateRequest(
        madeInCountry: Country?,
        vararg options: FulfillmentUpdateProductOption,
    ): FulfillmentUpdateProductRequest = FulfillmentUpdateProductRequest(
        productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
        name = "Test Product",
        unitMultiplier = 1,
        madeInCountry = madeInCountry,
        options = options.toList(),
    )

    private fun createTesterProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        label: String,
    ): FulfillmentProductResponse {
        return shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                productToken = productToken,
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = optionToken,
                        name = "$label Option",
                        hasTesters = true,
                        sku = "${label.uppercase()}-SKU",
                        gtin = "${label.uppercase()}-GTIN",
                    ),
                ),
            ),
        )
    }

    private fun createTwoTesterProducts(): TwoTesterProductsFixture {
        val brandToken = Token.generate<BRAND>()
        val firstOptionToken = Token.generate<PRODUCT_OPTION>()
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()

        val firstCreateResponse = createTesterProduct(
            brandToken = brandToken,
            productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
            optionToken = firstOptionToken,
            label = "First",
        )
        val secondCreateResponse = createTesterProduct(
            brandToken = brandToken,
            productToken = Token.generate<PRODUCT>(),
            optionToken = secondOptionToken,
            label = "Second",
        )

        val shipbobOptionIds = (firstCreateResponse.options + secondCreateResponse.options)
            .associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (firstCreateResponse.vendorId to shipbobOptionIds)

        return TwoTesterProductsFixture(
            brandToken = brandToken,
            firstOptionToken = firstOptionToken,
            secondOptionToken = secondOptionToken,
        )
    }

    private data class TwoTesterProductsFixture(
        val brandToken: Token<BRAND>,
        val firstOptionToken: Token<PRODUCT_OPTION>,
        val secondOptionToken: Token<PRODUCT_OPTION>,
    )
}
