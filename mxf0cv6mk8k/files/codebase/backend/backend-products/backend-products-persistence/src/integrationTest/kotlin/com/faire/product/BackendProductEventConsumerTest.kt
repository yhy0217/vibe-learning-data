package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.TokenType.BRAND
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
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.geo.GeoConstraint
import com.faire.retailers.internal_service.CreateImagesRequest
import com.faire.retailers.internal_service.UpdateImagesRequest
import com.faire.taxonomy.TaxonomyTypeQueries
import com.faire.taxonomy.TaxonomyTypeTestUtils
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.faire.users.InternalServiceTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule", InternalServiceModule::class)
internal class BackendProductEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var backendProductReplicationEventConsumer: BackendProductReplicationEventConsumer

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var internalServiceTesterFactory: InternalServiceTester.Factory

    @Inject
    private lateinit var taxonomyTypeTestUtils: TaxonomyTypeTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>
    private lateinit var brandUser: BrandUserTester

    @Before
    fun setUp() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
    }

    @Test
    fun `upserting products works correctly`() {
        val brand = brandBuilderProvider.get()
            .setName("A Food And Bevvy Brand")
            .setActive(false)
            .build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        val internalAPICaller = internalServiceTesterFactory.create("catalogs")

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

        val taxonomyTypeToken = transactor.callReplicaReadOnly { session ->
            TaxonomyTypeQueries.getTypeByEnglishNameOrNull(session, "Fake Taxonomy")!!.token
        }

        val productCreatedAt = clock.currentDateTime().minusYears(2)

        val originalProduct = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            name = "some name",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
            createdAt = productCreatedAt,
            taxonomyTypeToken = taxonomyTypeToken,
            minOrderQuantity = InventoryQuantity.Quantity(4L),
            testerPrices = listOf(
                ProductEvent.TesterPrice(0, Country.USA, null, moneyOf(100, CurrencyUnit.USD)),
                ProductEvent.TesterPrice(0, null, CountryGroup.EUROPEAN_UNION, moneyOf(50, CurrencyUnit.EUR)),
            ),
            images = createdImages,
        )

        transactor.callReplicaReadOnly { session ->
            with(ProductQueries.findByToken(session, originalProduct.token)) {
                assertThat(this.brand.token).isEqualTo(brand.token!!.toToken<BRAND>())
                assertThat(getUntranslatedName()).isEqualTo("some name")
                assertThat(createdAt).isEqualTo(productCreatedAt)
                assertThat(orderability.minOrderQuantity).isQuantity(4L)
                assertThat(states.lifecycleState)
                    .isEqualTo(Product.LifecycleState.PUBLISHED)
                assertThat(states.state).isEqualTo(Product.State.FOR_SALE)
                assertThat(testerPrices.map { wireAdapter.toWire(it) }).containsExactlyInAnyOrder(
                    ProductTesterPrice(
                        geoConstraint = GeoConstraint(Country.USA.iso3166alpha3),
                        testerPrice = moneyOf(100, CurrencyUnit.USD),
                    ),
                    ProductTesterPrice(
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                        testerPrice = moneyOf(50, CurrencyUnit.EUR),
                    ),
                )
                assertThat(allTesterPrices).hasSize(testerPrices.size)
                assertThat(images.map { it.token.id }).containsExactlyInAnyOrderElementsOf(createdImages.map { it.token!! })
                assertThat(this.taxonomyTypeToken).isEqualTo(taxonomyTypeToken)
                assertThat(this.taxonomyType).isNotNull()
                assertThat(this.taxonomyType!!.name).isEqualTo("Fake Taxonomy")
            }
        }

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

        serviceEventFixture.updateProduct(originalProduct.token) { event ->
            event.copy(
                name = "New Name",
                createdAt = productCreatedAt,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                state = Product.State.FOR_SALE,
                minOrderQuantity = 10L,
                images = listOf(updatedSecondImage),
                testerPrices = listOf(
                    ProductEvent.TesterPrice(1, Country.USA, null, moneyOf(200, CurrencyUnit.USD)),
                ),
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    deletedTesterPrices = listOf(
                        ProductEvent.TesterPrice(0, Country.CAN, null, moneyOf(400, CurrencyUnit.CAD)),
                    ),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            with(ProductQueries.findByToken(session, originalProduct.token)) {
                assertThat(this.brand.token).isEqualTo(brand.token!!.toToken<BRAND>())
                assertThat(getUntranslatedName()).isEqualTo("New Name")
                assertThat(createdAt).isEqualTo(productCreatedAt) // createdAt is not updatable
                assertThat(orderability.minOrderQuantity).isQuantity(10L)
                assertThat(states.lifecycleState)
                    .isEqualTo(Product.LifecycleState.PUBLISHED)
                assertThat(states.state).isEqualTo(Product.State.FOR_SALE)
                assertThat(allTesterPrices.map { wireAdapter.toWire(it) }).containsExactlyInAnyOrder(
                    ProductTesterPrice(
                        geoConstraint = GeoConstraint(Country.USA.iso3166alpha3),
                        testerPrice = moneyOf(200, CurrencyUnit.USD),
                    ),
                    ProductTesterPrice(
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                        testerPrice = moneyOf(50, CurrencyUnit.EUR),
                    ),
                    ProductTesterPrice(
                        geoConstraint = GeoConstraint(country = Country.CAN.iso3166alpha3),
                        testerPrice = moneyOf(400, CurrencyUnit.CAD),
                    ),
                )
                assertThat(testerPrices.map { wireAdapter.toWire(it) }).containsExactly(
                    ProductTesterPrice(
                        geoConstraint = GeoConstraint(Country.USA.iso3166alpha3),
                        testerPrice = moneyOf(200, CurrencyUnit.USD),
                    ),
                )
                assertThat(images.map { it.token.id }).containsExactly(updatedSecondImage.token!!)
            }
        }
    }

    @Test
    fun `older product event does not overwrite newer replicated product`() {
        val brand = brandBuilderProvider.get().build()
        val originalProduct = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            name = "Original Name",
        )
        val updatedProduct = serviceEventFixture.updateProduct(originalProduct.token) { event ->
            event.copy(name = "Newer Name")
        }
        val staleProduct = originalProduct.copy(name = "Stale Name")
        backendProductReplicationEventConsumer.consumeBatch(listOf(staleProduct))
        assertReplicatedProduct(
            productEvent = updatedProduct,
            expectedName = "Newer Name",
        )
    }

    @Test
    fun `same version product event can update replicated product`() {
        val brand = brandBuilderProvider.get().build()
        val originalProduct = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            name = "Original Name",
        )
        val updatedProduct = serviceEventFixture.updateProduct(originalProduct.token) { event ->
            event.copy(name = "Newer Name")
        }
        val sameVersionProduct = updatedProduct.copy(name = "Same Version Name")
        backendProductReplicationEventConsumer.consumeBatch(listOf(sameVersionProduct))
        assertReplicatedProduct(
            productEvent = sameVersionProduct,
            expectedName = "Same Version Name",
        )
    }

    @Test
    fun `batch with repeated product token applies highest version product event`() {
        val brand = brandBuilderProvider.get().build()
        val originalProduct = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            name = "Original Name",
        )
        val olderProduct = originalProduct.copy(
            version = 2,
            name = "Older Batched Name",
        )
        val newestProduct = originalProduct.copy(
            version = 3,
            name = "Newest Batched Name",
        )
        backendProductReplicationEventConsumer.consumeBatch(listOf(olderProduct, newestProduct))
        assertReplicatedProduct(
            productEvent = newestProduct,
            expectedName = "Newest Batched Name",
        )
    }

    @Test
    fun `taxonomy type id is cleared if the token in the event is null`() {
        val brand = brandBuilderProvider.get().build()
        val taxonomyTypeToken = transactor.callReplicaReadOnly { session ->
            TaxonomyTypeQueries.getTypeByEnglishNameOrNull(session, "Fake Taxonomy")!!.token
        }

        val originalProduct = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            name = "some name",
            taxonomyTypeToken = taxonomyTypeToken,
        )

        transactor.callReplicaReadOnly { session ->
            with(ProductQueries.findByToken(session, originalProduct.token)) {
                assertThat(this.taxonomyTypeToken).isEqualTo(taxonomyTypeToken)
                assertThat(this.taxonomyType).isNotNull()
                assertThat(this.taxonomyType!!.name).isEqualTo("Fake Taxonomy")
            }
        }

        serviceEventFixture.updateProduct(originalProduct.token) { event -> event.copy(taxonomyTypeToken = null) }

        transactor.callReplicaReadOnly { session ->
            with(ProductQueries.findByToken(session, originalProduct.token)) {
                assertThat(this.taxonomyTypeToken).isNull()
                assertThat(this.taxonomyType).isNull()
            }
        }
    }

    private fun assertReplicatedProduct(
        productEvent: ProductEvent,
        expectedName: String,
    ) {
        transactor.callReplicaReadOnly { session ->
            with(ProductQueries.findByToken(session, productEvent.token)) {
                assertThat(getUntranslatedName()).isEqualTo(expectedName)
                assertThat(sourceVersion).isEqualTo(productEvent.version)
            }
        }
    }
}
