package com.faire.carts.replication

import com.faire.address.Country
import com.faire.address.GeoConstraints.AUS_GEOCONSTRAINT
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandTable
import com.faire.carts.persistence.DbImageTable
import com.faire.carts.persistence.DbProductTable
import com.faire.carts.persistence.DbProductTesterPriceTable
import com.faire.carts.persistence.ProductCustomizationContentHashQueries
import com.faire.carts.v2.CartProductLoader
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.SPANISH
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.tuple
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.time.Duration
import org.joda.money.CurrencyUnit as JodaMoneyCurrencyUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var cartProductLoader: CartProductLoader

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `stores localized names`() {
        val expectedShipDate = DateTime.parse("2022-10-12")
        val token = Token.generate<PRODUCT>()
        val expectedNameLocalizableStringId = LocalizableStringIdentifier.generate()
        testSetupHelper.publishProduct(
            token,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = 3,
            name = "English name",
            translatedNames = mapOf(
                FRENCH to "French name",
                SPANISH to "Spanish name",
            ),
            nameLocalizableStringId = expectedNameLocalizableStringId,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!

            with(dbProduct) {
                assertThat(name).isEqualTo("English name")
                assertThat(getExpectedShipWindow()).isEqualTo(ShippingWindow(expectedShipDate, 3))
                assertThat(nameLocalizableStringId).isEqualTo(expectedNameLocalizableStringId)
            }

            assertThat(dbProduct.localizedData.single { it.localeId == FRENCH }.name).isEqualTo("French name")
        }
    }

    @Test
    fun `stores customizations with multiple charges`() {
        val token = Token.generate<PRODUCT>()
        val customizationToken1 = Token.generate<PRODUCT_CUSTOMIZATION>()
        val customizationToken2 = Token.generate<PRODUCT_CUSTOMIZATION>()

        val additionalCharges = mapOf(
            "AUD1" to moneyOf(100L, CurrencyUnit.AUD),
            "CAD1" to moneyOf(10L, CurrencyUnit.CAD),
            "EUR1" to moneyOf(1L, CurrencyUnit.EUR),
            "AUD2" to moneyOf(200L, CurrencyUnit.AUD),
            "CAD2" to moneyOf(20L, CurrencyUnit.CAD),
            "EUR2" to moneyOf(2L, CurrencyUnit.EUR),
        )

        val productCustomizationCharges1 = listOf(
            ProductCustomizationAdditionalCharge(
                geoConstraint = EU_GEOCONSTRAINT,
                additionalCharge = additionalCharges["EUR1"],
            ),
            ProductCustomizationAdditionalCharge(
                geoConstraint = CAN_GEOCONSTRAINT,
                additionalCharge = additionalCharges["CAD1"],
            ),
            ProductCustomizationAdditionalCharge(
                geoConstraint = AUS_GEOCONSTRAINT,
                additionalCharge = additionalCharges["AUD1"],
            ),
        )

        val productCustomizationCharges2 = listOf(
            ProductCustomizationAdditionalCharge(
                geoConstraint = EU_GEOCONSTRAINT,
                additionalCharge = additionalCharges["EUR2"],
            ),
            ProductCustomizationAdditionalCharge(
                geoConstraint = CAN_GEOCONSTRAINT,
                additionalCharge = additionalCharges["CAD2"],
            ),
            ProductCustomizationAdditionalCharge(
                geoConstraint = AUS_GEOCONSTRAINT,
                additionalCharge = additionalCharges["AUD2"],
            ),
        )

        testSetupHelper.publishProduct(
            token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken1,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = productCustomizationCharges1,
                    active = true,
                ),
                ProductEvent.Customization(
                    token = customizationToken2,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 5,
                    additionalCharges = productCustomizationCharges2,
                    active = true,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val customizations = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!
                .getActiveCustomizations()

            assertThat(customizations.map { it.token }).containsExactlyInAnyOrder(
                customizationToken1,
                customizationToken2,
            )

            assertThat(customizations.single { it.token == customizationToken1 }.additionalChargeAmounts)
                .extracting("currency", "amountMinor")
                .containsExactlyInAnyOrder(
                    tuple(JodaMoneyCurrencyUnit.AUD, 100L),
                    tuple(JodaMoneyCurrencyUnit.CAD, 10L),
                    tuple(JodaMoneyCurrencyUnit.EUR, 1L),
                )

            assertThat(customizations.single { it.token == customizationToken2 }.additionalChargeAmounts)
                .extracting("currency", "amountMinor")
                .containsExactlyInAnyOrder(
                    tuple(JodaMoneyCurrencyUnit.AUD, 200L),
                    tuple(JodaMoneyCurrencyUnit.CAD, 20L),
                    tuple(JodaMoneyCurrencyUnit.EUR, 2L),
                )
        }
    }

    @Test
    fun `stores retailerInputMaxChars and allowedValueTokens, and projects them onto CartProductCustomization`() {
        val token = Token.generate<PRODUCT>()
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val allowedValueToken1 = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val allowedValueToken2 = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()

        testSetupHelper.publishProduct(
            token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.LIST,
                    required = true,
                    minOrderQuantity = 1,
                    additionalCharges = listOf(),
                    active = true,
                    allowedValueTokens = listOf(allowedValueToken1, allowedValueToken2),
                    retailerInputMaxChars = 42,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!
                .getActiveCustomizations()
                .single { it.token == customizationToken }

            assertThat(dbProductCustomization.retailerInputMaxChars).isEqualTo(42)
            assertThat(dbProductCustomization.activeAllowedValueTokens)
                .containsExactlyInAnyOrder(allowedValueToken1, allowedValueToken2)

            val cartProductCustomization = dbProductCustomization.toCartProductCustomization(wireAdapter)
            assertThat(cartProductCustomization.type).isEqualTo(CustomizationType.LIST)
            assertThat(cartProductCustomization.retailerInputMaxChars).isEqualTo(42)
            assertThat(cartProductCustomization.activeAllowedValueTokens)
                .containsExactlyInAnyOrder(allowedValueToken1, allowedValueToken2)
        }
    }

    @Test
    fun `republishing without retailerInputMaxChars or allowedValueTokens preserves the prior values`() {
        val token = Token.generate<PRODUCT>()
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()

        testSetupHelper.publishProduct(
            token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.LIST,
                    required = true,
                    minOrderQuantity = 1,
                    additionalCharges = listOf(),
                    active = true,
                    allowedValueTokens = listOf(allowedValueToken),
                    retailerInputMaxChars = 42,
                ),
            ),
        )

        // Simulates an older-shape event (published before these fields existed, or mid-rollout) --
        // both are null, so the prior synced values must be preserved rather than reset to defaults.
        testSetupHelper.publishProduct(
            token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.LIST,
                    required = true,
                    minOrderQuantity = 1,
                    additionalCharges = listOf(),
                    active = true,
                    allowedValueTokens = null,
                    retailerInputMaxChars = null,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!
                .getActiveCustomizations()
                .single { it.token == customizationToken }

            assertThat(dbProductCustomization.retailerInputMaxChars).isEqualTo(42)
            assertThat(dbProductCustomization.activeAllowedValueTokens).containsExactly(allowedValueToken)
        }
    }

    @Test
    fun `customizations load in the order catalogs assigned`() {
        val token = Token.generate<PRODUCT>()
        val customizationTokens = List(3) { Token.generate<PRODUCT_CUSTOMIZATION>() }

        testSetupHelper.publishProduct(
            token,
            customizations = customizationTokens.mapIndexed { orderIndex, customizationToken ->
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = listOf(),
                    active = true,
                    orderIndex = orderIndex,
                )
            }.reversed(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!

            assertThat(dbProduct.getActiveCustomizations().map { it.token })
                .containsExactlyElementsOf(customizationTokens)
        }
    }

    @Test
    fun `stores and syncs the content hash of each customization in its own table`() {
        val token = Token.generate<PRODUCT>()
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val initialHash = "v1:abc123def456"
        val updatedHash = "v1:xyz789uvw012"

        testSetupHelper.publishProduct(
            token,
            customizations = listOf(customizationWithContentHash(customizationToken, initialHash)),
        )
        assertThat(storedContentHash(customizationToken)).isEqualTo(initialHash)

        testSetupHelper.publishProduct(
            token,
            customizations = listOf(customizationWithContentHash(customizationToken, updatedHash)),
        )
        assertThat(storedContentHash(customizationToken)).isEqualTo(updatedHash)

        testSetupHelper.publishProduct(
            token,
            customizations = listOf(customizationWithContentHash(customizationToken, null)),
        )
        assertThat(storedContentHash(customizationToken)).isEqualTo(updatedHash)
    }

    private fun customizationWithContentHash(
        customizationToken: Token<PRODUCT_CUSTOMIZATION>,
        contentHash: String?,
    ): ProductEvent.Customization = ProductEvent.Customization(
        token = customizationToken,
        type = CustomizationType.TEXT,
        required = false,
        minOrderQuantity = 1,
        additionalCharges = listOf(),
        active = true,
        contentHash = contentHash,
    )

    private fun storedContentHash(customizationToken: Token<PRODUCT_CUSTOMIZATION>): String? {
        return transactor.callReplicaReadOnly { session ->
            ProductCustomizationContentHashQueries
                .findContentHashesByProductCustomizationToken(session, listOf(customizationToken))[customizationToken]
        }
    }

    @Test
    fun `stores tester prices`() {
        val token = Token.generate<PRODUCT>()

        testSetupHelper.publishProduct(
            token,
            testerPrices = listOf(
                ProductEvent.TesterPrice(0, Country.USA, null, moneyOf(100, CurrencyUnit.USD)),
                ProductEvent.TesterPrice(0, null, CountryGroup.EUROPEAN_UNION, moneyOf(50, CurrencyUnit.EUR)),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val testerPrices = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!
                .testerPrices
                .map { wireAdapter.toWire(it) }

            val usaPrice = testerPrices.firstOrNull { it.geoConstraint?.country != null }
            val eurPrice = testerPrices.firstOrNull { it.geoConstraint?.countryGroup != null }

            assertThat(usaPrice!!.geoConstraint!!.country).isEqualTo(ISO3166Alpha3.USA)
            assertThat(usaPrice.testerPrice).isEqualTo(moneyOf(100, CurrencyUnit.USD))
            assertThat(eurPrice!!.geoConstraint!!.countryGroup).isEqualTo(CountryGroup.EUROPEAN_UNION)
            assertThat(eurPrice.testerPrice).isEqualTo(moneyOf(50, CurrencyUnit.EUR))
        }
    }

    @Test
    @RunJobs
    fun `updating a product best image`() {
        val token = Token.generate<PRODUCT>()
        val imageToken1 = Token.generate<IMAGE>()
        val imageToken2 = Token.generate<IMAGE>()

        testSetupHelper.publishProduct(token, imageToken = imageToken1)

        transactor.callReplicaReadOnly { session ->
            val numImages = session.withoutIndexChecking {
                session.createYawnCriteria(DbImageTable).rowCount()
            }
            assertThat(numImages).isEqualTo(1)
        }

        testSetupHelper.publishProduct(token, imageToken = imageToken2)

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!
            val numImages = session.withoutIndexChecking {
                session.createYawnCriteria(DbImageTable).rowCount()
            }

            assertThat(dbProduct.bestImageToken).isEqualTo(imageToken2)
            // We don't delete images since they can be shared by products and product_options
            assertThat(numImages).isEqualTo(2)
        }
    }

    @Test
    @RunJobs
    fun `updating bestImage on a product option will update products with the same image`() {
        val productToken = Token.generate<PRODUCT>()
        val product = testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken, bestImage = product.bestImage)

        val bestImageToken = product.bestImage!!.token

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                bestImage = Image(
                    token = bestImageToken,
                    url = product.bestImage!!.url,
                    width = 1000,
                ),
            )
        }

        with(cartProductLoader.loadCartProductsForRetrieval(listOf(product.token), ENGLISH).values.single()) {
            assertThat(bestImage!!.token).isEqualTo(bestImageToken)
            assertThat(bestImage.width).isEqualTo(1000)
        }

        with(cartProductLoader.loadCartProductOptionsForRetrieval(listOf(productOption.token), ENGLISH).values.single()) {
            assertThat(bestImage!!.token).isEqualTo(bestImageToken)
            assertThat(bestImage.width).isEqualTo(1000)
        }
    }

    @Test
    fun `syncing product taxonomy type`() {
        val productToken = Token.generate<PRODUCT>()

        val taxonomyTypeToken = testSetupHelper.createTaxonomyType("Cat Treats").token
        testSetupHelper.publishProduct(productToken, taxonomyTypeToken = taxonomyTypeToken)

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, productToken)
            }.uniqueResult()!!

            val dbType = dbProduct.taxonomyType!!
            assertThat(dbType.token).isEqualTo(taxonomyTypeToken)
            assertThat(dbType.name).isEqualTo("Cat Treats")
        }

        // Edge case: If product syncs before taxonomy type

        val productToken2 = Token.generate<PRODUCT>()
        val taxonomyTypeToken2 = Token.generate<TAXONOMY_TYPE>()

        testSetupHelper.publishProduct(productToken2, taxonomyTypeToken = taxonomyTypeToken2)

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, productToken2)
            }.uniqueResult()!!
            assertThat(dbProduct.taxonomyTypeToken).isEqualTo(taxonomyTypeToken2)
            assertThat(dbProduct.taxonomyType).isNull()
        }
    }

    @Test
    @RunJobs
    fun `brand has available products`() {
        val brandToken = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken)
        testSetupHelper.createBrand(brandToken2)

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            assertThat(dbBrand.hasAvailableProduct).isFalse()

            val dbBrand2 = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken2)
            }.uniqueResult()!!
            assertThat(dbBrand2.hasAvailableProduct).isFalse()
        }

        testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            preorderable = true,
        )

        testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            lifecycleState = UNPUBLISHED,
        )

        // Updating the brand is rate limited, so we need to pause for a bit.
        clock.advance(Duration.ofMinutes(1))

        testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            lifecycleState = SOFT_DELETED,
        )

        testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            lifecycleState = DRAFT,
        )

        testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            state = NOT_FOR_SALE,
        )

        testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            state = SALES_PAUSED,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            assertThat(dbBrand.hasAvailableProduct).isFalse()

            val dbBrand2 = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken2)
            }.uniqueResult()!!
            assertThat(dbBrand2.hasAvailableProduct).isFalse()
        }

        // Pause again to let the rate limiter expire.
        clock.advance(Duration.ofMinutes(1))

        testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            assertThat(dbBrand.hasAvailableProduct).isTrue()

            val dbBrand2 = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken2)
            }.uniqueResult()!!
            assertThat(dbBrand2.hasAvailableProduct).isFalse()
        }

        testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken2,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            assertThat(dbBrand.hasAvailableProduct).isTrue()

            val dbBrand2 = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken2)
            }.uniqueResult()!!
            assertThat(dbBrand2.hasAvailableProduct).isTrue()
        }
    }

    @Test
    fun `consume multiple products`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()

        testSetupHelper.createBrand(
            token = brandToken1,
        )
        testSetupHelper.createBrand(
            token = brandToken2,
        )

        val event1 = ProductEvent(
            token = Token.generate(),
            version = 0L,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            createdAt = clock.currentDateTime(),
            brandToken = brandToken1,
            preorderable = false,
            bestImage = null,
            score = 0L,
            makerBestSeller = false,
            taxonomyTypeToken = null,
            name = "product-1",
            description = null,
            machineTranslatedEnglishName = null,
            machineTranslatedEnglishDescription = null,
            madeInCountry = null,
            hasActiveCustomizations = false,
            firstPurchasableAt = null,
            backorderedUntilDate = null,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            minOrderQuantity = 1,
            perStyleMinOrderQuantity = 1,
            unitMultiplier = 1,
            allowSalesWhenOutOfStock = false,
            customizations = listOf(),
            testerPrices = listOf(),
            custom = false,
            nonReturnableReason = null,
            merchandisingType = Product.MerchandisingType.REGULAR,
        )

        val event2 = event1.copy(
            token = Token.generate(),
            brandToken = brandToken1,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
            state = Product.State.NOT_FOR_SALE,
            name = "product-2",
        )

        val event3 = event1.copy(
            token = Token.generate(),
            brandToken = brandToken2,
            name = "product-3",
        )

        testSetupHelper.publishBatch(event1, event2, event3)
        transactor.callReplicaReadOnly { session ->
            val productCount = session.createYawnCriteria(DbProductTable) { products ->
                addIn(products.token, listOf(event1.token, event2.token, event3.token))
            }.rowCount()
            assertThat(productCount).isEqualTo(3)
        }

        testSetupHelper.publishBatch(event1, event2, event3)
    }

    @Test
    fun `dedup tester prices`() {
        val event = testSetupHelper.publishProduct(
            testerPrices = listOf(
                ProductEvent.TesterPrice(0L, Country.USA, null, moneyOf(100, CurrencyUnit.USD)),
                ProductEvent.TesterPrice(0L, Country.CAN, null, moneyOf(100, CurrencyUnit.CAD)),
                ProductEvent.TesterPrice(0L, Country.USA, null, moneyOf(100, CurrencyUnit.USD)),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, event.token)
            }.uniqueResult()!!
            assertThat(dbProduct.testerPrices.map { it.country }).containsExactlyInAnyOrder(Country.USA, Country.CAN)
        }
    }

    @Test
    fun `remove a product tester price`() {
        val token = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(
            token,
            testerPrices = listOf(ProductEvent.TesterPrice(0, Country.USA, null, moneyOf(1_00, CurrencyUnit.USD))),
        )

        transactor.callReplicaReadOnly { session ->
            val numRows = session.withoutIndexChecking {
                session.createYawnCriteria(DbProductTesterPriceTable).rowCount()
            }
            assertThat(numRows).isEqualTo(1)
        }

        testSetupHelper.publishProduct(
            token,
            testerPrices = listOf(ProductEvent.TesterPrice(0, Country.CAN, null, moneyOf(1_00, CurrencyUnit.CAD))),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!
            assertThat(dbProduct.testerPrices.single().country).isEqualTo(Country.CAN)

            val numRows = session.withoutIndexChecking {
                session.createYawnCriteria(DbProductTesterPriceTable).rowCount()
            }
            assertThat(numRows).isEqualTo(1)
        }
    }

    @Test
    fun `inserting and updating made in country`() {
        val token = Token.generate<PRODUCT>()
        val madeInCountryUSA = Country.USA
        val madeInCountryCanada = Country.CAN
        testSetupHelper.publishProduct(
            token,
            madeInCountry = madeInCountryUSA,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!

            assertThat(dbProduct.madeInCountry).isEqualTo(madeInCountryUSA)
        }

        testSetupHelper.updateProduct(token) { event ->
            event.copy(madeInCountry = madeInCountryCanada)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!

            assertThat(dbProduct.madeInCountry).isEqualTo(madeInCountryCanada)
        }
    }

    @Test
    fun `consumes product merchandisingType`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken)

        val product1Token = testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            state = FOR_SALE,
            merchandisingType = Product.MerchandisingType.CUSTOM,
        ).token
        val product2Token = testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            state = SALES_PAUSED,
            merchandisingType = Product.MerchandisingType.DISPLAY,
        ).token
        val product3Token = testSetupHelper.publishProduct(
            Token.generate(),
            brandToken = brandToken,
            state = FOR_SALE,
            merchandisingType = Product.MerchandisingType.REGULAR,
        ).token

        transactor.callReplicaReadOnly { session ->
            val dbProduct1 = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product1Token)
            }.uniqueResult()!!
            val dbProduct2 = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product2Token)
            }.uniqueResult()!!
            val dbProduct3 = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product3Token)
            }.uniqueResult()!!
            assertThat(dbProduct1.merchandisingType).isEqualTo(Product.MerchandisingType.CUSTOM)
            assertThat(dbProduct2.merchandisingType).isEqualTo(Product.MerchandisingType.DISPLAY)
            assertThat(dbProduct3.merchandisingType).isEqualTo(Product.MerchandisingType.REGULAR)
        }
    }
}
