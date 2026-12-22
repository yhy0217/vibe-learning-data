package com.faire.catalogs.products

import com.faire.address.GeoConstraints
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAdditionalChargeAmount
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.isZeroUSD
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_CHARGE_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION
import com.faire.products.inventory.isQuantity
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductUpdate
import com.faire.test.RunJobs
import com.faire.test.asserts.containsExactly
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.tuple
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiProductCustomizationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var dbProductCustomizationAdditionalChargeFactory:
        DbCatalogProductCustomizationAdditionalChargeAmount.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var adminUser: AdminUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        adminUser = adminUserTesterFactory.create()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `create product with customizations`() {
        // Create product with no customizations
        val product = productBuilderProvider.get().build(brand)
        val updatedProduct = brandUser.updateProduct(product).product!!
        assertThat(updatedProduct.customizations).isEmpty()

        val customization = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
        val productWithDefaultCustomization = productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brand)

        val defaultCustomization =
            brandUser.updateProduct(productWithDefaultCustomization).product!!.customizations.first()
        assertThat(defaultCustomization.token).isNotNull()
        with(defaultCustomization) {
            assertThat(token).isNotEmpty()
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(required).isFalse()
            assertThat(instructions).isEqualTo("")
            assertThat(retailerInputMaxChars).isEqualTo(255L)
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(active).isTrue()
            assertThat(additionalCharges.single().additionalCharge).isEqualToUSD(0)
            assertThat(additionalCharges.single().geoConstraint).isEqualTo(USA_GEOCONSTRAINT)
        }

        with(eventBus.takeEvents<ProductCustomizationEvent>().single()) {
            assertThat(productToken.id).isEqualTo(productWithDefaultCustomization.token)
            assertThat(instructions).isEqualTo("")
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(additionalChargeAmount.single().chargeAmount).isZeroUSD()
            assertThat(required).isFalse()
            assertThat(active).isTrue()
            assertThat(localizedData.associate { it.localeKey to it.instructionsTranslation.text }).containsExactly(
                LocaleKey.ENGLISH to "",
                LocaleKey.FRENCH to "",
                LocaleKey.GERMAN to "",
            )
            assertThat(minOrderQuantity).isQuantity(0L)
        }

        // Create customization using specified values not defaults
        val customization2 = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(4_50L, USD),
                ),
            ),
            instructions = "Name here",
            fieldName = "Custom field",
            minOrderQuantity = 12L,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )
        val productWithCustomization = productBuilderProvider.get()
            .addProductCustomization(customization2)
            .build(brand)

        val createdCustomization = brandUser.updateProduct(productWithCustomization)
            .product!!
            .customizations
            .first()

        assertThat(createdCustomization.token).isNotNull()
        with(createdCustomization) {
            assertThat(token).isNotEmpty()
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(required).isFalse()
            assertThat(instructions).isEqualTo("Name here")
            assertThat(retailerInputMaxChars).isEqualTo(50L)
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(additionalCharges.single().additionalCharge).isEqualToUSD(4_50L)
            assertThat(additionalCharges.single().geoConstraint).isEqualTo(USA_GEOCONSTRAINT)
        }

        with(eventBus.takeEvents<ProductCustomizationEvent>().single()) {
            assertThat(productToken.id).isEqualTo(productWithCustomization.token)
            assertThat(instructions).isEqualTo("Name here")
            assertThat(instructionsLocalizableStringId).isNotNull()
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(additionalChargeAmount.single().chargeAmount).isEqualToUSD(450L)
            assertThat(required).isFalse()
            assertThat(active).isTrue()
            assertThat(localizedData.associate { it.localeKey to it.instructionsTranslation.text }).containsExactly(
                LocaleKey.ENGLISH to "Name here",
                LocaleKey.FRENCH to "Name here",
                LocaleKey.GERMAN to "Name here",
            )
            assertThat(minOrderQuantity).isQuantity(12L)
        }

        val customization3 = ProductCustomization(
            active = true,
            minOrderQuantity = 8L,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
        val draftProduct = productBuilderProvider.get()
            .setUnitMultiplier(0L)
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .addProductCustomization(customization3)
            .build(brand)

        val createdDraftProduct = brandUser.updateProduct(draftProduct).product!!
        assertThat(createdDraftProduct.unitMultiplier).isEqualTo(0)
        with(createdDraftProduct.customizations.single()) {
            assertThat(minOrderQuantity).isEqualTo(8L)
            assertThat(active).isTrue()
            assertThat(additionalCharges.single().additionalCharge).isEqualToUSD(0)
            assertThat(additionalCharges.single().geoConstraint).isEqualTo(USA_GEOCONSTRAINT)
        }

        val requiredCustomization = ProductCustomization(
            active = true,
            instructions = "Name here",
            type = CustomizationType.TEXT,
            required = true,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    additionalCharge = moneyOf(0, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )
        val productWithRequiredCustomization = productBuilderProvider.get()
            .addProductCustomization(requiredCustomization)
            .build(brand)

        with(productWithRequiredCustomization.customizations.single()) {
            assertThat(active).isTrue()
            assertThat(required).isTrue()
            assertThat(additionalCharges).singleElement().satisfies { charge ->
                assertThat(charge.additionalCharge).isZeroUSD()
                assertThat(charge.geoConstraint!!.country).isEqualTo(ISO3166Alpha3.USA)
            }
        }
    }

    @Test
    fun `product with customizations does not have stale cache`() {
        val product = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(5_00L, USD),
                        ),
                    ),
                    instructions = "Name here",
                    retailerInputMaxChars = 50L,
                    type = CustomizationType.TEXT,
                    active = true,
                ),
            )
            .build(brand)
        // Check right now if there is only one additional amount
        val productCustomizationsBefore = brandUser.getProduct(product.token!!).customizations
        assertThat(productCustomizationsBefore.single().additionalCharges).hasSize(1)

        // Hack: Manually create one additional amount entity to make sure stale cache is invalidated
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val dbProductCustomization = dbProduct.getActiveCustomizations().single()

            dbProductCustomizationAdditionalChargeFactory.create(
                session = session,
                geoConstraint = EU_GEOCONSTRAINT,
                price = moneyOf(5_00L, EUR),
                dbProductCustomization = dbProductCustomization,
            )
        }

        // Check if there are two additional amounts with API call
        val productCustomizationsNow = brandUser.getProduct(product.token!!).customizations
        assertThat(productCustomizationsNow.single().additionalCharges).hasSize(2)
    }

    @Test
    fun `update product with customizations`() {
        val customization = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
        val productWithDefaultCustomization = productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brand)

        val product = brandUser.updateProduct(productWithDefaultCustomization).product!!
        val defaultCustomization = product.customizations.first()
        with(defaultCustomization) {
            assertThat(token).isEqualTo(product.customizations.first().token)
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(required).isFalse()
            assertThat(instructions).isEqualTo("")
            assertThat(retailerInputMaxChars).isEqualTo(255L)
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(additionalCharges.single().additionalCharge).isEqualToUSD(0)
            assertThat(additionalCharges.single().geoConstraint).isEqualTo(USA_GEOCONSTRAINT)
            assertThat(active).isTrue()
        }

        // update the product customization
        val customizationToUpdate = defaultCustomization.copy(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(4_50L, USD),
                ),
            ),
            instructions = "Name here",
            minOrderQuantity = 12L,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
            active = false,
        )

        var productToUpdate = product.copy(customizations = listOf(customizationToUpdate))
        var updatedProduct = brandUser.updateProduct(productToUpdate).product!!
        var updatedCustomization = updatedProduct.customizations.first()

        with(updatedCustomization) {
            assertThat(token).isEqualTo(defaultCustomization.token)
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(additionalCharges.single().additionalCharge).isEqualToUSD(4_50L)
            assertThat(additionalCharges.single().geoConstraint).isEqualTo(USA_GEOCONSTRAINT)
            assertThat(required).isFalse()
            assertThat(instructions).isEqualTo("Name here")
            assertThat(retailerInputMaxChars).isEqualTo(50L)
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(active).isFalse()
        }

        val requiredCustomizationToUpdate = customizationToUpdate.copy(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
            required = true,
        )

        productToUpdate = product.copy(customizations = listOf(requiredCustomizationToUpdate))
        updatedProduct = brandUser.updateProduct(productToUpdate).product!!
        updatedCustomization = updatedProduct.customizations.first()

        with(updatedCustomization) {
            assertThat(token).isEqualTo(defaultCustomization.token)
            assertThat(required).isTrue()
            assertThat(additionalCharges).singleElement().satisfies { charge ->
                assertThat(charge.additionalCharge).isZeroUSD()
                assertThat(charge.geoConstraint!!.country).isEqualTo(ISO3166Alpha3.USA)
            }
        }
    }

    @Test
    fun `disabling product customizations and changing to a valid min order quantity is allowed`() {
        // Create product with customization
        var customization = ProductCustomization(
            minOrderQuantity = 6L,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
        val productWithCustomization = productBuilderProvider.get()
            .setUnitMultiplier(3L)
            .setMinOrderQuantity(3L)
            .addProductCustomization(customization)
            .build(brand)

        var updateProductResponse = brandUser.updateProduct(productWithCustomization)
        customization = updateProductResponse.product!!.customizations.single()

        // Turn customization off and change unit multiplier
        val inactiveCustomization = customization.copy(active = false)
        val productWithoutCustomization = productWithCustomization.copy(
            customizations = listOf(inactiveCustomization),
            unitMultiplier = 4L,
            minOrderQuantity = 4L,
        )

        updateProductResponse = brandUser.updateProduct(productWithoutCustomization)

        val updatedProduct = updateProductResponse.product!!
        with(updatedProduct) {
            assertThat(unitMultiplier).isEqualTo(4L)
            assertThat(minOrderQuantity).isEqualTo(4L)
        }
        with(updatedProduct.customizations.single()) {
            assertThat(active).isFalse()
            assertThat(minOrderQuantity).isEqualTo(6L)
        }
    }

    @Test
    fun `add customization to product`() {
        val additionalChargeCents = 5_00L

        // Create customization with multiple charges
        val usdAdditionalCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = USA_GEOCONSTRAINT,
            additionalCharge = moneyOf(additionalChargeCents, USD),
        )

        val cadAdditionalCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
            additionalCharge = moneyOf(additionalChargeCents - 50L, CAD),
        )

        val customizationToCreate = ProductCustomization(
            additionalCharges = listOf(usdAdditionalCharge, cadAdditionalCharge),
        )

        // Add customization to product
        val productWithoutCustomization = productBuilderProvider.get()
            .build(brand)

        val product = brandUser.updateProduct(productWithoutCustomization).product!!

        val productWithCustomization = product.copy(
            customizations = listOf(customizationToCreate),
        )

        val updatedProduct = brandUser.updateProduct(productWithCustomization).product!!
        assertThat(updatedProduct.customizations).hasSize(1)

        val customization = updatedProduct.customizations.single()
        assertThat(customization.additionalCharges).containsExactlyInAnyOrder(usdAdditionalCharge, cadAdditionalCharge)
    }

    @Test
    fun `cannot create product customization with non-USD setting when additionalCharges is empty`() {
        // Create customization without additionalCharges
        val customization = ProductCustomization(
            instructions = "Name here",
            minOrderQuantity = 1L,
            required = false,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
            additionalCharges = listOf(),
        )

        val productWithoutCustomization = productBuilderProvider.get()
            .build(brand)

        val product = brandUser.updateProduct(productWithoutCustomization).product!!

        val productWithCustomization = product.copy(
            customizations = listOf(customization),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productWithCustomization).product!!
        }.isServiceException(CUSTOMIZATION_CHARGE_IS_MISSING)
    }

    @Test
    fun `create product customization validates additionalChargeAmounts`() {
        // Create customization without geoConstraint
        val customizationWithoutGeoConstraint = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    // Missing geoConstraint value
                    additionalCharge = moneyOf(5_00L, USD),
                ),
            ),
        )

        // Add customization to product
        val productWithoutCustomization = productBuilderProvider.get()
            .build(brand)

        val product = brandUser.updateProduct(productWithoutCustomization).product!!

        var productWithCustomization = product.copy(
            customizations = listOf(customizationWithoutGeoConstraint),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productWithCustomization).product!!
        }.isBadRequest("geoConstraint cannot be null")

        // Create customization without additionalCharge
        val customizationWithoutAdditionalCharge = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    // Missing additionalCharge value
                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                ),
            ),
        )

        // Add customization to product
        productWithCustomization = product.copy(
            customizations = listOf(customizationWithoutAdditionalCharge),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productWithCustomization).product!!
        }.isBadRequest("additionalCharge cannot be null")

        // Create customization without additionalCharge.amountCents
        val customizationWithoutAmountCents = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    additionalCharge = FaireMoney(currency = "USD"), // Missing amount cents
                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                ),
            ),
        )

        // Add customization to product
        productWithCustomization = product.copy(
            customizations = listOf(customizationWithoutAmountCents),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productWithCustomization).product!!
        }.isBadRequest("additionalCharge.amountCents cannot be null")

        // Create customization without additionalCharge.currency
        val customizationWithoutCurrency = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    additionalCharge = FaireMoney(amountCents = 5_00L), // Missing currency
                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                ),
            ),
        )

        // Add customization to product
        productWithCustomization = product.copy(
            customizations = listOf(customizationWithoutCurrency),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productWithCustomization).product!!
        }.isBadRequest("additionalCharge.currency cannot be null")

        // Create customization without country or countryGroup
        val customizationWithoutCountryAndCountryGroup = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    additionalCharge = moneyOf(5_00L, USD),
                    geoConstraint = GeoConstraint(), // Missing both country and countryGroup values,
                ),
            ),
        )

        // Add customization to product
        productWithCustomization = product.copy(
            customizations = listOf(customizationWithoutCountryAndCountryGroup),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productWithCustomization).product!!
        }.isBadRequest("invalid PriceGeoConstraint PriceGeoConstraint{}")

        val requiredCustomizationWithPrice = ProductCustomization(
            required = true,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    additionalCharge = moneyOf(5_00L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            ),
        )

        productWithCustomization = product.copy(
            customizations = listOf(requiredCustomizationWithPrice),
        )

        assertThatThrownBy {
            brandUser.updateProduct(productWithCustomization)
        }.isServiceException(CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION)

        assertThatThrownBy {
            brandUser.createProduct(productWithCustomization.copy(token = null))
        }.isServiceException(CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION)
    }

    @Test
    fun `update product customization charges`() {
        val additionalChargeCents = 5_00L

        // Create customization
        val customizationToCreate = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(additionalChargeCents, USD),
                ),
                ProductCustomizationAdditionalCharge(
                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                    additionalCharge = moneyOf(additionalChargeCents - 50L, CAD),
                ),
            ),
        )

        // Add customization to product
        val productWithoutCustomization = productBuilderProvider.get()
            .build(brand)

        val product = brandUser.updateProduct(productWithoutCustomization).product!!

        val productWithCustomization = product.copy(customizations = listOf(customizationToCreate))

        val newProduct = brandUser.updateProduct(productWithCustomization).product!!
        assertThat(newProduct.customizations.count()).isEqualTo(1)

        // Update customization
        // 1. Updating charge amount of the USD charge,
        // 2. Removing CAD charge
        // 3. Adding new GBP charge
        val newAdditionalChargeAmount = 1_50L
        val usdChargeAmount = ProductCustomizationAdditionalCharge(
            geoConstraint = USA_GEOCONSTRAINT,
            additionalCharge = moneyOf(newAdditionalChargeAmount, USD),
        )
        val gbrChargeAmount = ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
            additionalCharge = moneyOf(newAdditionalChargeAmount + 50L, GBP),
        )

        val customizationToUpdate = customizationToCreate.copy(
            token = newProduct.customizations.single().token, // Need the token to signal this is an update
            additionalCharges = listOf(usdChargeAmount, gbrChargeAmount),
        )

        val productToUpdate = product.copy(customizations = listOf(customizationToUpdate))
        val updatedProduct = brandUser.updateProduct(productToUpdate).product!!
        assertThat(updatedProduct.customizations).hasSize(1)

        val additionalCharges = updatedProduct.customizations.single().additionalCharges
        assertThat(additionalCharges).containsExactlyInAnyOrder(usdChargeAmount, gbrChargeAmount)

        // Check that the CAD additional charge still exists in the database
        transactor.callPrimaryReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(
                session,
                updatedProduct.customizations.first().token!!,
            )

            val chargeAmounts = dbProductCustomization.allAdditionalChargeAmounts
            assertThat(chargeAmounts).hasSize(3)
            assertThat(chargeAmounts).extracting("currency", "amountMinor", "deleted")
                .contains(tuple(CAD, additionalChargeCents - 50L, true))
        }
    }

    @Test
    fun `update product customization name`() {
        val additionalChargeCents = 5_00L
        val usdCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = USA_GEOCONSTRAINT,
            additionalCharge = moneyOf(additionalChargeCents, USD),
        )
        val canCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
            additionalCharge = moneyOf(additionalChargeCents - 50L, CAD),
        )

        // Create customization
        val customizationToCreate = ProductCustomization(
            instructions = "Old instructions",
            additionalCharges = listOf(usdCharge, canCharge),
        )

        // Add customization to product
        val productWithoutCustomization = productBuilderProvider.get()
            .build(brand)

        val product = brandUser.updateProduct(productWithoutCustomization).product!!

        val productWithCustomization = product.copy(customizations = listOf(customizationToCreate))

        val newProduct = brandUser.updateProduct(productWithCustomization).product!!
        assertThat(newProduct.customizations.count()).isEqualTo(1)

        // Update customization
        val customizationToUpdate = customizationToCreate.copy(
            instructions = "New instructions",
            token = newProduct.customizations.single().token, // Need the token to signal this is an update
        )

        val productToUpdate = product.copy(customizations = listOf(customizationToUpdate))
        val updatedProduct = brandUser.updateProduct(productToUpdate).product!!
        assertThat(updatedProduct.customizations).hasSize(1)

        val customization = updatedProduct.customizations.single()
        assertThat(customization.instructions).isEqualTo("New instructions")
        assertThat(customization.additionalCharges).containsExactlyInAnyOrder(usdCharge, canCharge)
    }

    @Test
    @RunJobs
    fun `named customization stores field name and instructions translations when improved fields enabled`() {
        val treatmentBrand = brandBuilderProvider.get().build()
        val treatmentBrandUser = brandUserTesterFactory.signUp(treatmentBrand)
        val product = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    instructions = NAMED_INSTRUCTIONS,
                    fieldName = FIELD_NAME,
                    active = true,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(treatmentBrand)

        val customization = treatmentBrandUser.updateProduct(product).product!!.customizations.single()

        assertThat(customization)
            .extracting({ it.fieldName }, { it.instructions })
            .containsExactly(FIELD_NAME, NAMED_INSTRUCTIONS)
        with(eventBus.takeEvents<ProductCustomizationEvent>().single()) {
            assertThat(fieldName).isEqualTo(FIELD_NAME)
            assertThat(instructions).isEqualTo(NAMED_INSTRUCTIONS)
            assertThat(localizedData.associate { it.localeKey to it.fieldNameTranslation?.text }).containsExactly(
                LocaleKey.ENGLISH to FIELD_NAME,
                LocaleKey.FRENCH to FIELD_NAME,
                LocaleKey.GERMAN to FIELD_NAME,
            )
            assertThat(localizedData.associate { it.localeKey to it.instructionsTranslation.text }).containsExactly(
                LocaleKey.ENGLISH to NAMED_INSTRUCTIONS,
                LocaleKey.FRENCH to NAMED_INSTRUCTIONS,
                LocaleKey.GERMAN to NAMED_INSTRUCTIONS,
            )
        }
    }

    @Test
    @RunJobs
    fun `create product with a legacy unnamed text customization names it from short instructions when improved fields enabled`() {
        val treatmentBrand = brandBuilderProvider.get().build()
        val treatmentBrandUser = brandUserTesterFactory.signUp(treatmentBrand)
        val createRequest = productBuilderProvider.get().getDraftProduct(treatmentBrand.token.id)
            .toBrandProductUpdate()
            .copy(
                token = null,
                customizations = listOf(
                    ProductCustomization(
                        type = CustomizationType.TEXT,
                        instructions = "Engraving text",
                        active = true,
                        required = false,
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = USA_GEOCONSTRAINT,
                                additionalCharge = moneyOf(0, USD),
                            ),
                        ),
                    ),
                ),
            )

        val createdProduct = treatmentBrandUser.createProduct(createRequest).product!!

        assertThat(createdProduct.customizations.single())
            .extracting({ it.fieldName }, { it.instructions })
            .containsExactly("Engraving text", "")
    }

    @Test
    @RunJobs
    fun `a v2 write stores product instructions on the first active field only`() {
        val treatmentBrand = brandBuilderProvider.get().build()
        val treatmentBrandUser = brandUserTesterFactory.signUp(treatmentBrand)
        val product = productBuilderProvider.get().build(treatmentBrand)

        treatmentBrandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                customizationsV2 = ProductCustomizationsV2(
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                    instructions = INSTRUCTIONS,
                    customizations = listOf(
                        ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Name", active = true),
                        ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Font", active = true),
                    ),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::customizations).build(),
            ),
        )

        val readProduct = treatmentBrandUser.getProduct(product.token!!)
        assertThat(readProduct.customizations.map { it.fieldName to it.instructions })
            .containsExactly("Name" to INSTRUCTIONS, "Font" to "")
    }

    @Test
    fun `update price of deleted additionalChargeAmount undeletes it`() {
        val additionalChargeCents = 5_00L

        // Create customization
        val usdChargeAmount = ProductCustomizationAdditionalCharge(
            geoConstraint = USA_GEOCONSTRAINT,
            additionalCharge = moneyOf(additionalChargeCents, USD),
        )
        val cadChargeAmount = ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
            additionalCharge = moneyOf(additionalChargeCents - 50L, CAD),
        )
        val customizationToCreate = ProductCustomization(additionalCharges = listOf(usdChargeAmount, cadChargeAmount))

        // Add customization to product
        val productWithoutCustomization = productBuilderProvider.get().build(brand)
        val product = brandUser.updateProduct(productWithoutCustomization).product!!
        val productWithCustomization = product.copy(customizations = listOf(customizationToCreate))

        val newProduct = brandUser.updateProduct(productWithCustomization).product!!

        assertThat(newProduct.customizations.count()).isEqualTo(1)

        // Delete CAD additionalCharge
        var customizationToUpdate = customizationToCreate.copy(
            token = newProduct.customizations.single().token, // Need the token to signal this is an update
            additionalCharges = listOf(usdChargeAmount),
        )

        var productToUpdate = product.copy(customizations = listOf(customizationToUpdate))
        var updatedProduct = brandUser.updateProduct(productToUpdate).product!!
        assertThat(updatedProduct.customizations).hasSize(1)

        val additionalCharges = updatedProduct.customizations.single().additionalCharges
        assertThat(additionalCharges).containsExactlyInAnyOrder(usdChargeAmount)

        // Update value of CAD charge
        val newAdditionalChargeCents = additionalChargeCents + 10_00L
        val updatedCadChargeAmount = cadChargeAmount.copy(additionalCharge = moneyOf(newAdditionalChargeCents, CAD))

        customizationToUpdate = customizationToUpdate.copy(
            additionalCharges = listOf(usdChargeAmount, updatedCadChargeAmount),
        )
        productToUpdate = product.copy(customizations = listOf(customizationToUpdate))
        updatedProduct = brandUser.updateProduct(productToUpdate).product!!

        val updatedAdditionalCharges = updatedProduct.customizations.single().additionalCharges
        assertThat(updatedAdditionalCharges).containsExactlyInAnyOrder(usdChargeAmount, updatedCadChargeAmount)

        // Confirm that there is only one CAD charge in the database
        transactor.callPrimaryReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(
                session,
                updatedProduct.customizations.first().token!!,
            )

            val chargeAmounts = dbProductCustomization.allAdditionalChargeAmounts
            assertThat(chargeAmounts).hasSize(2)
            assertThat(chargeAmounts).extracting("currency", "amountMinor", "deleted")
                .containsExactlyInAnyOrder(
                    tuple(CAD, newAdditionalChargeCents, false),
                    tuple(USD, additionalChargeCents, false),
                )
        }
    }
}

private const val INSTRUCTIONS = "Add the name to engrave"
private const val FIELD_NAME = "Engraving"
private const val NAMED_INSTRUCTIONS = "Engraving instructions"
