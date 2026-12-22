package com.faire.carts.replication

import com.faire.address.GeoConstraints
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbImageTable
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.persistence.DbProductPrepackFlattenedTable
import com.faire.carts.persistence.DbProductTable
import com.faire.carts.persistence.ProductPrepackFlattenedQueries
import com.faire.carts.v2.CartProductLoader
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.LocaleKey.Companion.SPANISH
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.proto.product.PriceRegion
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductOptionEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartProductLoader: CartProductLoader

    @Inject
    private lateinit var transactor: Transactor

    @Test
    @RunJobs
    fun `syncing product options`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val usWholesalePrice = moneyOf(20_00L, CurrencyUnit.USD)
        val usRetailPrice = moneyOf(20_00L * 2, CurrencyUnit.USD)
        val euWholesalePrice = moneyOf(15_00L, CurrencyUnit.EUR)
        val euRetailPrice = moneyOf(15_00L * 2, CurrencyUnit.EUR)
        val tariffCode = "6103.22"
        val predictedTariffCode = "1624.86"
        val measurements = Measurements(
            massUnit = MassUnit.GRAMS,
            weight = 150.0,
            distanceUnit = DistanceUnit.CENTIMETERS,
            length = 15.0,
            width = 5.0,
            height = 3.0,
        )
        val caseMeasurements = Measurements(
            massUnit = MassUnit.GRAMS,
            weight = 1500.0,
            distanceUnit = DistanceUnit.CENTIMETERS,
            length = 150.0,
            width = 50.0,
            height = 30.0,
        )
        testSetupHelper.publishProduct(productToken)
        val event1 = testSetupHelper.createProductOption(
            productToken,
            brandCode = "SKU1",
            availableUnits = 100L,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            expectedShipWindowDays = 7,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = usWholesalePrice,
                    retailPrice = usRetailPrice,
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                    wholesalePrice = euWholesalePrice,
                    retailPrice = euRetailPrice,
                ),
                // TEMPORARY (Nov 28, 2022): We noticed that backend prod has duplicate prices for some product options.
                // This simulates that bug, to exercise our deduping code.
                ProductOption.Price(
                    geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                    wholesalePrice = euWholesalePrice,
                    retailPrice = euRetailPrice,
                ),
            ),
            hasTesters = true,
            soldInPrePacks = true,
            name = "option 1",
            brandToken = brandToken,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
            sizeIndex = 1,
            physicalMeasurements = measurements,
            caseMeasurements = caseMeasurements,
        )

        transactor.callReplicaReadOnly { session ->
            val dbCartOption1 = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, event1.token)
            }.uniqueResult()!!
            with(dbCartOption1) {
                assertThat(prices).hasSize(2)
                val usPrice = prices.single { it.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT }
                assertThat(usPrice.wholesalePrice).isEqualTo(usWholesalePrice)
                assertThat(usPrice.retailPrice).isEqualTo(usRetailPrice)
                assertThat(usPrice.priceRegion).isEqualTo(PriceRegion.USA)
                val euPrice = prices.single { it.geoConstraint == GeoConstraints.EU_GEOCONSTRAINT }
                assertThat(euPrice.wholesalePrice).isEqualTo(euWholesalePrice)
                assertThat(euPrice.retailPrice).isEqualTo(euRetailPrice)
                assertThat(euPrice.priceRegion).isEqualTo(PriceRegion.EUROPEAN_UNION)
                assertThat(hasTesters).isTrue()
                assertThat(soldInPrePacks).isTrue()
                assertThat(name).isEqualTo("option 1")
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.tariffCode).isEqualTo(tariffCode)
                assertThat(this.predictedTariffCode).isEqualTo(predictedTariffCode)
                assertThat(sizeIndex).isEqualTo(1)
                assertThat(physicalMeasurements!!.weight).isEqualTo(Weight(measurements.weight, MassUnit.GRAMS))
                assertThat(physicalMeasurements!!.dimension).isEqualTo(
                    Dimension(
                        length = measurements.length,
                        width = measurements.width,
                        height = measurements.height,
                        unit = DistanceUnit.CENTIMETERS,
                    ),
                )
                assertThat(this.caseMeasurements!!.weight).isEqualTo(Weight(caseMeasurements.weight, MassUnit.GRAMS))
                assertThat(this.caseMeasurements!!.dimension).isEqualTo(
                    Dimension(
                        length = caseMeasurements.length,
                        width = caseMeasurements.width,
                        height = caseMeasurements.height,
                        unit = DistanceUnit.CENTIMETERS,
                    ),
                )
            }
        }
    }

    @Test
    @RunJobs
    fun `syncing product options successfully populates price region`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val usWholesalePrice = moneyOf(20_00L, CurrencyUnit.USD)
        val usRetailPrice = moneyOf(20_00L * 2, CurrencyUnit.USD)
        val euWholesalePrice = moneyOf(15_00L, CurrencyUnit.EUR)
        val euRetailPrice = moneyOf(15_00L * 2, CurrencyUnit.EUR)
        val tariffCode = "6103.22"
        val predictedTariffCode = "1624.86"
        testSetupHelper.publishProduct(productToken)
        val event1 = testSetupHelper.createProductOption(
            productToken,
            brandCode = "SKU1",
            availableUnits = 100L,
            orderabilityType = PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(30),
            expectedShipWindowDays = 7,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = usWholesalePrice,
                    retailPrice = usRetailPrice,
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                    wholesalePrice = euWholesalePrice,
                    retailPrice = euRetailPrice,
                ),
                // TEMPORARY (Nov 28, 2022): We noticed that backend prod has duplicate prices for some product options.
                // This simulates that bug, to exercise our deduping code.
                ProductOption.Price(
                    geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                    wholesalePrice = euWholesalePrice,
                    retailPrice = euRetailPrice,
                ),
            ),
            hasTesters = true,
            soldInPrePacks = true,
            name = "option 1",
            brandToken = brandToken,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
        )

        transactor.callPrimary { session ->
            val dbCartOption1 = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, event1.token)
            }.uniqueResult()!!
            with(dbCartOption1) {
                assertThat(prices).hasSize(2)
                val usPrice = prices.single { it.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT }
                assertThat(usPrice.wholesalePrice).isEqualTo(usWholesalePrice)
                assertThat(usPrice.retailPrice).isEqualTo(usRetailPrice)
                assertThat(usPrice.priceRegion).isEqualTo(PriceRegion.USA)
                val euPrice = prices.single { it.geoConstraint == GeoConstraints.EU_GEOCONSTRAINT }
                assertThat(euPrice.wholesalePrice).isEqualTo(euWholesalePrice)
                assertThat(euPrice.retailPrice).isEqualTo(euRetailPrice)
                assertThat(euPrice.priceRegion).isEqualTo(PriceRegion.EUROPEAN_UNION)
            }
        }
    }

    @Test
    @RunJobs
    fun `removing a price removes it from the flattened product option`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val usPrice = ProductOption.Price(
            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
            wholesalePrice = moneyOf(2_48L, CurrencyUnit.USD),
            retailPrice = moneyOf(4_96L, CurrencyUnit.USD),
        )
        val gbPrice = ProductOption.Price(
            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
            wholesalePrice = moneyOf(2_50L, CurrencyUnit.GBP),
            retailPrice = moneyOf(5_00L, CurrencyUnit.GBP),
        )
        val event = testSetupHelper.createProductOption(productToken, prices = listOf(usPrice, gbPrice))

        eventBus.simulatePublish(event.copy(version = event.version + 1, prices = listOf(gbPrice)))

        transactor.callPrimary { session ->
            val dbProductOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, event.token)
            }.uniqueResult()!!
            assertThat(dbProductOption.prices.map { it.geoConstraint })
                .containsExactly(GeoConstraints.GBR_GEOCONSTRAINT)
        }
        val cartProductOption = cartProductLoader.loadCartProductOptionsForUpdate(listOf(event.token), ENGLISH)
            .getValue(event.token)
        assertThat(cartProductOption.prices.map { it.geoConstraint })
            .containsExactly(GeoConstraints.GBR_GEOCONSTRAINT)
    }

    @Test
    @RunJobs
    fun `syncing images`() {
        val productToken = Token.generate<PRODUCT>()
        val product = testSetupHelper.publishProduct(productToken)

        val productOption1 = testSetupHelper.createProductOption(productToken, bestImage = product.bestImage)
        val productOption2 = testSetupHelper.createProductOption(productToken, bestImage = product.bestImage)

        val bestImageToken = product.bestImage!!.token
        val bestImageUrl = product.bestImage!!.url

        // products and product_options can share images
        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, productToken)
            }.uniqueResult()!!
            assertThat(dbProduct.bestImage!!.token.id).isEqualTo(bestImageToken)
            assertThat(dbProduct.bestImage!!.url).isEqualTo(bestImageUrl)

            val dbOption1 = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption1.token)
            }.uniqueResult()!!
            val dbOption1BestImage = session.createYawnCriteria(DbImageTable) { images ->
                addEq(images.token, dbOption1.bestImageToken!!)
            }.uniqueResult()!!

            val dbOption2 = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption2.token)
            }.uniqueResult()!!
            val dbOption2BestImage = session.createYawnCriteria(DbImageTable) { images ->
                addEq(images.token, dbOption2.bestImageToken!!)
            }.uniqueResult()!!

            assertThat(dbOption1BestImage.url).isEqualTo(bestImageUrl)

            assertThat(dbOption2BestImage.url).isEqualTo(bestImageUrl)
        }

        // Removing image from product doesn't delete image that's still attached to product_options
        eventBus.simulatePublish(
            product.copy(
                version = product.version + 1,
                bestImage = Image(token = "i_newimage", url = "$FASTLY_CDN_BASE_URL/$productToken-2"),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, productToken)
            }.uniqueResult()!!
            assertThat(dbProduct.bestImage!!.token.id).isNotEqualTo(bestImageToken)
            assertThat(dbProduct.bestImage!!.url).isNotEqualTo(bestImageUrl)

            val dbOption1 = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption1.token)
            }.uniqueResult()!!
            val dbOption1BestImage = session.createYawnCriteria(DbImageTable) { images ->
                addEq(images.token, dbOption1.bestImageToken!!)
            }.uniqueResult()!!

            val dbOption2 = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption2.token)
            }.uniqueResult()!!
            val dbOption2BestImage = session.createYawnCriteria(DbImageTable) { images ->
                addEq(images.token, dbOption2.bestImageToken!!)
            }.uniqueResult()!!

            assertThat(dbOption1BestImage.url).isEqualTo(bestImageUrl)

            assertThat(dbOption2BestImage.url).isEqualTo(bestImageUrl)
        }
    }

    @Test
    @RunJobs
    fun `updating bestImage on a product will update product options with the same image`() {
        val productToken = Token.generate<PRODUCT>()
        val product = testSetupHelper.publishProduct(productToken)

        val productOption1 = testSetupHelper.createProductOption(productToken, bestImage = product.bestImage)
        val productOption2 = testSetupHelper.createProductOption(productToken, bestImage = product.bestImage)

        val bestImageToken = product.bestImage!!.token

        testSetupHelper.updateProduct(product.token) { event ->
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

        val cartProductOptions = cartProductLoader.loadCartProductOptionsForRetrieval(
            listOf(productOption1.token, productOption2.token),
            ENGLISH,
        ).values

        for (cartProductOption in cartProductOptions) {
            assertThat(cartProductOption.bestImage!!.token).isEqualTo(bestImageToken)
            assertThat(cartProductOption.bestImage.width).isEqualTo(1000)
        }
    }

    @Test
    // No @RunJobs here so MaybeCreateImageJob doesn't run
    fun `image tokens get synced but image creation happens async`() {
        val imageToken = Token.generate<IMAGE>()
        val productOption = testSetupHelper.createProductOption(
            Token.generate(),
            bestImage = Image(
                token = imageToken.id,
                url = "$FASTLY_CDN_BASE_URL/products/$imageToken.png",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            assertThat(dbOption.bestImageToken).isEqualTo(imageToken)

            val dbImage = session.createYawnCriteria(DbImageTable) { images ->
                addEq(images.token, imageToken)
            }.uniqueResult()
            assertThat(dbImage).isNull()
        }
    }

    @Test
    fun `syncing variation style group and style group names`() {
        val productToken = Token.generate<PRODUCT>()

        val productOption1 = testSetupHelper.createProductOption(
            productToken,
            variationFieldsByLocale = mapOf(
                ENGLISH to VariationFields(styleName = "firefly, wool", styleGroupName = "XS"),
                FRENCH to VariationFields(styleName = "fr:firefly, fr:wool", styleGroupName = "fr:XS"),
                GERMAN to VariationFields(styleName = "de:firefly, de:wool", styleGroupName = "de:XS"),
            ),
        )

        val productOption2 = testSetupHelper.createProductOption(
            productToken,
            variationFieldsByLocale = mapOf(
                ENGLISH to VariationFields(styleName = "periwinkle, linen", styleGroupName = "L"),
                FRENCH to VariationFields(styleName = "fr:periwinkle, fr:linen", styleGroupName = "fr:L"),
                GERMAN to VariationFields(styleName = "de:periwinkle, de:linen", styleGroupName = "de:L"),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val option1Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { variationFields ->
                addEq(variationFields.cid.productOptionToken, productOption1.token)
            }.list()

            assertThat(
                option1Rows.map { Triple(it.cid.localeId, it.styleName, it.styleGroupName) },
            ).containsExactlyInAnyOrder(
                Triple(ENGLISH, "firefly, wool", "XS"),
                Triple(FRENCH, "fr:firefly, fr:wool", "fr:XS"),
                Triple(GERMAN, "de:firefly, de:wool", "de:XS"),
            )

            val option2Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { variationFields ->
                addEq(variationFields.cid.productOptionToken, productOption2.token)
            }.list()

            assertThat(
                option2Rows.map { Triple(it.cid.localeId, it.styleName, it.styleGroupName) },
            ).containsExactlyInAnyOrder(
                Triple(ENGLISH, "periwinkle, linen", "L"),
                Triple(FRENCH, "fr:periwinkle, fr:linen", "fr:L"),
                Triple(GERMAN, "de:periwinkle, de:linen", "de:L"),
            )
        }

        // Update one variation so that styleName, styleGroupName, and locales change

        eventBus.simulatePublish(
            productOption1.copy(
                variationFieldsByLocale = mapOf(
                    ENGLISH to VariationFields(styleName = "firefly, wool blend", styleGroupName = "XXS"),
                    FRENCH to VariationFields(styleName = "fr:firefly, fr:wool blend", styleGroupName = "fr:XXS"),
                    SPANISH to VariationFields(styleName = "es:firefly, es:wool blend", styleGroupName = "es:XXS"),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val option1Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { variationFields ->
                addEq(variationFields.cid.productOptionToken, productOption1.token)
            }.list()

            assertThat(
                option1Rows.map { Triple(it.cid.localeId, it.styleName, it.styleGroupName) },
            ).containsExactlyInAnyOrder(
                Triple(ENGLISH, "firefly, wool blend", "XXS"),
                Triple(FRENCH, "fr:firefly, fr:wool blend", "fr:XXS"),
                Triple(SPANISH, "es:firefly, es:wool blend", "es:XXS"),
            )
        }
    }

    @Test
    fun `restores a prepack member missing from the flattened row when its option replicates`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val optionS = testSetupHelper.createProductOption(productToken = product.token, name = "S")
        val optionM = testSetupHelper.createProductOption(productToken = product.token, name = "M")
        val memberS = prepackMember(optionS.token, product.token, quantity = 1)
        val memberM = prepackMember(optionM.token, product.token, quantity = 2)
        val prepackToken = Token.generate<PREPACK>()
        testSetupHelper.createProductCollection(
            token = prepackToken,
            brandToken = brand.token,
            description = "1–2; S–M",
            prepackItems = listOf(memberS, memberM),
        )
        transactor.callPrimary { session ->
            val dbFlattened = session.createYawnCriteria(DbProductPrepackFlattenedTable) { prepacks ->
                addEq(prepacks.token, prepackToken)
            }.uniqueResult()!!
            dbFlattened.cartPrepackStructure = dbFlattened.cartPrepackStructure.copy(
                items = dbFlattened.cartPrepackStructure.items.filter { it.token == memberS.token },
            )
            session.update(dbFlattened)
        }

        testSetupHelper.updateProductOption(optionM.token) { it.copy(name = "M") }

        val restored = transactor.callReplicaReadOnly { session ->
            ProductPrepackFlattenedQueries.findByTokens(session, listOf(prepackToken)).getValue(prepackToken)
        }
        assertThat(restored.items.map { it.token to it.quantityPerPack })
            .containsExactlyInAnyOrder(memberS.token to 1L, memberM.token to 2L)
    }

    private fun prepackMember(
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        quantity: Long,
    ): ProductCollectionEvent.Item {
        return ProductCollectionEvent.Item(
            token = Token.generate(),
            productOptionToken = productOptionToken,
            productToken = productToken,
            quantity = quantity,
        )
    }
}
