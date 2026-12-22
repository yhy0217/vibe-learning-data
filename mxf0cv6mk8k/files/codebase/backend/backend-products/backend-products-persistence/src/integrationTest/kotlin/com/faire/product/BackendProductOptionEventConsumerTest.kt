package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.images.createImages
import com.faire.images.toImage
import com.faire.images.updateImages
import com.faire.internal_service.InternalServiceModule
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.Measurements
import com.faire.retailers.internal_service.CreateImagesRequest
import com.faire.retailers.internal_service.UpdateImagesRequest
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.faire.users.InternalServiceTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule", InternalServiceModule::class)
internal class BackendProductOptionEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer: FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var internalServiceTesterFactory: InternalServiceTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var productToken: Token<PRODUCT>

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)

        // TODO(FD-237723): Remove once existing Product is not needed.
        productToken = serviceEventFixture.createProduct(brandToken = brand.token!!.toToken()).token
    }

    @Test
    fun `upsert product options works`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val internalAPICaller = internalServiceTesterFactory.create("catalogs")

        val usaPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
            retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
        )

        val eurPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
            wholesalePrice = moneyOf(15_00L, CurrencyUnit.EUR),
            retailPrice = moneyOf(30_00L, CurrencyUnit.EUR),
        )

        val firstImage = CreateImagesRequest.ImageCreate(
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/first.bmp",
            ownerUserToken = brandUser.userToken,
            idempotenceToken = "first",
        )

        val secondImage = CreateImagesRequest.ImageCreate(
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://pics.com/second.bmp",
            ownerUserToken = brandUser.userToken,
            idempotenceToken = "second",
        )
        // Catalogs always RPCs to create images before creating a product option, so we simulate that call.
        val createdImages = internalAPICaller.createImages(
            CreateImagesRequest(imageCreates = listOf(firstImage, secondImage)),
        ).images.map { it.toImage() }
        assertThat(createdImages).hasSize(2)

        serviceEventFixture.createProductOption(
            optionToken = optionToken,
            productToken = productToken,
            name = "foo",
            prices = listOf(usaPrice, eurPrice),
            brandCode = "SKU123",
            globalTradeItemNumber = GlobalTradeItemNumber.createOrThrow("12345670"),
            createdAt = clock.currentDateTime().plusDays(24),
            measurements = Measurements(),
            images = createdImages,
            idempotenceToken = "idempotenceToken123",
        )

        transactor.callReplicaReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            with(dbOption) {
                assertThat(getUntranslatedName()).isEqualTo("foo")
                assertThat(createdAt).isEqualTo(clock.currentDateTime().plusDays(24))
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(states.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
                assertThat(states.state).isEqualTo(Product.State.FOR_SALE)
                assertThat(brandCode).isEqualTo("SKU123")
                assertThat(globalTradeItemNumber?.code).isEqualTo("12345670")
                assertThat(idempotenceToken).isEqualTo("idempotenceToken123")
                assertThat(orderability.orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
                assertThat(orderability.expectedShipDate).isNull()
                assertThat(orderability.expectedShipWindowDays).isNull()
                assertThat(physicalMeasurements.weight).isNull()
                assertThat(caseMeasurements).isNull()
                assertThat(pricesIncludingDeleted.map { wireAdapter.toWire(it) })
                    .containsExactlyInAnyOrder(usaPrice, eurPrice)
                assertThat(prices.map { wireAdapter.toWire(it) }).containsExactlyInAnyOrder(usaPrice, eurPrice)
                assertThat(images.map { it.token.id }).containsExactlyInAnyOrderElementsOf(createdImages.map { it.token!! })
            }
        }

        val gbrPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = Country.GBR.iso3166alpha3),
            wholesalePrice = moneyOf(10_00L, CurrencyUnit.GBP),
            retailPrice = moneyOf(20_00L, CurrencyUnit.GBP),
        )
        val newEurPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
            wholesalePrice = moneyOf(16_00L, CurrencyUnit.EUR),
            retailPrice = moneyOf(32_00L, CurrencyUnit.EUR),
        )

        val updatedSecondImage = internalAPICaller.updateImages(
            UpdateImagesRequest(
                imageUpdates = listOf(
                    UpdateImagesRequest.ImageUpdate(
                        token = createdImages[1].token,
                        sequence = createdImages[1].sequence,
                        tags = listOf("Product", "hot", "warm"),
                        type = Image.Type.PRODUCT,
                    ),
                ),
            ),
        ).images.single().toImage()

        val shipDate = clock.currentDateTime().plusDays(3)
        val shipWindowDays = 10

        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
                state = Product.State.SALES_PAUSED,
                brandCode = "SKU234",
                globalTradeItemNumber = GlobalTradeItemNumber.createOrThrow("23456785"),
                expectedShipDate = shipDate,
                expectedShipWindowDays = shipWindowDays,
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                prices = listOf(gbrPrice),
                images = listOf(updatedSecondImage),
                deletedPrices = listOf(newEurPrice, usaPrice),
                caseMeasurements = Measurements(weight = 66.0),
                physicalMeasurements = Measurements(weight = 33.0),
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    idempotenceToken = "SKU234",
                    // todo(felipe.oliveira): remove this field after the PR that adds it to the top-level ProductOptionEvent
                    //  is deployed across all services.
                    physicalMeasurements = Measurements(weight = 33.0),
                    caseMeasurements = Measurements(weight = 66.0),
                    createdAt = clock.currentDateTime(),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)

            with(dbOption) {
                assertThat(getUntranslatedName()).isEqualTo("foo")
                assertThat(createdAt).isEqualTo(clock.currentDateTime().plusDays(24)) // createdAt is not updatable
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(states.lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
                assertThat(states.state).isEqualTo(Product.State.SALES_PAUSED)
                assertThat(brandCode).isEqualTo("SKU234")
                assertThat(globalTradeItemNumber?.code).isEqualTo("23456785")
                assertThat(idempotenceToken).isEqualTo("SKU234")
                assertThat(orderability.orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
                assertThat(orderability.expectedShipDate).isEqualTo(shipDate)
                assertThat(orderability.expectedShipWindowDays).isEqualTo(shipWindowDays)
                assertThat(physicalMeasurements.weight!!.weightValue).isEqualTo(33.0)
                assertThat(caseMeasurements!!.weight!!.weightValue).isEqualTo(66.0)
                assertThat(pricesIncludingDeleted.map { wireAdapter.toWire(it) })
                    .containsExactlyInAnyOrder(gbrPrice, newEurPrice, usaPrice)
                assertThat(prices.map { wireAdapter.toWire(it) }).containsExactly(gbrPrice)
                assertThat(images.map { it.token.id }).containsExactly(updatedSecondImage.token!!)
            }
        }

        // Particular case for updating already existing case measurements
        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(
                caseMeasurements = Measurements(weight = 99.0),
                // todo(felipe.oliveira): remove this field after the PR that adds it to the top-level ProductOptionEvent
                //  is deployed across all services.
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    caseMeasurements = Measurements(weight = 99.0),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            assertThat(dbOption.caseMeasurements!!.weight!!.weightValue).isEqualTo(99.0)
        }
    }

    @Test
    fun `upsert product variations via product option works`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val internalAPICaller = internalServiceTesterFactory.create("catalogs")

        val usaPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
            retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
        )

        val image = CreateImagesRequest.ImageCreate(
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/first.bmp",
            ownerUserToken = brandUser.userToken,
            idempotenceToken = "first",
        )

        // Catalogs always RPCs to create images before creating a product option, so we simulate that call.
        val createdImage = internalAPICaller.createImages(
            CreateImagesRequest(imageCreates = listOf(image)),
        ).images.single().toImage()
        assertThat(createdImage.url).isEqualTo(image.url)

        serviceEventFixture.createProductOption(
            optionToken = optionToken,
            productToken = productToken,
            name = "foo",
            prices = listOf(usaPrice),
            brandCode = "SKU123",
            globalTradeItemNumber = GlobalTradeItemNumber.createOrThrow("12345670"),
            createdAt = clock.currentDateTime().plusDays(24),
            measurements = Measurements(),
            images = listOf(createdImage),
            productVariations = listOf(
                ProductOptionEvent.ProductVariation("size", "S"),
                ProductOptionEvent.ProductVariation("color", "red"),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            with(dbOption) {
                assertThat(getUntranslatedName()).isEqualTo("foo")
                assertThat(createdAt).isEqualTo(clock.currentDateTime().plusDays(24))
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(states.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
                assertThat(states.state).isEqualTo(Product.State.FOR_SALE)
                assertThat(brandCode).isEqualTo("SKU123")
                val variations = getVariationNamesAndValues()
                assertThat(variations["size"]).isEqualTo("S")
                assertThat(variations["color"]).isEqualTo("red")
            }
        }

        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
                state = Product.State.SALES_PAUSED,
                brandCode = "SKU234",
                globalTradeItemNumber = GlobalTradeItemNumber.createOrThrow("23456785"),
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation("size", "S"),
                    ProductOptionEvent.ProductVariation("color", "blue"),
                ),
                physicalMeasurements = Measurements(weight = 33.0),
                caseMeasurements = Measurements(weight = 66.0),
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    idempotenceToken = "SKU234",
                    createdAt = clock.currentDateTime(),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)

            with(dbOption) {
                assertThat(getUntranslatedName()).isEqualTo("foo")
                assertThat(createdAt).isEqualTo(clock.currentDateTime().plusDays(24)) // createdAt is not updatable
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(states.lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
                assertThat(states.state).isEqualTo(Product.State.SALES_PAUSED)
                assertThat(brandCode).isEqualTo("SKU234")
                val variations = getVariationNamesAndValues()
                assertThat(variations["size"]).isEqualTo("S")
                assertThat(variations["color"]).isEqualTo("blue")
            }
        }
    }

    @Test
    fun `inserting a product option when the product does not exist fetches the product`() {
        val missingProductToken = "p_abcdef".toToken<PRODUCT>()

        // Create the product in the service event fixture. This populates the fake for fetching products.
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductEventPayload(
            brandToken = brand.token!!.toToken(),
            productToken = missingProductToken,
        )

        val optionToken = Token.generate<PRODUCT_OPTION>()
        val internalAPICaller = internalServiceTesterFactory.create("catalogs")

        val usaPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
            retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
        )

        val firstImage = CreateImagesRequest.ImageCreate(
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/first.bmp",
            ownerUserToken = brandUser.userToken,
            idempotenceToken = "first",
        )

        // Catalogs always RPCs to create images before creating a product option, so we simulate that call.
        val createdImages = internalAPICaller.createImages(
            CreateImagesRequest(imageCreates = listOf(firstImage)),
        ).images.map { it.toImage() }
        assertThat(createdImages).hasSize(1)

        serviceEventFixture.createProductOption(
            optionToken = optionToken,
            productToken = missingProductToken,
            name = "foo",
            prices = listOf(usaPrice),
            brandCode = "SKU123",
            globalTradeItemNumber = GlobalTradeItemNumber.createOrThrow("12345670"),
            createdAt = clock.currentDateTime().plusDays(24),
            measurements = Measurements(),
            images = createdImages,
            idempotenceToken = "idempotenceToken123",
        )

        transactor.callReplicaReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            with(dbOption) {
                assertThat(getUntranslatedName()).isEqualTo("foo")
                assertThat(createdAt).isEqualTo(clock.currentDateTime().plusDays(24))
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(states.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
                assertThat(states.state).isEqualTo(Product.State.FOR_SALE)
                assertThat(brandCode).isEqualTo("SKU123")
                assertThat(globalTradeItemNumber?.code).isEqualTo("12345670")
                assertThat(idempotenceToken).isEqualTo("idempotenceToken123")
                assertThat(orderability.orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
                assertThat(orderability.expectedShipDate).isNull()
                assertThat(orderability.expectedShipWindowDays).isNull()
                assertThat(physicalMeasurements.weight).isNull()
                assertThat(caseMeasurements).isNull()
                assertThat(pricesIncludingDeleted.map { wireAdapter.toWire(it) })
                    .singleElement()
                    .isEqualTo(usaPrice)
                assertThat(prices.map { wireAdapter.toWire(it) })
                    .singleElement()
                    .isEqualTo(usaPrice)
                assertThat(images.map { it.token.id }).containsExactlyInAnyOrderElementsOf(createdImages.map { it.token!! })
            }
        }
    }
}
