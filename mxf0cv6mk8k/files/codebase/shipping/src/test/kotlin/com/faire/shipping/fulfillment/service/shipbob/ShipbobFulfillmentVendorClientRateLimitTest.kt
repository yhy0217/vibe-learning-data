package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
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
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RATE_LIMIT_CREATE_PRODUCT_REQUEST = FulfillmentCreateProductRequest(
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

private const val RATE_LIMITED_BODY =
    """{"statusCode":429,"message":"Rate limit is exceeded. Try again in 25 seconds."}"""

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientRateLimitTest {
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
            shipbobCustomsDescriptionAiSummarizer.toShipbobCustomsDescription(any(), any(), any(), any())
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
    }

    @Test
    fun `createVendorProduct throws RateLimited on ShipBob 429 response`() {
        shipbobServiceApi.setNextCreateProductFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.createVendorProduct(
                brandToken = Token.generate(),
                product = RATE_LIMIT_CREATE_PRODUCT_REQUEST,
            )
        }.isInstanceOf(FulfillmentVendorClientException.RateLimited::class.java)
    }

    @Test
    fun `updateVendorProduct throws RateLimited on ShipBob 429 response`() {
        val (brandToken, updateRequest) = setUpExistingProductForUpdate()
        shipbobServiceApi.setNextUpdateProductFailure(statusCode = 429, message = RATE_LIMITED_BODY)

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.updateVendorProduct(brandToken = brandToken, product = updateRequest)
        }.isInstanceOf(FulfillmentVendorClientException.RateLimited::class.java)
    }

    @Test
    fun `updateVendorProduct throws a non-RateLimited error on ShipBob 422 response`() {
        val (brandToken, updateRequest) = setUpExistingProductForUpdate()
        shipbobServiceApi.setNextUpdateProductFailure(
            statusCode = 422,
            message = """
                {
                  "title": "The given request could not be processed due to the following validation errors",
                  "status": 422,
                  "error": "ValidationException",
                  "message": "The given request could not be processed due to validation errors.",
                  "failed_validations": [
                    { "property_name": "variants.sku", "error_message": "sku is invalid" }
                  ]
                }
            """.trimIndent(),
        )

        assertThatThrownBy {
            shipbobFulfillmentVendorClient.updateVendorProduct(brandToken = brandToken, product = updateRequest)
        }.isNotInstanceOf(FulfillmentVendorClientException.RateLimited::class.java)
    }

    private fun setUpExistingProductForUpdate(): Pair<Token<BRAND>, FulfillmentUpdateProductRequest> {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = RATE_LIMIT_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    RATE_LIMIT_CREATE_PRODUCT_REQUEST.options.first().copy(productOptionToken = productOptionToken),
                ),
            ),
        )

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        val updateRequest = FulfillmentUpdateProductRequest(
            productToken = RATE_LIMIT_CREATE_PRODUCT_REQUEST.productToken,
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
                ),
            ),
        )

        return brandToken to updateRequest
    }
}
