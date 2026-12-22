package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnv
import com.faire.core.gson.GsonField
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
import com.faire.vendor.shipbob.models.ShipbobCreateProductVariantRequest
import com.faire.vendor.shipbob.models.ShipbobCreateProductVariantRequest.Companion.BOX_PACKAGING_MATERIAL_TYPE_ID
import com.faire.vendor.shipbob.models.ShipbobCreateProductVariantRequest.Companion.NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID
import com.faire.vendor.shipbob.models.ShipbobReturnPreferences.Companion.QUARANTINE_PRIMARY_ACTION_ID
import com.faire.vendor.shipbob.models.ShipbobUpdateProductVariantRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Test Product"
private const val OPTION_NAME = "Test Option"
private const val OPTION_SKU = "TEST-SKU"
private const val OPTION_GTIN = "TEST-GTIN"
private const val OPTION_TARIFF_CODE = "1234567890"
private const val NEW_OPTION_NAME = "New Option"
private const val NEW_OPTION_SKU = "NEW-SKU"
private const val NEW_OPTION_GTIN = "NEW-GTIN"
private const val NEW_OPTION_TARIFF_CODE = "0987654321"
private const val PACKAGING_REQUIREMENT_FIELD_JSON = "\"packaging_requirement_id\""
private const val PACKAGING_MATERIAL_TYPE_FIELD_JSON = "\"packaging_material_type_id\""
private const val PACKAGING_REQUIREMENT_JSON = "\"packaging_requirement_id\":1"
private const val PACKAGING_MATERIAL_TYPE_JSON = "\"packaging_material_type_id\":1"
private const val UNIT_MULTIPLIER = 1L
private const val RETURN_PREFERENCES_FIELD_JSON = "\"return_preferences\""
private const val PRIMARY_ACTION_ID_FIELD_JSON = "primary_action_id"
private const val BACKUP_ACTION_ID_FIELD_JSON = "backup_action_id"

