package com.faire.shipping.fulfillment.service.shipbob

import com.faire.address.Country
import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.KSessionCall
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.service.FulfillmentCreatePrepackOption
import com.faire.shipping.fulfillment.service.FulfillmentCreatePrepackProductRequest
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGson
import com.faire.vendor.shipbob.models.ShipbobChannel
import com.faire.vendor.shipbob.models.ShipbobCreateProductVariantRequest.Companion.BOX_PACKAGING_MATERIAL_TYPE_ID
import com.faire.vendor.shipbob.models.ShipbobCreateProductVariantRequest.Companion.NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Gingham Lounge Shorts"
private const val PRODUCT_DESCRIPTION = "Cotton gingham lounge shorts"
private const val COLOR_RED = "Red"
private const val SHARED_SKU = "GLS-RED"

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientPrepackTest {
    private val transactor = mockk<Transactor>(relaxed = true)
    private val writeSession = mockk<WriteSession>(relaxed = true)
    private val savedVendorMatches = mutableListOf<DbFulfillmentProductVendorMatches>()
    private val dbFulfillmentProductVendorMatchesFactory = DbFulfillmentProductVendorMatches.Factory()
    private val shipbobServiceApi = FakeShipbobServiceApi()
    private val fulfillmentAuthenticationService = mockk<FulfillmentAuthenticationService>()
    private val orderRequestConverter = ShipbobOrderRequestConverter()
    private val shipbobCustomsDescriptionAiSummarizer = mockk<ShipbobCustomsDescriptionAiSummarizer>(relaxed = true)
    private val secretConfigVars = mockk<SecretConfigVars>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val gson = ShipbobGson.create()
    private val env = FakeEnv()
    private val clock = TestClock()

    private lateinit var shipbobFulfillmentVendorClient: ShipbobFulfillmentVendorClient

    @BeforeEach
    fun setup() {
        savedVendorMatches.clear()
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
        every { transactor.callPrimary(any(), any<KSessionCall<Any?>>()) } answers {
            secondArg<KSessionCall<Any?>>().invoke(writeSession)
        }
        every {
            writeSession.getByToken(DbFulfillmentProductVendorMatches::class, any<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>())
        } returns null
        every { writeSession.save(any<DbFulfillmentProductVendorMatches>()) } answers {
            val saved = firstArg<DbFulfillmentProductVendorMatches>()
            savedVendorMatches.add(saved)
            saved
        }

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
    fun `createVendorPrepackProduct creates single-variant ShipBob product with pack SKU and saves vendor match`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val vendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val optionS = Token.generate<PRODUCT_OPTION>()
        val optionM = Token.generate<PRODUCT_OPTION>()
        val optionL = Token.generate<PRODUCT_OPTION>()
        val request = FulfillmentCreatePrepackProductRequest(
            vendorMatchToken = vendorMatchToken,
            productToken = productToken,
            productName = PRODUCT_NAME,
            description = PRODUCT_DESCRIPTION,
            madeInCountry = Country.USA,
            sharedVariationLabel = COLOR_RED,
            sharedSku = SHARED_SKU,
            options = listOf(
                FulfillmentCreatePrepackOption(
                    productOptionToken = optionS,
                    quantityInRecipe = 2L,
                    sizeLabel = "S",
                    tariffCode = null,
                    wholesalePriceCents = 1000L,
                ),
                FulfillmentCreatePrepackOption(
                    productOptionToken = optionM,
                    quantityInRecipe = 2L,
                    sizeLabel = "M",
                    tariffCode = "6104.62.20",
                    wholesalePriceCents = 1000L,
                ),
                FulfillmentCreatePrepackOption(
                    productOptionToken = optionL,
                    quantityInRecipe = 2L,
                    sizeLabel = "L",
                    tariffCode = "6104.63.20",
                    wholesalePriceCents = 1250L,
                ),
            ),
        )

        val response = shipbobFulfillmentVendorClient.createVendorPrepackProduct(
            brandToken = brandToken,
            prepack = request,
        )

        val expectedName = "Prepack Gingham Lounge Shorts Red GLS-RED 2-2-2; S-L ${productToken.id}"
        val expectedSku = "pack-${vendorMatchToken.id}"
        val createdProduct = shipbobServiceApi.getLastCreatedProduct()
        val createdVariant = createdProduct.variants.single()
        val createdRequest = shipbobServiceApi.getCreateProductRequests().single()
        val createdRequestVariant = createdRequest.variants.single()

        with(createdRequest) {
            assertThat(name).isEqualTo(expectedName)
            assertThat(variants).hasSize(1)
        }
        with(createdRequestVariant) {
            assertThat(name).isEqualTo(expectedName)
            assertThat(sku).isEqualTo(expectedSku)
            assertThat(barcodes).isEmpty()
            assertThat(gtin).isNull()
            assertThat(fulfillmentSettings).isNull()
            assertThat(packagingRequirementId).isEqualTo(NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID)
            assertThat(packagingMaterialTypeId).isEqualTo(BOX_PACKAGING_MATERIAL_TYPE_ID)
        }
        with(createdRequestVariant.customs!!) {
            assertThat(countryCodeOfOrigin).isEqualTo("US")
            assertThat(description).isEqualTo(PRODUCT_DESCRIPTION)
            assertThat(hsTariffCode).isEqualTo("6104.62.20")
            assertThat(value).isEqualTo(65L)
        }
        with(response) {
            assertThat(this.vendorMatchToken).isEqualTo(vendorMatchToken)
            assertThat(vendorProductId).isEqualTo(createdProduct.id.toString())
            assertThat(vendorInventoryId).isEqualTo(createdVariant.inventory.inventoryId.toString())
            assertThat(name).isEqualTo(expectedName)
            assertThat(sku).isEqualTo(expectedSku)
        }

        val savedMatch = savedVendorMatches.single()
        with(savedMatch) {
            assertThat(token).isEqualTo(vendorMatchToken)
            assertThat(productOptionToken).isNull()
            assertThat(prepackRecipe).isEqualTo(
                PrepackRecipe(mapOf(optionS to 2L, optionM to 2L, optionL to 2L)),
            )
            assertThat(vendorProductId).isEqualTo(createdProduct.id.toString())
            assertThat(vendorInventoryId).isEqualTo(createdVariant.inventory.inventoryId.toString())
        }
    }
}
