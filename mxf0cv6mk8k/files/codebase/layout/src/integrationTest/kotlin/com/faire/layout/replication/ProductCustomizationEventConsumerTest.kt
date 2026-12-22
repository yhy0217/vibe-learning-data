package com.faire.layout.replication

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProductCustomization
import com.faire.catalogs.products.updateProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductCustomization
import com.faire.layout.persistence.DbProductCustomizationTable
import com.faire.layout.persistence.DbProductTable
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductPriceCountryGroup
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.geo.GeoConstraint
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ACCEPTED_FILE_TYPE_PNG = "png"
private const val ACCEPTED_FILE_TYPE_JPG = "jpg"
private const val ACCEPTED_FILE_TYPE_PDF = "pdf"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@DisableInjectorCache
internal class ProductCustomizationEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
        brandToken = brand.token
        product = testSetupHelper.createProductForBrand(brandToken = brandToken)
    }

    @Test
    fun `syncing product customizations works`() {
        val customization = testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = CustomizationType.TEXT,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity.get(5L),
            instructions = "Add your engraving",
            retailerInputMaxChars = 50L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(
                ProductCustomizationEvent.AdditionalChargeAmount(
                    country = Country.USA,
                    countryGroup = null,
                    chargeAmount = FaireMoney(amountCents = 500L, currency = "USD"),
                    deleted = false,
                ),
                ProductCustomizationEvent.AdditionalChargeAmount(
                    country = null,
                    countryGroup = ProductPriceCountryGroup.EUROPEAN_UNION,
                    chargeAmount = FaireMoney(amountCents = 700L, currency = "EUR"),
                    deleted = false,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            val wired = dbProduct.customizations.map { wireAdapter.toWire(it) }
            assertThat(wired).hasSize(1)
            with(wired.single()) {
                assertThat(token).isEqualTo(customization.token.id)
                assertThat(type).isEqualTo(CustomizationType.TEXT)
                assertThat(required).isTrue()
                assertThat(minOrderQuantity).isEqualTo(5L)
                assertThat(active).isTrue()
                assertThat(instructions).isEqualTo("Add your engraving")
                assertThat(retailerInputMaxChars).isEqualTo(50L)
                assertThat(brandToken).isEqualTo(this@ProductCustomizationEventConsumerTest.brandToken.id)
                assertThat(additionalCharges).containsExactlyInAnyOrder(
                    ProductCustomizationAdditionalCharge(
                        geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                        additionalCharge = FaireMoney(amountCents = 500L, currency = "USD"),
                    ),
                    ProductCustomizationAdditionalCharge(
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                        additionalCharge = FaireMoney(amountCents = 700L, currency = "EUR"),
                    ),
                )
            }
        }
    }

    @Test
    fun `reconciles additional charges on update`() {
        val customization = testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = CustomizationType.TEXT,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity.Zero,
            instructions = "",
            retailerInputMaxChars = 0L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(
                ProductCustomizationEvent.AdditionalChargeAmount(
                    country = Country.USA,
                    countryGroup = null,
                    chargeAmount = FaireMoney(amountCents = 500L, currency = "USD"),
                    deleted = false,
                ),
                ProductCustomizationEvent.AdditionalChargeAmount(
                    country = null,
                    countryGroup = ProductPriceCountryGroup.EUROPEAN_UNION,
                    chargeAmount = FaireMoney(amountCents = 700L, currency = "EUR"),
                    deleted = false,
                ),
            ),
        )

        testSetupHelper.serviceEventFixture.updateProductCustomization(customization.token) { event ->
            event.copy(
                version = event.version + 1,
                additionalChargeAmount = listOf(
                    ProductCustomizationEvent.AdditionalChargeAmount(
                        country = Country.USA,
                        countryGroup = null,
                        chargeAmount = FaireMoney(amountCents = 550L, currency = "USD"),
                        deleted = false,
                    ),
                    ProductCustomizationEvent.AdditionalChargeAmount(
                        country = null,
                        countryGroup = ProductPriceCountryGroup.EUROPEAN_UNION,
                        chargeAmount = FaireMoney(amountCents = 700L, currency = "EUR"),
                        deleted = true,
                    ),
                    ProductCustomizationEvent.AdditionalChargeAmount(
                        country = Country.GBR,
                        countryGroup = null,
                        chargeAmount = FaireMoney(amountCents = 400L, currency = "GBP"),
                        deleted = false,
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.customizations.single().additionalChargeAmounts.map { wireAdapter.toWire(it) })
                .containsExactlyInAnyOrder(
                    ProductCustomizationAdditionalCharge(
                        geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                        additionalCharge = FaireMoney(amountCents = 550L, currency = "USD"),
                    ),
                    ProductCustomizationAdditionalCharge(
                        geoConstraint = GeoConstraint(country = Country.GBR.iso3166alpha3),
                        additionalCharge = FaireMoney(amountCents = 400L, currency = "GBP"),
                    ),
                )
        }
    }

    @Test
    fun `persists instructions localizable string id on create and update`() {
        val instructionsLocalizableStringId = LocalizableStringIdentifier.generate()
        val customization = testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = CustomizationType.TEXT,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity.get(5L),
            instructions = "Add your engraving",
            instructionsLocalizableStringId = instructionsLocalizableStringId,
            retailerInputMaxChars = 50L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbCustomization = session.createYawnCriteria(DbProductCustomizationTable) { customizations ->
                addEq(customizations.token, customization.token)
            }.uniqueResult()!!
            assertThat(dbCustomization.instructionsLocalizableStringId).isEqualTo(instructionsLocalizableStringId)
        }

        val updatedInstructionsLocalizableStringId = LocalizableStringIdentifier.generate()
        testSetupHelper.serviceEventFixture.updateProductCustomization(customization.token) { event ->
            event.copy(
                version = event.version + 1,
                instructionsLocalizableStringId = updatedInstructionsLocalizableStringId,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbCustomization = session.createYawnCriteria(DbProductCustomizationTable) { customizations ->
                addEq(customizations.token, customization.token)
            }.uniqueResult()!!
            assertThat(dbCustomization.instructionsLocalizableStringId).isEqualTo(updatedInstructionsLocalizableStringId)
        }
    }

    @Test
    fun `updates instructions localizable string id on republish at an unchanged version`() {
        val customization = testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = CustomizationType.TEXT,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity.get(5L),
            instructions = "Add your engraving",
            retailerInputMaxChars = 50L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
        )

        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductCustomizationTable) { customizations ->
                addEq(customizations.token, customization.token)
            }.uniqueResult()!!.sourceVersion
        }

        val instructionsLocalizableStringId = LocalizableStringIdentifier.generate()
        // updateProductCustomization() bumps the event version before calling the modifier, so we reset
        // it back to the stored sourceVersion here to actually publish a republish-shaped event.
        testSetupHelper.serviceEventFixture.updateProductCustomization(customization.token) { event ->
            event.copy(
                version = originalSourceVersion,
                instructionsLocalizableStringId = instructionsLocalizableStringId,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbCustomization = session.createYawnCriteria(DbProductCustomizationTable) { customizations ->
                addEq(customizations.token, customization.token)
            }.uniqueResult()!!
            assertThat(dbCustomization.sourceVersion).isEqualTo(originalSourceVersion)
            assertThat(dbCustomization.instructionsLocalizableStringId).isEqualTo(instructionsLocalizableStringId)
        }
    }

    @Test
    fun `persists and wires the field name and its localizable string id`() {
        val fieldNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val customization = createTextCustomization(
            fieldName = "Engraving text",
            fieldNameLocalizableStringId = fieldNameLocalizableStringId,
        )

        transactor.callReplicaReadOnly { session ->
            val dbCustomization = findCustomization(session, customization)
            assertThat(dbCustomization.fieldName).isEqualTo("Engraving text")
            assertThat(dbCustomization.fieldNameLocalizableStringId).isEqualTo(fieldNameLocalizableStringId)
            assertThat(wireAdapter.toWire(dbCustomization).fieldName).isEqualTo("Engraving text")
        }
    }

    @Test
    fun `fills the field name on republish at an unchanged version`() {
        val customization = createTextCustomization(fieldName = null, fieldNameLocalizableStringId = null)
        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            findCustomization(session, customization).sourceVersion
        }

        val fieldNameLocalizableStringId = LocalizableStringIdentifier.generate()
        testSetupHelper.serviceEventFixture.updateProductCustomization(customization.token) { event ->
            event.copy(
                version = originalSourceVersion,
                fieldName = "Engraving text",
                fieldNameLocalizableStringId = fieldNameLocalizableStringId,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbCustomization = findCustomization(session, customization)
            assertThat(dbCustomization.fieldName).isEqualTo("Engraving text")
            assertThat(dbCustomization.fieldNameLocalizableStringId).isEqualTo(fieldNameLocalizableStringId)
        }
    }

    @Test
    fun `keeps the field name when an update omits it`() {
        val fieldNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val customization = createTextCustomization(
            fieldName = "Engraving text",
            fieldNameLocalizableStringId = fieldNameLocalizableStringId,
        )

        testSetupHelper.serviceEventFixture.updateProductCustomization(customization.token) { event ->
            event.copy(version = event.version + 1, fieldName = null, fieldNameLocalizableStringId = null)
        }

        transactor.callReplicaReadOnly { session ->
            val dbCustomization = findCustomization(session, customization)
            assertThat(dbCustomization.fieldName).isEqualTo("Engraving text")
            assertThat(dbCustomization.fieldNameLocalizableStringId).isEqualTo(fieldNameLocalizableStringId)
        }
    }

    @Test
    fun `persists active allowed values in order with localizable string ids`() {
        val blueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val redToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val localizedRedId = LocalizableStringIdentifier.generate()
        val customization = createCustomization(
            type = CustomizationType.LIST,
            allowedValues = listOf(
                ProductCustomizationEvent.AllowedValue(
                    token = redToken,
                    value = "Red",
                    orderIndex = 1,
                    active = true,
                    valueLocalizableStringId = localizedRedId,
                ),
                ProductCustomizationEvent.AllowedValue(
                    token = Token.generate(),
                    value = "Green",
                    orderIndex = 0,
                    active = false,
                ),
                ProductCustomizationEvent.AllowedValue(
                    token = blueToken,
                    value = "Blue",
                    orderIndex = 0,
                    active = true,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbCustomization = findCustomization(session, customization)
            assertThat(wireAdapter.toWire(dbCustomization).allowedValues).containsExactly(
                ProductCustomizationAllowedValue(token = blueToken.id, value_ = "Blue"),
                ProductCustomizationAllowedValue(token = redToken.id, value_ = "Red"),
            )
            val redValue = dbCustomization.allowedValues!!.values.single { it.token == redToken.id }
            assertThat(redValue.valueLocalizableStringId).isEqualTo(localizedRedId)
        }
    }

    @Test
    fun `persists accepted file types and keeps them when an update omits them`() {
        val customization = createCustomization(
            type = CustomizationType.IMAGE,
            acceptedFileTypes = listOf(ACCEPTED_FILE_TYPE_PNG, ACCEPTED_FILE_TYPE_JPG, ACCEPTED_FILE_TYPE_PDF),
        )

        testSetupHelper.serviceEventFixture.updateProductCustomization(customization.token) { event ->
            event.copy(version = event.version + 1, acceptedFileTypes = null)
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(wireAdapter.toWire(findCustomization(session, customization)).acceptedFileTypes)
                .containsExactly(ACCEPTED_FILE_TYPE_PNG, ACCEPTED_FILE_TYPE_JPG, ACCEPTED_FILE_TYPE_PDF)
        }
    }

    @Test
    fun `keeps allowed values when an update omits them`() {
        val redToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val customization = createCustomization(
            type = CustomizationType.LIST,
            allowedValues = listOf(
                ProductCustomizationEvent.AllowedValue(token = redToken, value = "Red", orderIndex = 0, active = true),
            ),
        )

        testSetupHelper.serviceEventFixture.updateProductCustomization(customization.token) { event ->
            event.copy(version = event.version + 1, allowedValues = null)
        }

        transactor.callReplicaReadOnly { session ->
            val dbCustomization = findCustomization(session, customization)
            assertThat(dbCustomization.allowedValues!!.values.single().token).isEqualTo(redToken.id)
        }
    }

    @Test
    fun `includes inactive customizations`() {
        testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = CustomizationType.IMAGE,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity.Zero,
            instructions = "",
            retailerInputMaxChars = 0L,
            active = false,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            val wired = dbProduct.customizations.map { wireAdapter.toWire(it) }
            assertThat(wired).hasSize(1)
            assertThat(wired.single().active).isFalse()
        }
    }

    private fun createTextCustomization(
        fieldName: String?,
        fieldNameLocalizableStringId: LocalizableStringIdentifier?,
    ): ProductCustomizationEvent {
        return testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = CustomizationType.TEXT,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity.get(5L),
            instructions = "Add your engraving",
            retailerInputMaxChars = 50L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
            fieldName = fieldName,
            fieldNameLocalizableStringId = fieldNameLocalizableStringId,
        )
    }

    private fun findCustomization(session: ReadSession, customization: ProductCustomizationEvent): DbProductCustomization {
        return session.createYawnCriteria(DbProductCustomizationTable) { customizations ->
            addEq(customizations.token, customization.token)
        }.uniqueResult()!!
    }

    private fun createCustomization(
        type: CustomizationType,
        allowedValues: List<ProductCustomizationEvent.AllowedValue>? = null,
        acceptedFileTypes: List<String>? = null,
    ): ProductCustomizationEvent {
        return testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = type,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity.Zero,
            instructions = "",
            retailerInputMaxChars = 0L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
            allowedValues = allowedValues,
            acceptedFileTypes = acceptedFileTypes,
        )
    }
}