private val CREATE_PRODUCT_REQUEST = FulfillmentCreateProductRequest(
    productToken = Token.generate<PRODUCT>(),
    name = PRODUCT_NAME,
    unitMultiplier = UNIT_MULTIPLIER,
    madeInCountry = null,
    options = listOf(
        FulfillmentCreateProductOption(
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            name = OPTION_NAME,
            hasTesters = false,
            sku = OPTION_SKU,
            gtin = OPTION_GTIN,
            tariffCode = OPTION_TARIFF_CODE,
        ),
    ),
)

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientPackagingTest {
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
    }

    @Test
    fun `createVendorProduct omits customs value when wholesale price is zero`() {
        val product = CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                CREATE_PRODUCT_REQUEST.options.single().copy(
                    wholesalePriceCents = 0L,
                ),
            ),
        )

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate<BRAND>(),
            product = product,
        )

        val customsJson = gson.toJsonTree(shipbobServiceApi.getCreateProductRequests().single().variants.single())
            .asJsonObject
            .getAsJsonObject("customs")

        with(customsJson) {
            assertThat(has("value")).isFalse()
            assertThat(get("hs_tariff_code").asString).isEqualTo(OPTION_TARIFF_CODE)
        }
    }

    @Test
    fun `createVendorProduct omits return preferences`() {
        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = Token.generate<BRAND>(),
            product = CREATE_PRODUCT_REQUEST,
        )

        assertOmitsDefaultReturnPreferences(shipbobServiceApi.getCreateProductRequests().single().variants.single())
    }

    @Test
    fun `createVendorProduct sends packaging defaults on product and tester variants`() {
        val brandToken = Token.generate<BRAND>()
        val product = CREATE_PRODUCT_REQUEST.copy(
            options = listOf(
                CREATE_PRODUCT_REQUEST.options.single().copy(hasTesters = true),
            ),
        )

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = product,
        )

        val productRequest = shipbobServiceApi.getCreateProductRequests().single { it.name == "Each | $PRODUCT_NAME" }
        assertHasDefaultPackaging(productRequest.variants.single())

        val testerRequest = shipbobServiceApi.getCreateProductRequests().single { it.name == "$PRODUCT_NAME - Tester" }
        assertHasDefaultPackaging(testerRequest.variants.single())
    }

    @Test
    fun `updateVendorProduct sends packaging defaults only for newly created variants`() {
        val brandToken = Token.generate<BRAND>()
        val existingProductOptionToken = Token.generate<PRODUCT_OPTION>()
        val newProductOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    CREATE_PRODUCT_REQUEST.options.single().copy(
                        productOptionToken = existingProductOptionToken,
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
                productToken = CREATE_PRODUCT_REQUEST.productToken,
                name = PRODUCT_NAME,
                unitMultiplier = UNIT_MULTIPLIER,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = existingProductOptionToken,
                        name = OPTION_NAME,
                        hasTesters = false,
                        sku = OPTION_SKU,
                        gtin = OPTION_GTIN,
                        tariffCode = OPTION_TARIFF_CODE,
                    ),
                    FulfillmentUpdateProductOption(
                        productOptionToken = newProductOptionToken,
                        name = NEW_OPTION_NAME,
                        hasTesters = true,
                        sku = NEW_OPTION_SKU,
                        gtin = NEW_OPTION_GTIN,
                        tariffCode = NEW_OPTION_TARIFF_CODE,
                    ),
                ),
            ),
        )

        val updateVariants = shipbobServiceApi.getLastUpdateProductRequest()!!.variants
        val existingVariant = updateVariants.single { it.sku == existingProductOptionToken.id }
        assertOmitsDefaultPackaging(existingVariant)
        assertThat(gson.toJson(existingVariant)).doesNotContain(PACKAGING_REQUIREMENT_FIELD_JSON, PACKAGING_MATERIAL_TYPE_FIELD_JSON)

        val newVariant = updateVariants.single { it.sku == newProductOptionToken.id }
        assertHasDefaultPackaging(newVariant)
        assertThat(gson.toJson(shipbobServiceApi.getLastUpdateProductRequest()!!))
            .contains(PACKAGING_REQUIREMENT_JSON, PACKAGING_MATERIAL_TYPE_JSON)

        val testerRequest = shipbobServiceApi.getCreateProductRequests().single { it.name == "$PRODUCT_NAME - Tester" }
        assertHasDefaultPackaging(testerRequest.variants.single())
        assertOmitsDefaultReturnPreferences(testerRequest.variants.single())
    }

    private fun assertHasDefaultPackaging(variant: ShipbobUpdateProductVariantRequest) {
        with(variant) {
            assertThat(packagingRequirementId).isEqualTo(NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID)
            assertThat(packagingMaterialTypeId).isEqualTo(BOX_PACKAGING_MATERIAL_TYPE_ID)
        }
    }

    @Test
    fun `updateVendorProduct retries with quarantine return preferences when lot variant rejects restock`() {
        val brandToken = Token.generate<BRAND>()
        val existingProductOptionToken = Token.generate<PRODUCT_OPTION>()
        shipbobServiceApi.enableLotVariantQuarantineReturnPreferencesValidation()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    CREATE_PRODUCT_REQUEST.options.single().copy(
                        productOptionToken = existingProductOptionToken,
                    ),
                ),
            ),
        )

        val shipbobVariantId = createResponse.options.single().id
        shipbobServiceApi.registerLotVariant(shipbobVariantId)

        val shipbobProductId = createResponse.vendorId
        val shipbobOptionIds = createResponse.options.associate { it.productOptionToken to it.id.toString() }
        every { transactor.callReplicaReadOnly<Any>(any()) } returns (shipbobProductId to shipbobOptionIds)

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = CREATE_PRODUCT_REQUEST.productToken,
                name = PRODUCT_NAME,
                unitMultiplier = UNIT_MULTIPLIER,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = existingProductOptionToken,
                        name = OPTION_NAME,
                        hasTesters = false,
                        sku = OPTION_SKU,
                        gtin = OPTION_GTIN,
                        tariffCode = OPTION_TARIFF_CODE,
                    ),
                ),
            ),
        )

        // Two PATCHes are sent: the initial attempt (rejected with the lot-product restock 422) and the
        // quarantine retry. Asserting both pins the retry-after-422 path rather than just the final state.
        val updateRequests = shipbobServiceApi.getUpdateProductRequests()
        assertThat(updateRequests).hasSize(2)
        val initialVariant = updateRequests.first().variants.single()
        assertOmitsDefaultReturnPreferences(initialVariant)
        assertThat(gson.toJson(initialVariant)).doesNotContain(RETURN_PREFERENCES_FIELD_JSON)

        assertClearsBackupActionId(updateRequests.last().variants.single())
    }

    @Test
    fun `updateVendorProduct omits return preferences for existing and new variants`() {
        val brandToken = Token.generate<BRAND>()
        val existingProductOptionToken = Token.generate<PRODUCT_OPTION>()
        val newProductOptionToken = Token.generate<PRODUCT_OPTION>()

        val createResponse = shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    CREATE_PRODUCT_REQUEST.options.single().copy(
                        productOptionToken = existingProductOptionToken,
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
                productToken = CREATE_PRODUCT_REQUEST.productToken,
                name = PRODUCT_NAME,
                unitMultiplier = UNIT_MULTIPLIER,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = existingProductOptionToken,
                        name = OPTION_NAME,
                        hasTesters = false,
                        sku = OPTION_SKU,
                        gtin = OPTION_GTIN,
                        tariffCode = OPTION_TARIFF_CODE,
                    ),
                    FulfillmentUpdateProductOption(
                        productOptionToken = newProductOptionToken,
                        name = NEW_OPTION_NAME,
                        hasTesters = false,
                        sku = NEW_OPTION_SKU,
                        gtin = NEW_OPTION_GTIN,
                        tariffCode = NEW_OPTION_TARIFF_CODE,
                    ),
                ),
            ),
        )

        val updateVariants = shipbobServiceApi.getLastUpdateProductRequest()!!.variants
        val existingVariant = updateVariants.single { it.sku == existingProductOptionToken.id }
        assertOmitsDefaultReturnPreferences(existingVariant)
        assertThat(gson.toJson(existingVariant)).doesNotContain(RETURN_PREFERENCES_FIELD_JSON)

        val newVariant = updateVariants.single { it.sku == newProductOptionToken.id }
        assertOmitsDefaultReturnPreferences(newVariant)
        assertThat(gson.toJson(newVariant)).doesNotContain(RETURN_PREFERENCES_FIELD_JSON)
    }

    private fun assertHasDefaultPackaging(variant: ShipbobCreateProductVariantRequest) {
        with(variant) {
            assertThat(packagingRequirementId).isEqualTo(NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID)
            assertThat(packagingMaterialTypeId).isEqualTo(BOX_PACKAGING_MATERIAL_TYPE_ID)
        }
    }

    private fun assertOmitsDefaultPackaging(variant: ShipbobUpdateProductVariantRequest) {
        with(variant) {
            assertThat(packagingRequirementId).isNull()
            assertThat(packagingMaterialTypeId).isNull()
        }
    }

    private fun assertClearsBackupActionId(variant: ShipbobUpdateProductVariantRequest) {
        with(variant.returnPreferences!!) {
            assertThat(primaryActionId).isEqualTo(QUARANTINE_PRIMARY_ACTION_ID)
            assertThat(backupActionId).isEqualTo(GsonField.Null)
            assertThat(instructions).isNull()
            assertThat(returnToSenderBackupActionId).isNull()
            assertThat(returnToSenderPrimaryActionId).isNull()
        }

        val returnPreferencesJson = gson.toJsonTree(variant).asJsonObject.getAsJsonObject(RETURN_PREFERENCES_FIELD_JSON.trim('"'))
        assertThat(returnPreferencesJson.keySet()).containsExactlyInAnyOrder(PRIMARY_ACTION_ID_FIELD_JSON, BACKUP_ACTION_ID_FIELD_JSON)
        assertThat(returnPreferencesJson.get(PRIMARY_ACTION_ID_FIELD_JSON).asInt).isEqualTo(QUARANTINE_PRIMARY_ACTION_ID)
        assertThat(returnPreferencesJson.get(BACKUP_ACTION_ID_FIELD_JSON).isJsonNull).isTrue()
    }

    private fun assertOmitsDefaultReturnPreferences(variant: ShipbobCreateProductVariantRequest) {
        assertThat(variant.returnPreferences).isNull()
    }

    private fun assertOmitsDefaultReturnPreferences(variant: ShipbobUpdateProductVariantRequest) {
        assertThat(variant.returnPreferences).isNull()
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
