package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCustomization
import com.faire.catalogs.products.updateProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Brand
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductCustomizationEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer: FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand
    private lateinit var product: ProductEvent

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()

        product = serviceEventFixture.createProduct(brand.token!!.toToken())
    }

    @Test
    fun `upserting product customization works correctly`() {
        var minOrderQuantity = InventoryQuantity.Quantity(8)
        var instructions = "he yo"
        var retailerInputMaxChars = 12L
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val additionalChargeAmounts = listOf(
            ProductCustomizationAdditionalCharge(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                additionalCharge = moneyOf(10_00L, CurrencyUnit.USD),
            ),
            ProductCustomizationAdditionalCharge(
                geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                additionalCharge = moneyOf(10_00L, CurrencyUnit.EUR),
            ),
        ).mapToSet { amount ->
            ProductCustomizationEvent.AdditionalChargeAmount(
                country = amount.geoConstraint!!.country?.let { Country.fromIsoCode(it) },
                countryGroup = amount.geoConstraint!!.countryGroup?.toProductPriceCountryGroup(),
                chargeAmount = amount.additionalCharge!!,
                deleted = false,
            )
        }

        serviceEventFixture.createProductCustomization(
            token = productCustomizationToken,
            productToken = product.token,
            brandToken = product.brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = true,
            minOrderQuantity = minOrderQuantity,
            instructions = instructions,
            retailerInputMaxChars = retailerInputMaxChars,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = additionalChargeAmounts.toList(),
        )

        val productToken = product.token

        assertProductCustomization(
            productCustomizationToken = productCustomizationToken,
            productToken = productToken,
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = true,
            minOrderQuantity = minOrderQuantity,
            instructions = instructions,
            retailerInputMaxChars = retailerInputMaxChars,
            active = true,
            additionalChargeAmounts = additionalChargeAmounts,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbProductCustomization = dbProduct.getActiveCustomizations().single()
            assertThat(dbProductCustomization.token).isEqualTo(productCustomizationToken)
        }

        minOrderQuantity = InventoryQuantity.Quantity(23)
        instructions = "he yo he yo"
        retailerInputMaxChars = 112L
        val newAdditionalChargeAmounts = listOf(
            ProductCustomizationAdditionalCharge(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                additionalCharge = moneyOf(20_00L, CurrencyUnit.USD),
            ),
            ProductCustomizationAdditionalCharge(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.CAN),
                additionalCharge = moneyOf(20_00L, CurrencyUnit.CAD),
            ),
            ProductCustomizationAdditionalCharge(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.FRA),
                additionalCharge = moneyOf(30_00L, CurrencyUnit.EUR),
            ),
        )
            .map { amount ->
                ProductCustomizationEvent.AdditionalChargeAmount(
                    country = amount.geoConstraint!!.country?.let { Country.fromIsoCode(it) },
                    countryGroup = amount.geoConstraint!!.countryGroup?.toProductPriceCountryGroup(),
                    chargeAmount = amount.additionalCharge!!,
                    deleted = false,
                )
            }

        serviceEventFixture.updateProductCustomization(productCustomizationToken) { event ->
            event.copy(
                required = false,
                minOrderQuantity = minOrderQuantity,
                instructions = instructions,
                retailerInputMaxChars = retailerInputMaxChars,
                active = false,
                additionalChargeAmount = newAdditionalChargeAmounts,
            )
        }

        assertProductCustomization(
            productCustomizationToken = productCustomizationToken,
            productToken = productToken,
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = false,
            minOrderQuantity = minOrderQuantity,
            instructions = instructions,
            retailerInputMaxChars = retailerInputMaxChars,
            active = false,
            additionalChargeAmounts = newAdditionalChargeAmounts.toSet(),
        )
    }

    @Test
    fun `syncing is successful if the product is not synced yet`() {
        val minOrderQuantity = InventoryQuantity.Quantity(8)
        val instructions = "he yo"
        val retailerInputMaxChars = 12L

        val productToken = Token.generate<PRODUCT>()

        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductEventPayload(
            brand.token!!.toToken(),
            productToken,
        )

        val customization = serviceEventFixture.createProductCustomization(
            productToken = productToken,
            brandToken = brand.token!!.toToken(),
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = true,
            minOrderQuantity = minOrderQuantity,
            instructions = instructions,
            retailerInputMaxChars = retailerInputMaxChars,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = listOf(),
        )

        assertProductCustomization(
            productCustomizationToken = customization.token,
            productToken = productToken,
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = true,
            minOrderQuantity = minOrderQuantity,
            instructions = instructions,
            retailerInputMaxChars = retailerInputMaxChars,
            active = true,
            additionalChargeAmounts = setOf(),
        )
    }

    @Test
    fun `instructionsLocalizableStringId is persisted on create and update`() {
        val instructionsLocalizableStringId = LocalizableStringIdentifier.generate()
        val productCustomizationToken = serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = product.brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity(1),
            instructions = "custom text",
            retailerInputMaxChars = 50,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = listOf(),
            instructionsLocalizableStringId = instructionsLocalizableStringId,
        ).token

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            assertThat(dbProductCustomization.instructionsLocalizableStringId)
                .isEqualTo(instructionsLocalizableStringId)
        }

        val updatedInstructionsLocalizableStringId = LocalizableStringIdentifier.generate()
        serviceEventFixture.updateProductCustomization(productCustomizationToken) { event ->
            event.copy(instructionsLocalizableStringId = updatedInstructionsLocalizableStringId)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            assertThat(dbProductCustomization.instructionsLocalizableStringId)
                .isEqualTo(updatedInstructionsLocalizableStringId)
        }
    }

    @Test
    fun `should sync the localized data`() {
        val localizedData = listOf(
            ProductCustomizationEvent.LocalizedData(LocaleKey.ENGLISH, Translation("hello", Translation.State.PENDING)),
            ProductCustomizationEvent.LocalizedData(
                LocaleKey.FRENCH,
                Translation("Bonjour", Translation.State.TRANSLATED),
            ),
        )
        val productCustomizationToken = serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brand.token!!.toToken(),
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity(5),
            instructions = "yo",
            retailerInputMaxChars = 50,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = localizedData,
        ).token

        transactor.callReplicaReadOnly { session ->
            val translations = ProductCustomizationQueries.findByToken(session, productCustomizationToken).localizedData
            assertThat(
                translations.map { translation ->
                    translation.localeKey to translation.instructionsTranslation.toTranslation()
                },
            ).containsExactlyInAnyOrderElementsOf(
                listOf(
                    LocaleKey.ENGLISH to Translation("hello", Translation.State.PENDING),
                    LocaleKey.FRENCH to Translation("Bonjour", Translation.State.TRANSLATED),
                ),
            )
        }

        val newLocalizedData = listOf(
            ProductCustomizationEvent.LocalizedData(
                LocaleKey.ENGLISH,
                Translation("hello2", Translation.State.TRANSLATED),
            ),
            ProductCustomizationEvent.LocalizedData(LocaleKey.GERMAN, Translation("Hallo", Translation.State.PENDING)),
        )
        serviceEventFixture.updateProductCustomization(productCustomizationToken) { event ->
            event.copy(localizedData = newLocalizedData)
        }
        transactor.callReplicaReadOnly { session ->
            val translations = ProductCustomizationQueries.findByToken(session, productCustomizationToken).localizedData
            assertThat(
                translations.map { translation ->
                    translation.localeKey to translation.instructionsTranslation.toTranslation()
                },
            ).containsExactlyInAnyOrderElementsOf(
                listOf(
                    LocaleKey.ENGLISH to Translation("hello2", Translation.State.TRANSLATED),
                    LocaleKey.GERMAN to Translation("Hallo", Translation.State.PENDING),
                    // This is a BE specific behaviour upon translation updates.
                    LocaleKey.FRENCH to Translation("Bonjour", Translation.State.DIRTY, source = TranslationSource.AMAZON),
                ),
            )
        }
    }

    private fun assertProductCustomization(
        productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
        productToken: Token<PRODUCT>,
        type: ProductCustomizationTypeEnum.CustomizationType,
        required: Boolean,
        minOrderQuantity: InventoryQuantity.Quantity,
        instructions: String,
        retailerInputMaxChars: Long,
        active: Boolean,
        additionalChargeAmounts: Set<ProductCustomizationEvent.AdditionalChargeAmount>,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            with(dbProductCustomization) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.type).isEqualTo(type)
                assertThat(this.required).isEqualTo(required)
                assertThat(this.minOrderQuantity).isEqualTo(minOrderQuantity)
                assertThat(this.instructions).isEqualTo(instructions)
                assertThat(this.retailerInputMaxChars).isEqualTo(retailerInputMaxChars)
                assertThat(this.active).isEqualTo(active)
            }

            assertAdditionalChargeAmounts(session, dbProductCustomization, additionalChargeAmounts)
        }
    }

    private fun assertAdditionalChargeAmounts(
        session: ReadSession,
        dbProductCustomization: DbBackendProductCustomization,
        additionalChargeAmounts: Set<ProductCustomizationEvent.AdditionalChargeAmount>,
    ) {
        val existingAdditionalChargeAmounts = dbProductCustomization.allAdditionalChargeAmounts
            .map { chargeAmount ->
                ProductCustomizationEvent.AdditionalChargeAmount(
                    country = chargeAmount.country,
                    countryGroup = chargeAmount.countryGroup,
                    chargeAmount = chargeAmount.chargeAmount,
                    deleted = chargeAmount.deleted,
                )
            }
        assertThat(existingAdditionalChargeAmounts).containsExactlyInAnyOrderElementsOf(additionalChargeAmounts)
    }
}
