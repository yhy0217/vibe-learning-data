package com.faire.catalogs.replication

import com.faire.address.Country
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductImageJoin
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionImageJoin
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.perftest.SqlRecorder
import com.faire.catalogs.products.perftest.SqlRecorderModule
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.entity_version.images.ImageParentBumpingDurationMetric
import com.faire.entity_version.images.ImageParentBumpingSkippedMetric
import com.faire.entity_version.images.ImageParentVersionBumpConfig
import com.faire.images.ImageEvent
import com.faire.images.createImage
import com.faire.images.updateImage
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ImageEventConsumerTest {
    @MiskTestModule
    private val module = ImageEventConsumerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var sqlRecorder: SqlRecorder

    @Inject
    private lateinit var imageParentVersionBumpConfig: ImageParentVersionBumpConfig

    @Test
    fun `upsert works correctly`() {
        serviceEventFixture.createImage(
            image = Image(
                token = "i_fake",
                url = "https://example.com/foo.jpg",
                sequence = 2,
                width = 11,
                height = 22,
                type = Image.Type.DARK_TILE,
                tags = listOf("dark", "tile"),
            ),
            ownerUserToken = null,
        )

        val createdImage = transactor.callPrimaryReadOnly { session ->
            val dbImage = ImageQueries.findByToken(session, "i_fake")
            assertThat(dbImage.originalUrl).isEqualTo("https://example.com/foo.jpg")
            assertThat(dbImage.ownerUserToken).isNull()
            wireAdapter.toWire(dbImage)
        }
        with(createdImage) {
            assertThat(url).isEqualTo("https://example.com/foo.jpg")
            assertThat(sequence).isEqualTo(2)
            assertThat(width).isEqualTo(11)
            assertThat(height).isEqualTo(22)
            assertThat(tags).containsExactlyInAnyOrder("dark", "tile")
            assertThat(type).isEqualTo(Image.Type.DARK_TILE)
        }

        serviceEventFixture.updateImage(createdImage.token!!.toToken()) { ev ->
            ev.copy(
                url = "https://example.com/bar.jpg",
                originalUrl = "https://example.com/foo.jpg",
                width = 22,
                height = 22,
                sequence = 3,
                tags = setOf("dark"),
                type = Image.Type.HERO,
                ownerUserToken = "u_owner".toToken(),
            )
        }

        val updatedWithNewTagsImage = transactor.callPrimaryReadOnly { session ->
            val dbImage = ImageQueries.findByToken(session, createdImage.token!!)
            assertThat(dbImage.originalUrl).isEqualTo("https://example.com/foo.jpg")
            assertThat(dbImage.ownerUserToken?.id).isEqualTo("u_owner")
            wireAdapter.toWire(dbImage)
        }
        with(updatedWithNewTagsImage) {
            assertThat(token).isEqualTo(createdImage.token)
            assertThat(url).isEqualTo("https://example.com/bar.jpg")
            assertThat(sequence).isEqualTo(3)
            assertThat(width).isEqualTo(22)
            assertThat(height).isEqualTo(22)
            assertThat(tags).containsExactlyInAnyOrder("dark")
            assertThat(type).isEqualTo(Image.Type.HERO)
        }

        serviceEventFixture.updateImage(createdImage.token!!.toToken()) { ev ->
            ev.copy(tags = setOf())
        }

        val updatedDeletingTagsImage = transactor.callPrimaryReadOnly { session ->
            val dbImage = ImageQueries.findByToken(session, createdImage.token!!)
            wireAdapter.toWire(dbImage)
        }
        with(updatedDeletingTagsImage) {
            assertThat(token).isEqualTo(createdImage.token)
            assertThat(tags).isEmpty()
        }
    }

    @Test
    fun `publish batch works`() {
        val image = ImageEvent(
            token = "i_fake".toToken(),
            version = 0,
            url = "https://example.com/foo.jpg",
            originalUrl = null,
            sequence = 2,
            width = 11,
            height = 22,
            type = Image.Type.DARK_TILE,
            tags = setOf("dark", "tile"),
            ownerUserToken = null,
        )
        eventBus.simulatePublishBatch(
            listOf(
                image.copy(token = "i_first".toToken()),
                image.copy(token = "i_second".toToken()),
                image.copy(token = "i_third".toToken()),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbImages = ImageQueries.findByTokens(
                session = session,
                tokens = listOf("i_first", "i_second", "i_third", "i_fourth").map { it.toToken() },
            )
            assertThat(dbImages.map { it.token.id }).containsExactlyInAnyOrder("i_first", "i_second", "i_third")
        }

        eventBus.simulatePublishBatch(
            listOf(
                image.copy(token = "i_first".toToken(), version = 3),
                image.copy(token = "i_second".toToken(), version = 3),
                image.copy(token = "i_third".toToken(), version = 3),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbImages = ImageQueries.findByTokens(
                session = session,
                tokens = listOf("i_first", "i_second", "i_third", "i_fourth").map { it.toToken() },
            )
            assertThat(dbImages.map { it.token.id }).containsExactlyInAnyOrder("i_first", "i_second", "i_third")
            assertThat(dbImages.map { it.sourceVersion }).containsExactlyInAnyOrder(3, 3, 3)
        }
    }

    @Test
    fun `can consume event when an image has multiple parents`() {
        val usaPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            wholesalePrice = moneyOf(20_00L, USD),
            retailPrice = moneyOf(40_00L, USD),
        )

        val image = Image(
            Token.generate<IMAGE>().id,
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "https://example.com/bar.jpg",
        )
        serviceEventFixture.createImage(image)

        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        name = "foo",
                        variations = listOf(ProductVariation("size", "S")),
                        prices = listOf(usaPrice),
                        brandCode = "SKU123",
                        measurements = Measurements(),
                        images = listOf(image),
                    ),
                    ProductOption(
                        name = "bar",
                        variations = listOf(ProductVariation("size", "M")),
                        prices = listOf(usaPrice),
                        brandCode = "SKU124",
                        measurements = Measurements(),
                    ),
                ),
            )
            .build(brand)
            .toBrandProductUpdate()

        val option = product.options.single { it.brandCode == "SKU123" }
        val anotherOption = product.options.single { it.brandCode == "SKU124" }

        val brandUser = brandUserTesterFactory.signUp(brand)

        brandUser.updateProduct(
            product.copy(
                updateMask = FieldMaskBuilder.build(BrandProductUpdate::options),
                options = listOf(
                    option.copy(
                        updateMask = FieldMaskBuilder.build(BrandProductOptionUpdate::images),
                        images = listOf(image),
                    ),
                    anotherOption.copy(
                        updateMask = FieldMaskBuilder.build(BrandProductOptionUpdate::images),
                        images = listOf(image),
                    ),
                ),
            ),
        )

        val createdImage = transactor.callPrimaryReadOnly { session ->
            val dbImage = ImageQueries.findByToken(session, image.token!!.toToken())
            assertThat(dbImage.ownerUserToken).isNull()
            wireAdapter.toWire(dbImage)
        }

        eventBus.simulatePublish(
            ImageEvent(
                token = createdImage.token!!.toToken(),
                version = 10,
                url = "https://example.com/bar.jpg",
                originalUrl = "https://example.com/foo.jpg",
                width = 22,
                height = 22,
                sequence = 3,
                tags = setOf("hero", "dark"),
                type = Image.Type.HERO,
                ownerUserToken = "u_owner".toToken(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbImage = ImageQueries.findByToken(session, createdImage.token!!)
            assertThat(dbImage.ownerUserToken?.id).isEqualTo("u_owner")
            wireAdapter.toWire(dbImage)
        }
    }

    @Test
    fun `consuming an event for a product image bumps the product`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = "https://example.com/product.jpg")))
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        val productVersion = findProductVersion(productToken)
        advanceClockSoParentBumpsChangeUpdatedAt()
        publishImageUpdate(product.images.single().token!!.toToken())

        assertThat(findProductVersion(productToken)).isGreaterThan(productVersion)
    }

    @Test
    fun `consuming an event for an option image bumps the option and its product but not sibling options`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    buildOption(
                        brandCode = "SKU123",
                        size = "S",
                        images = listOf(Image(type = Image.Type.PRODUCT, url = "https://example.com/option.jpg")),
                    ),
                    buildOption(brandCode = "SKU124", size = "M"),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val option = product.options.single { it.brandCode == "SKU123" }
        val optionToken = option.token!!.toToken<PRODUCT_OPTION>()
        val siblingOptionToken = product.options.single { it.brandCode == "SKU124" }.token!!.toToken<PRODUCT_OPTION>()

        val productVersion = findProductVersion(productToken)
        val optionVersion = findOptionVersion(optionToken)
        val siblingOptionVersion = findOptionVersion(siblingOptionToken)
        advanceClockSoParentBumpsChangeUpdatedAt()
        publishImageUpdate(option.images.single().token!!.toToken())

        assertThat(findOptionVersion(optionToken)).isGreaterThan(optionVersion)
        assertThat(findProductVersion(productToken)).isGreaterThan(productVersion)
        assertThat(findOptionVersion(siblingOptionToken)).isEqualTo(siblingOptionVersion)
    }

    @Test
    fun `consuming an event for an image shared by a product and one option bumps both but not siblings`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setProductOptions(listOf(buildOption(brandCode = "SKU123", size = "S"), buildOption("SKU124", "M")))
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single { it.brandCode == "SKU123" }.token!!.toToken<PRODUCT_OPTION>()
        val siblingOptionToken = product.options.single { it.brandCode == "SKU124" }.token!!.toToken<PRODUCT_OPTION>()
        val imageToken = createImage()
        transactor.callPrimary { session ->
            DbCatalogProductImageJoin.syncImageTokens(session, productToken, listOf(imageToken))
            DbCatalogProductOptionImageJoin.syncImageTokens(session, optionToken, listOf(imageToken))
        }

        val productVersion = findProductVersion(productToken)
        val optionVersion = findOptionVersion(optionToken)
        val siblingOptionVersion = findOptionVersion(siblingOptionToken)
        advanceClockSoParentBumpsChangeUpdatedAt()
        publishImageUpdate(imageToken)

        assertThat(findProductVersion(productToken)).isGreaterThan(productVersion)
        assertThat(findOptionVersion(optionToken)).isGreaterThan(optionVersion)
        assertThat(findOptionVersion(siblingOptionToken)).isEqualTo(siblingOptionVersion)
    }

    @Test
    fun `consuming an event for an image shared by two products bumps both but not unlinked products`() {
        val brand = serviceEventFixture.createBrand()
        val buildProductToken = { productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>() }
        val linkedProductTokens = listOf(buildProductToken(), buildProductToken())
        val unlinkedProductToken = buildProductToken()
        val imageToken = createImage()
        transactor.callPrimary { session ->
            for (productToken in linkedProductTokens) {
                DbCatalogProductImageJoin.syncImageTokens(session, productToken, listOf(imageToken))
            }
        }

        val productVersions = (linkedProductTokens + unlinkedProductToken).associateWith { findProductVersion(it) }
        advanceClockSoParentBumpsChangeUpdatedAt()
        publishImageUpdate(imageToken)

        for (productToken in linkedProductTokens) {
            assertThat(findProductVersion(productToken)).isGreaterThan(productVersions.getValue(productToken))
        }
        assertThat(findProductVersion(unlinkedProductToken)).isEqualTo(productVersions.getValue(unlinkedProductToken))
    }

    @Test
    fun `consuming the first event for an image a product already links bumps the product`() {
        val brand = serviceEventFixture.createBrand()
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        val imageToken = Token.generate<IMAGE>()
        transactor.callPrimary { session ->
            DbCatalogProductImageJoin.syncImageTokens(session, productToken, listOf(imageToken))
        }

        val productVersion = findProductVersion(productToken)
        advanceClockSoParentBumpsChangeUpdatedAt()
        publishImageUpdate(imageToken)

        assertThat(findProductVersion(productToken)).isGreaterThan(productVersion)
    }

    @Test
    fun `consuming a batch bumps the parents of every image in it`() {
        val brand = serviceEventFixture.createBrand()
        val products = List(2) { index ->
            productBuilderProvider.get()
                .setImages(listOf(productImage("https://example.com/product-$index.jpg")))
                .build(brand)
        }
        val productTokens = products.map { it.token!!.toToken<PRODUCT>() }

        val productVersions = productTokens.associateWith { findProductVersion(it) }
        advanceClockSoParentBumpsChangeUpdatedAt()
        RecordedMetrics.clear()
        eventBus.simulatePublishBatch(products.map { imageUpdate(it.images.single().token!!.toToken()) })

        for (productToken in productTokens) {
            assertThat(findProductVersion(productToken)).isGreaterThan(productVersions.getValue(productToken))
        }
        assertThatMetric(ImageParentBumpingDurationMetric)
            .withLabels(ImageParentBumpingDurationMetric.Labels.BATCHED withValue true)
            .hasCountOf(1L)
        assertThatMetric(ImageParentBumpingDurationMetric)
            .withLabels(ImageParentBumpingDurationMetric.Labels.BATCHED withValue false)
            .recordedNoMetrics()
        assertThatMetric(ImageParentBumpingSkippedMetric).recordedNoMetrics()
    }

    @Test
    fun `consuming a repeat of an applied event does not look up or bump the image's parents`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setImages(listOf(productImage("https://example.com/product.jpg")))
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val imageEvent = imageUpdate(product.images.single().token!!.toToken())
        eventBus.simulatePublish(imageEvent)

        val productVersion = findProductVersion(productToken)
        advanceClockSoParentBumpsChangeUpdatedAt()
        val report = sqlRecorder.recordOnCurrentThread { eventBus.simulatePublish(imageEvent) }

        assertThat(findProductVersion(productToken)).isEqualTo(productVersion)
        assertThat(report.count("select products")).isEqualTo(0)
        assertThat(report.count("select product_options")).isEqualTo(0)
    }

    @Test
    fun `consuming a batch bumps only the parents of images it changed`() {
        val brand = serviceEventFixture.createBrand()
        val buildProductWithImage = { url: String ->
            productBuilderProvider.get().setImages(listOf(productImage(url))).build(brand)
        }
        val unchangedProduct = buildProductWithImage("https://example.com/unchanged.jpg")
        val changedProduct = buildProductWithImage("https://example.com/changed.jpg")
        val unchangedProductToken = unchangedProduct.token!!.toToken<PRODUCT>()
        val changedProductToken = changedProduct.token!!.toToken<PRODUCT>()
        val unchangedImageEvent = imageUpdate(unchangedProduct.images.single().token!!.toToken())
        val changedImageEvent = imageUpdate(changedProduct.images.single().token!!.toToken())
        eventBus.simulatePublishBatch(listOf(unchangedImageEvent, changedImageEvent))

        val unchangedProductVersion = findProductVersion(unchangedProductToken)
        val changedProductVersion = findProductVersion(changedProductToken)
        advanceClockSoParentBumpsChangeUpdatedAt()
        eventBus.simulatePublishBatch(
            listOf(
                unchangedImageEvent.copy(version = unchangedImageEvent.version + 1),
                changedImageEvent.copy(version = changedImageEvent.version + 1, sequence = 1),
            ),
        )

        assertThat(findProductVersion(unchangedProductToken)).isEqualTo(unchangedProductVersion)
        assertThat(findProductVersion(changedProductToken)).isGreaterThan(changedProductVersion)
    }

    @Test
    fun `consuming an event while the caller skips image parent lookups does not bump the product`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setImages(listOf(productImage("https://example.com/product.jpg")))
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        val productVersion = findProductVersion(productToken)
        advanceClockSoParentBumpsChangeUpdatedAt()
        RecordedMetrics.clear()
        imageParentVersionBumpConfig.skipImageParentLookupsForInBandOperation(shouldSkip = true) {
            publishImageUpdate(product.images.single().token!!.toToken())
        }

        assertThat(findProductVersion(productToken)).isEqualTo(productVersion)
        assertThatMetric(ImageParentBumpingDurationMetric)
            .withAnyLabels()
            .recordedNoMetrics()
        assertThatMetric(ImageParentBumpingSkippedMetric).hasCountOf(1)
    }

    @Test
    fun `consuming a batch looks up the parents of all its images at once`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setImages(List(3) { productImage("https://example.com/product-$it.jpg") })
            .setProductOptions(
                listOf(
                    buildOption(
                        brandCode = "SKU123",
                        size = "S",
                        images = List(2) { productImage("https://example.com/option-$it.jpg") },
                    ),
                    buildOption(brandCode = "SKU124", size = "M"),
                ),
            )
            .build(brand)
        val imageTokens = (product.images + product.options.flatMap { it.images }).map { it.token!!.toToken<IMAGE>() }

        val report = sqlRecorder.recordOnCurrentThread {
            eventBus.simulatePublishBatch(imageTokens.map { imageUpdate(it) })
        }

        assertThat(report.count("select product_options")).isEqualTo(1)
        assertThat(report.count("select products")).isEqualTo(2)
    }

    private fun createImage(): Token<IMAGE> {
        val imageToken = Token.generate<IMAGE>()
        serviceEventFixture.createImage(Image(token = imageToken.id, url = "https://example.com/$imageToken.jpg"))
        return imageToken
    }

    private fun productImage(url: String): Image = Image(type = Image.Type.PRODUCT, url = url)

    private fun buildOption(brandCode: String, size: String, images: List<Image> = listOf()): ProductOption {
        return ProductOption(
            name = size,
            variations = listOf(ProductVariation("size", size)),
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(40_00L, USD),
                ),
            ),
            brandCode = brandCode,
            measurements = Measurements(),
            images = images,
        )
    }

    private fun advanceClockSoParentBumpsChangeUpdatedAt() {
        clock.advance(1, TimeUnit.MINUTES)
    }

    private fun publishImageUpdate(imageToken: Token<IMAGE>) {
        eventBus.simulatePublish(imageUpdate(imageToken))
    }

    private fun imageUpdate(imageToken: Token<IMAGE>): ImageEvent {
        return ImageEvent(
            token = imageToken,
            version = 10,
            url = "https://example.com/updated.jpg",
            originalUrl = null,
            width = 22,
            height = 22,
            sequence = 0,
            tags = setOf(),
            type = Image.Type.PRODUCT,
            ownerUserToken = null,
        )
    }

    private fun findProductVersion(productToken: Token<PRODUCT>): Long {
        return transactor.callPrimaryReadOnly { session -> ProductQueries.findByToken(session, productToken).version }
    }

    private fun findOptionVersion(optionToken: Token<PRODUCT_OPTION>): Long {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByToken(session, optionToken).version
        }
    }
}

private object ImageEventConsumerTestModule : ReusableTestModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(SqlRecorderModule)
    }
}
