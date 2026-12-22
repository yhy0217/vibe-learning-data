package com.faire.layout.replication

import com.faire.address.Country.FRA
import com.faire.address.Country.GBR
import com.faire.address.Country.LIE
import com.faire.address.Country.USA
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.crossProduct
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.images.to1x1Image
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbLayoutProductOptionVariationTable
import com.faire.layout.persistence.DbProductOptionTable
import com.faire.layout.persistence.DbProductTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OPTION_NAME = "Large / Blue"
private const val GTIN = "00012345678905"
private const val TARIFF_CODE = "6109.10.0012"

private val CASE_MEASUREMENTS = Measurements(
    massUnit = MassUnit.KILOGRAMS,
    weight = 2.5,
    distanceUnit = DistanceUnit.CENTIMETERS,
    length = 40.0,
    width = 30.0,
    height = 20.0,
)
private val OPTION_CREATED_AT = DateTime(2026, 3, 4, 5, 6, 7, DateTimeZone.UTC)
private val OPTION_STOP_SELLING_AT = DateTime(2026, 12, 1, 0, 0, 0, DateTimeZone.UTC)
private const val OPTION_IDEMPOTENCE_TOKEN = "option-idempotence-token"
private val OPTION_BACKORDERED_UNTIL_DATE = DateTime(2026, 12, 15, 12, 59, 59, DateTimeZone.UTC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductOptionEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = testSetupHelper.createBrand().token
        productToken = testSetupHelper.createProductForBrand(brandToken).token
    }

    @Test
    fun `syncing options and prices works`() {
        val shipDate = clock.currentDateTime()
        val shipWindowDays = 10

        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = "b_fake".toToken<BRAND>(),
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            prices = listOf(
                Price(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(40_00L, USD),
                ),
                Price(
                    geoConstraint = GeoConstraint(countryGroup = EUROPEAN_UNION),
                    wholesalePrice = moneyOf(15_00L, EUR),
                    retailPrice = moneyOf(30_00L, EUR),
                ),
            ),
            orderabilityType = IMMEDIATE,
            expectedShipDate = null,
            expectedShipWindowDays = null,
        )

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            with(dbOption) {
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(lifecycleState).isEqualTo(PUBLISHED)
                assertThat(state).isEqualTo(FOR_SALE)
                assertThat(brandCode).isEqualTo("SKU123")
                assertThat(prices).hasSize(2)

                val usdPrice = prices.single { it.currency == USD }
                assertThat(usdPrice.geoConstraint).isEqualTo(GeoConstraint(country = USA.iso3166alpha3))
                assertThat(usdPrice.geoKey).isEqualTo("country:USA")
                assertThat(usdPrice.wholesalePriceCents).isEqualTo(20_00L)
                assertThat(usdPrice.retailPriceCents).isEqualTo(40_00L)
                assertThat(usdPrice.productToken).isEqualTo(productToken)

                val eurPrice = prices.single { it.currency == EUR }
                assertThat(eurPrice.geoConstraint).isEqualTo(GeoConstraint(countryGroup = EUROPEAN_UNION))
                assertThat(eurPrice.geoKey).isEqualTo("countryGroup:EUROPEAN_UNION")
                assertThat(eurPrice.wholesalePriceCents).isEqualTo(15_00L)
                assertThat(eurPrice.retailPriceCents).isEqualTo(30_00L)
                assertThat(eurPrice.productToken).isEqualTo(productToken)

                assertThat(orderabilityType).isEqualTo(IMMEDIATE)
                assertThat(expectedShipDate).isNull()
                assertThat(expectedShipWindowDays).isNull()
            }
        }

        eventBus.simulatePublish(
            productOption.copy(
                version = 2L,
                lifecycleState = UNPUBLISHED,
                state = SALES_PAUSED,
                brandCode = "SKU234",
                wholesalePriceCents = 23_00L,
                retailPriceCents = 46_00L,
                prices = listOf(
                    Price(
                        geoConstraint = GeoConstraint(country = GBR.iso3166alpha3),
                        wholesalePrice = moneyOf(10_00L, GBP),
                        retailPrice = moneyOf(20_00L, GBP),
                    ),
                    Price(
                        geoConstraint = GeoConstraint(countryGroup = EUROPEAN_UNION),
                        wholesalePrice = moneyOf(16_00L, EUR),
                        retailPrice = moneyOf(32_00L, EUR),
                    ),
                ),
                orderabilityType = PREORDER,
                expectedShipDate = shipDate,
                expectedShipWindowDays = shipWindowDays,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            with(dbOption) {
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(lifecycleState).isEqualTo(UNPUBLISHED)
                assertThat(state).isEqualTo(SALES_PAUSED)
                assertThat(brandCode).isEqualTo("SKU234")
                assertThat(prices).hasSize(2)

                val gbrPrice = prices.single { it.currency == GBP }
                assertThat(gbrPrice.geoConstraint).isEqualTo(GeoConstraint(country = GBR.iso3166alpha3))
                assertThat(gbrPrice.geoKey).isEqualTo("country:GBR")
                assertThat(gbrPrice.wholesalePriceCents).isEqualTo(10_00L)
                assertThat(gbrPrice.retailPriceCents).isEqualTo(20_00L)
                assertThat(gbrPrice.productToken).isEqualTo(productToken)

                val eurPrice = prices.single { it.currency == EUR }
                assertThat(eurPrice.geoConstraint).isEqualTo(GeoConstraint(countryGroup = EUROPEAN_UNION))
                assertThat(eurPrice.geoKey).isEqualTo("countryGroup:EUROPEAN_UNION")
                assertThat(eurPrice.wholesalePriceCents).isEqualTo(16_00L)
                assertThat(eurPrice.retailPriceCents).isEqualTo(32_00L)
                assertThat(eurPrice.productToken).isEqualTo(productToken)

                assertThat(orderabilityType).isEqualTo(PREORDER)
                assertThat(expectedShipDate).isEqualTo(shipDate)
                assertThat(expectedShipWindowDays).isEqualTo(shipWindowDays)
            }
        }
    }

    /**
     * Regression test: `PriceGeoConstraint.toPriceRegion()` is a partial function (it only
     * recognizes USA/GBR/CAN/AUS/NZL and the EU country group) and throws for a supported geo like Liechtenstein
     * (EUR-priced but not an EU member). Prices used to be keyed by that lossy `PriceRegion`, so a LIE price
     * would crash replication, and two distinct EU-member country prices would collide onto the same key.
     */
    @Test
    fun `syncing an option with a LIE-specific price does not crash and distinct EU-member prices don't collide`() {
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = "b_fake".toToken<BRAND>(),
            prices = listOf(
                Price(
                    geoConstraint = GeoConstraint(country = LIE.iso3166alpha3),
                    wholesalePrice = moneyOf(12_00L, EUR),
                    retailPrice = moneyOf(24_00L, EUR),
                ),
                Price(
                    geoConstraint = GeoConstraint(country = FRA.iso3166alpha3),
                    wholesalePrice = moneyOf(13_00L, EUR),
                    retailPrice = moneyOf(26_00L, EUR),
                ),
                Price(
                    geoConstraint = GeoConstraint(countryGroup = EUROPEAN_UNION),
                    wholesalePrice = moneyOf(15_00L, EUR),
                    retailPrice = moneyOf(30_00L, EUR),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            with(dbOption) {
                assertThat(prices).hasSize(3)

                val liePrice = prices.single { it.geoConstraint.country == LIE.iso3166alpha3 }
                assertThat(liePrice.geoKey).isEqualTo("country:LIE")
                assertThat(liePrice.wholesalePriceCents).isEqualTo(12_00L)
                assertThat(liePrice.retailPriceCents).isEqualTo(24_00L)

                val fraPrice = prices.single { it.geoConstraint.country == FRA.iso3166alpha3 }
                assertThat(fraPrice.geoKey).isEqualTo("country:FRA")
                assertThat(fraPrice.wholesalePriceCents).isEqualTo(13_00L)
                assertThat(fraPrice.retailPriceCents).isEqualTo(26_00L)

                val euGroupPrice = prices.single { it.geoConstraint.countryGroup == EUROPEAN_UNION }
                assertThat(euGroupPrice.geoKey).isEqualTo("countryGroup:EUROPEAN_UNION")
                assertThat(euGroupPrice.wholesalePriceCents).isEqualTo(15_00L)
                assertThat(euGroupPrice.retailPriceCents).isEqualTo(30_00L)
            }
        }
    }

    @Test
    fun `syncing images works`() {
        val firstImage = Image(
            Token.generate<IMAGE>().id,
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/first.bmp",
        )
        val secondImage = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://pics.com/second.bmp",
        )

        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = "b_fake".toToken(),
            images = listOf(firstImage, secondImage),
        )

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            assertThat(dbOption.images.map { it.toWire() })
                .containsExactlyInAnyOrder(firstImage.to1x1Image(), secondImage.to1x1Image())
        }

        val updatedSecondImage = secondImage.copy(
            url = "http://pics.com/second-updated.bmp",
            tags = listOf("Product", "hot", "warm"),
        )

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                images = listOf(updatedSecondImage.to1x1Image()),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            assertThat(dbOption.images.map { it.toWire() }).containsExactly(updatedSecondImage.to1x1Image())
        }
    }

    @Test
    fun `resyncing the same images while applying measurements is idempotent`() {
        val image = Image(
            Token.generate<IMAGE>().id,
            width = 640,
            height = 480,
            tags = listOf("cool"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/option.bmp",
        )
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
            images = listOf(image),
        )

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                images = listOf(image.to1x1Image()),
                physicalMeasurements = Measurements(massUnit = MassUnit.GRAMS, weight = 150.0),
            )
        }
        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                images = listOf(image.to1x1Image()),
                physicalMeasurements = Measurements(massUnit = MassUnit.GRAMS, weight = 175.0),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            with(dbOption) {
                assertThat(images.map { it.toWire() }).containsExactly(image.to1x1Image())
                assertThat(massUnit).isEqualTo(MassUnit.GRAMS)
                assertThat(weight).isEqualTo(175.0)
            }
        }
    }

    @Test
    fun `batch measurement updates for options that share an image do not collide on the join table`() {
        val image = Image(
            Token.generate<IMAGE>().id,
            width = 640,
            height = 480,
            tags = listOf("hero"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/shared.bmp",
        )
        val firstOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
            optionName = "small",
            images = listOf(image),
            variations = mapOf("Size" to "S"),
        )
        val secondOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
            optionName = "medium",
            images = listOf(image),
            variations = mapOf("Size" to "M"),
        )

        eventBus.simulatePublishBatch(
            listOf(
                firstOption.copy(
                    version = firstOption.version + 1,
                    images = listOf(image.to1x1Image()),
                    physicalMeasurements = Measurements(massUnit = MassUnit.GRAMS, weight = 150.0),
                ),
                secondOption.copy(
                    version = secondOption.version + 1,
                    images = listOf(image.to1x1Image()),
                    physicalMeasurements = Measurements(massUnit = MassUnit.GRAMS, weight = 175.0),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbFirstOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, firstOption.token)
            }.uniqueResult()!!
            val dbSecondOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, secondOption.token)
            }.uniqueResult()!!
            with(dbFirstOption) {
                assertThat(images.map { it.toWire() }).containsExactly(image.to1x1Image())
                assertThat(massUnit).isEqualTo(MassUnit.GRAMS)
                assertThat(weight).isEqualTo(150.0)
            }
            with(dbSecondOption) {
                assertThat(images.map { it.toWire() }).containsExactly(image.to1x1Image())
                assertThat(massUnit).isEqualTo(MassUnit.GRAMS)
                assertThat(weight).isEqualTo(175.0)
            }
        }
    }

    @Test
    fun `duplicate image tokens in an event keep the last image`() {
        val imageToken = Token.generate<IMAGE>().id
        val firstImage = Image(
            token = imageToken,
            width = 640,
            height = 480,
            tags = listOf("first"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/first.bmp",
        )
        val lastImage = firstImage.copy(
            tags = listOf("last"),
            url = "http://pics.com/last.bmp",
        )
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
            images = listOf(firstImage),
        )

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                images = listOf(firstImage.to1x1Image(), lastImage.to1x1Image()),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            assertThat(dbOption.images.map { it.toWire() }).containsExactly(lastImage.to1x1Image())
        }
    }

    @Test
    fun `sync option without variations`() {
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = "b_fake".toToken(),
            variations = mapOf(),
        )

        assertThat(getOptionVariations(productOption)).isEmpty()
    }

    @Test
    fun `syncing variation works when variation map is not synced yet`() {
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = "b_fake".toToken(),
            variations = mapOf(
                "Color" to "Red",
                "Size" to "S",
                "Material" to "Polyester",
            ),
        )

        assertThat(getOptionVariations(productOption)).containsExactlyInAnyOrder(
            ProductVariation(name = "Color", value_ = "Red", type = ProductVariationType.COLOR),
            ProductVariation(name = "Size", value_ = "S", type = ProductVariationType.SIZE),
            ProductVariation(name = "Material", value_ = "Polyester", type = ProductVariationType.CUSTOM),
        )

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Color", value = "Blue"),
                    ProductOptionEvent.ProductVariation(name = "Style", value = "Casual"),
                ),
            )
        }

        assertThat(getOptionVariations(productOption)).containsExactlyInAnyOrder(
            ProductVariation(name = "Color", value_ = "Blue", type = ProductVariationType.COLOR),
            ProductVariation(name = "Style", value_ = "Casual", type = ProductVariationType.CUSTOM),
        )
    }

    @Test
    fun `syncing variation works when variation map is synced`() {
        val variationMap = mapOf(
            "Color" to listOf("Red", "Blue"),
            "Size" to listOf("S", "M"),
        )
        testSetupHelper.createProductVariationMap(
            productToken = productToken,
            brandToken = brandToken,
            entries = variationMap.entries.map { (name, values) ->
                SimpleProductVariationMapEntry(name = name, values = values)
            },
        )

        val productOptionsAndExpectedVariations = variationMap.getValue("Color")
            .crossProduct(variationMap.getValue("Size"))
            .map { (color, size) ->
                val option = testSetupHelper.createProductOption(
                    productToken = productToken,
                    brandToken = brandToken,
                    variations = mapOf(
                        "Color" to color,
                        "Size" to size,
                    ),
                )
                val expectedVariations = listOf(
                    ProductVariation(name = "Color", value_ = color, type = ProductVariationType.COLOR),
                    ProductVariation(name = "Size", value_ = size, type = ProductVariationType.SIZE),
                )
                option to expectedVariations
            }

        for ((productOption, expectedVariations) in productOptionsAndExpectedVariations) {
            assertThat(getOptionVariations(productOption)).containsExactlyInAnyOrderElementsOf(expectedVariations)
        }

        val newVariationMap = mapOf(
            "Color" to listOf("Blue", "Purple"),
            "Style" to listOf("Casual", "Formal"),
        )
        testSetupHelper.createProductVariationMap(
            productToken = productToken,
            brandToken = brandToken,
            version = 2L,
            entries = newVariationMap.entries.map { (name, values) ->
                SimpleProductVariationMapEntry(name = name, values = values)
            },
        )

        val productOptions = productOptionsAndExpectedVariations.map { it.first }
        val combinations = newVariationMap.getValue("Color").crossProduct(newVariationMap.getValue("Style"))
        val updatedProductOptionsAndExpectedVariations = productOptions.zip(combinations)
            .map { (productOption, colorAndStyle) ->
                val (color, style) = colorAndStyle
                testSetupHelper.updateProductOption(productOption.token) { event ->
                    event.copy(
                        productVariations = listOf(
                            ProductOptionEvent.ProductVariation(name = "Color", value = color),
                            ProductOptionEvent.ProductVariation(name = "Style", value = style),
                        ),
                    )
                }
                val expectedVariations = listOf(
                    ProductVariation(name = "Color", value_ = color, type = ProductVariationType.COLOR),
                    ProductVariation(name = "Style", value_ = style, type = ProductVariationType.CUSTOM),
                )
                productOption to expectedVariations
            }

        for ((productOption, expectedVariations) in updatedProductOptionsAndExpectedVariations) {
            assertThat(getOptionVariations(productOption)).containsExactlyInAnyOrderElementsOf(expectedVariations)
        }
    }

    private fun getOptionVariations(productOption: ProductOptionEvent): List<ProductVariation> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbLayoutProductOptionVariationTable) { variations ->
                addEq(variations.cid.productOptionToken, productOption.token)
            }.list().map { wireAdapter.toWire(it) }
        }
    }

    @Test
    fun `does not update option when no relevant changes detected`() {
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = "b_fake".toToken(),
            brandCode = "SKU123",
        )

        val originalVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!.version
        }

        // Publish event with same data but higher sourceVersion
        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(version = event.version + 1)
        }

        // Version should not change because no relevant fields changed
        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            assertThat(dbOption.version).isEqualTo(originalVersion)
        }
    }

    @Test
    fun `updates option when relevant changes detected`() {
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = "b_fake".toToken(),
            brandCode = "SKU123",
        )

        val originalVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!.version
        }

        // Publish event with changed brandCode
        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                brandCode = "SKU456",
            )
        }

        // Version should change because brandCode changed
        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            assertThat(dbOption.version).isGreaterThan(originalVersion)
            assertThat(dbOption.brandCode).isEqualTo("SKU456")
        }
    }

    @Test
    fun `physical measurements replicate from the event`() {
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
        )

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                physicalMeasurements = Measurements(
                    massUnit = MassUnit.GRAMS,
                    weight = 150.0,
                    distanceUnit = DistanceUnit.CENTIMETERS,
                    length = 15.0,
                    width = 5.0,
                    height = 3.0,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            with(dbOption) {
                assertThat(massUnit).isEqualTo(MassUnit.GRAMS)
                assertThat(weight).isEqualTo(150.0)
                assertThat(distanceUnit).isEqualTo(DistanceUnit.CENTIMETERS)
                assertThat(length).isEqualTo(15.0)
                assertThat(width).isEqualTo(5.0)
                assertThat(height).isEqualTo(3.0)
                assertThat(toWire(wireAdapter).measurements).isEqualTo(
                    Measurements(
                        massUnit = MassUnit.GRAMS,
                        weight = 150.0,
                        distanceUnit = DistanceUnit.CENTIMETERS,
                        length = 15.0,
                        width = 5.0,
                        height = 3.0,
                    ),
                )
            }
        }
    }

    /**
     * The monolith creates a `physical_measurements` row for every option and maps it non-optionally, so
     * `ProductOption.measurements` is never null there. Consumers branch on its presence, so an option with nothing
     * replicated must still wire up a present-but-empty message rather than null.
     */
    @Test
    fun `measurements are present on the wire even when the event carried none`() {
        // The shared fixture defaults `physicalMeasurements`, so this publishes an option that explicitly carries
        // none rather than relying on the default.
        val token = "po_no_measurements".toToken<PRODUCT_OPTION>()
        val seed = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
        )
        eventBus.simulatePublish(seed.copy(token = token, version = 1L, physicalMeasurements = null))

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, token)
            }.uniqueResult()!!
            with(dbOption) {
                assertThat(massUnit).isNull()
                assertThat(weight).isNull()
                assertThat(toWire(wireAdapter).measurements).isEqualTo(Measurements())
            }
        }
    }

    @Test
    fun `a change confined to measurements is not skipped as a no-op`() {
        val productOption = testSetupHelper.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
        )
        val originalVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!.version
        }

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                physicalMeasurements = Measurements(massUnit = MassUnit.POUNDS, weight = 2.0),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            assertThat(dbOption.version).isGreaterThan(originalVersion)
            assertThat(dbOption.massUnit).isEqualTo(MassUnit.POUNDS)
            assertThat(dbOption.weight).isEqualTo(2.0)
        }
    }

    @Test
    fun `name, testers, availability, gtin and tariff code replicate from the event`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                name = OPTION_NAME,
                hasTesters = true,
                brandAvailability = OUT_OF_STOCK,
                globalTradeItemNumber = GlobalTradeItemNumber(GTIN),
                tariffCode = TARIFF_CODE,
            )
        }

        with(wiredOption(productOption.token)) {
            assertThat(name).isEqualTo(OPTION_NAME)
            assertThat(hasTesters).isTrue()
            assertThat(brandAvailability).isEqualTo(OUT_OF_STOCK)
            assertThat(gtin).isEqualTo(GTIN)
            assertThat(tariffCode).isEqualTo(TARIFF_CODE)
        }
    }

    @Test
    fun `case measurements replicate from the event`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(version = event.version + 1, caseMeasurements = CASE_MEASUREMENTS)
        }

        assertThat(wiredOption(productOption.token).caseMeasurements).isEqualTo(CASE_MEASUREMENTS)
    }

    @Test
    fun `case measurements stay null when the event carries none`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)

        assertThat(wiredOption(productOption.token).caseMeasurements).isNull()
    }

    @Test
    fun `created at and stop selling at replicate from the catalog sync data`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    createdAt = OPTION_CREATED_AT,
                    stopSellingAt = OPTION_STOP_SELLING_AT,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, productOption.token)
            }.uniqueResult()!!
            assertThat(dbOption.createdAt?.millis).isEqualTo(OPTION_CREATED_AT.millis)
            assertThat(dbOption.toWire(wireAdapter).stopSellingAt).isEqualTo(OPTION_STOP_SELLING_AT.millis)
        }
    }

    @Test
    fun `the idempotence token replicates from the catalog sync data`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    idempotenceToken = OPTION_IDEMPOTENCE_TOKEN,
                ),
            )
        }

        assertThat(wiredOption(productOption.token).idempotenceToken).isEqualTo(OPTION_IDEMPOTENCE_TOKEN)
    }

    @Test
    fun `the backordered until date replicates from the catalog sync data`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    backorderedUntilDate = OPTION_BACKORDERED_UNTIL_DATE.plusMillis(250),
                ),
            )
        }

        assertThat(wiredOption(productOption.token).backorderedUntilDate)
            .isEqualTo(OPTION_BACKORDERED_UNTIL_DATE.millis)
    }

    @Test
    fun `a republish at the same version fills in the backordered until date`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    backorderedUntilDate = OPTION_BACKORDERED_UNTIL_DATE,
                ),
            )
        }

        assertThat(wiredOption(productOption.token).backorderedUntilDate)
            .isEqualTo(OPTION_BACKORDERED_UNTIL_DATE.millis)
    }

    @Test
    fun `clearing the backordered until date is not skipped as a no-op`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)
        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    backorderedUntilDate = OPTION_BACKORDERED_UNTIL_DATE,
                ),
            )
        }

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(
                version = event.version + 1,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(backorderedUntilDate = null),
            )
        }

        assertThat(wiredOption(productOption.token).backorderedUntilDate).isNull()
    }

    @Test
    fun `a change confined to the option name is not skipped as a no-op`() {
        val productOption = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(version = event.version + 1, name = OPTION_NAME)
        }

        assertThat(wiredOption(productOption.token).name).isEqualTo(OPTION_NAME)
    }

    @Test
    fun `product options are ordered by when they were created`() {
        val optionlessProductToken = testSetupHelper
            .createProductForBrand(brandToken, createProductOption = false)
            .token
        val newerOption = testSetupHelper.createProductOption(
            productToken = optionlessProductToken,
            brandToken = brandToken,
        )
        val olderOption = testSetupHelper.createProductOption(
            productToken = optionlessProductToken,
            brandToken = brandToken,
        )
        testSetupHelper.updateProductOption(olderOption.token) { event ->
            event.copy(
                version = event.version + 1,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    createdAt = clock.currentDateTime().minusDays(1),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, optionlessProductToken)
            }.uniqueResult()!!
            assertThat(dbProduct.nonDeletedOptions.map { it.token })
                .containsExactly(olderOption.token, newerOption.token)
        }
    }

    private fun wiredOption(token: Token<PRODUCT_OPTION>): LayoutProductOption {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.token, token)
            }.uniqueResult()!!.toWire(wireAdapter)
        }
    }
}
