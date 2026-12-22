package com.faire.client.fake

import com.faire.api.isIllegalStateException
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalCreateProductBlockingServer
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.createImage
import com.faire.product.GeoSpecificPricing
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import com.faire.address.toGeoConstraint as priceGeoConstraintToGeoConstraint

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceInternalCreateProductBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var geoSpecificPricing: GeoSpecificPricing

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var catalogsRPCServiceInternalCreateProductBlockingServer:
        FakeCatalogsRPCServiceInternalCreateProductBlockingServer

    @Inject
    @field:Named("CatalogRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `creating an internal product emits product event`() {
        val brandToken = Token.generate<BRAND>()
        val taxonomyTypeToken = Token.generate<TAXONOMY_TYPE>()

        val request = InternalCreateProductRequest(
            product = CreateInternalProduct(
                idempotenceToken = "internal-product-idempotence-token",
                name = "Internal Test Product",
                description = "This is an internal test product",
                lifecycleState = Product.LifecycleState.PUBLISHED,
                taxonomyTypeToken = taxonomyTypeToken.id,
                unitMultiplier = 2,
                minOrderQuantity = 5,
            ),
            brandToken = brandToken.id,
        )

        val response = catalogsRPCServiceInternalCreateProductBlockingServer.InternalCreateProduct(request)

        assertThat(response.product).isNotNull()
        assertThat(response.product!!.token).isNotNull()
        assertThat(response.product!!.name).isEqualTo("Internal Test Product")
        assertThat(response.product!!.description).isEqualTo("This is an internal test product")
        assertThat(response.product!!.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(token.id).isEqualTo(response.product?.token)
            assertThat(name).isEqualTo("Internal Test Product")
            assertThat(description).isEqualTo("This is an internal test product")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(taxonomyTypeToken.id).isEqualTo(taxonomyTypeToken.id)
            assertThat(unitMultiplier).isEqualTo(2L)
            assertThat(minOrderQuantity).isEqualTo(5L)
        }
    }

    @Test
    fun `creating an internal product with minimal fields works`() {
        val brandToken = Token.generate<BRAND>()

        val request = InternalCreateProductRequest(
            product = CreateInternalProduct(
                name = "Minimal Internal Product",
            ),
            brandToken = brandToken.id,
        )

        val response = catalogsRPCServiceInternalCreateProductBlockingServer.InternalCreateProduct(request)

        assertThat(response.product).isNotNull()
        assertThat(response.product!!.token).isNotBlank()
        assertThat(response.product!!.name).isEqualTo("Minimal Internal Product")
    }

    @Test
    fun `creating an internal product with all optional fields works`() {
        val brandToken = Token.generate<BRAND>()
        val taxonomyTypeToken = Token.generate<TAXONOMY_TYPE>()

        val request = InternalCreateProductRequest(
            product = CreateInternalProduct(
                idempotenceToken = "full-internal-product-token",
                name = "Full Internal Product",
                description = "Complete internal product description",
                lifecycleState = Product.LifecycleState.DRAFT,
                taxonomyTypeToken = taxonomyTypeToken.id,
                unitMultiplier = 10,
                minOrderQuantity = 25,
            ),
            brandToken = brandToken.id,
        )

        val response = catalogsRPCServiceInternalCreateProductBlockingServer.InternalCreateProduct(request)

        assertThat(response.product).isNotNull()
        with(response.product!!) {
            assertThat(token).isNotBlank()
            assertThat(name).isEqualTo("Full Internal Product")
            assertThat(description).isEqualTo("Complete internal product description")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
        }

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Full Internal Product")
            assertThat(description).isEqualTo("Complete internal product description")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
            assertThat(taxonomyTypeToken.id).isEqualTo(taxonomyTypeToken.id)
            assertThat(unitMultiplier).isEqualTo(10L)
            assertThat(minOrderQuantity).isEqualTo(25L)
        }
    }

    @Test
    fun `will throw when request recorder is configured to throw`() {
        requestRecorder.throwException(CatalogsRPCServiceClient::InternalCreateProduct) {
            throw IllegalStateException("Internal create product test exception")
        }

        assertThatCode {
            catalogsRPCServiceInternalCreateProductBlockingServer.InternalCreateProduct(
                request = InternalCreateProductRequest(
                    product = CreateInternalProduct(
                        name = "Test Product",
                    ),
                    brandToken = Token.generate<BRAND>().id,
                ),
            )
        }.isIllegalStateException().hasMessage("Internal create product test exception")
    }

    @Test
    fun `request recorder captures the request`() {
        val brandToken = Token.generate<BRAND>()
        val request = InternalCreateProductRequest(
            product = CreateInternalProduct(
                name = "Recorded Product",
            ),
            brandToken = brandToken.id,
        )

        catalogsRPCServiceInternalCreateProductBlockingServer.InternalCreateProduct(request)

        val recordedRequests = requestRecorder.takeRequests(CatalogsRPCServiceClient::InternalCreateProduct)
        assertThat(recordedRequests).hasSize(1)
        assertThat(recordedRequests[0]).isEqualTo(request)
    }

    @Test
    fun `creating an internal product with images sets images on the product`() {
        val brandToken = Token.generate<BRAND>()
        val imageEvent = serviceEventFixture.createImage(Image(url = "https://example.com/product.jpg"))

        catalogsRPCServiceInternalCreateProductBlockingServer.InternalCreateProduct(
            InternalCreateProductRequest(
                product = CreateInternalProduct(
                    name = "Product With Images",
                    imageTokens = listOf(imageEvent.token.id),
                ),
                brandToken = brandToken.id,
            ),
        )

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(images).hasSize(1)
            assertThat(images[0].url).isEqualTo("https://example.com/product.jpg")
        }
    }

    @Test
    fun `creating an internal product with options emits option events`() {
        val brandToken = Token.generate<BRAND>()

        catalogsRPCServiceInternalCreateProductBlockingServer.InternalCreateProduct(
            InternalCreateProductRequest(
                product = CreateInternalProduct(
                    name = "Product With Options",
                    options = listOf(
                        CreateInternalProductOption(
                            idempotenceToken = "option-1",
                            variations = listOf(
                                InternalProductOption.Variation(name = "Color", value_ = "Red"),
                            ),
                            prices = listOf(
                                InternalProductOption.Price(
                                    wholesalePrice = FaireMoney(amountCents = 1000L, currency = "USD"),
                                    retailPrice = FaireMoney(amountCents = 2000L, currency = "USD"),
                                ),
                            ),
                            sku = "RED-001",
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                        ),
                    ),
                ),
                brandToken = brandToken.id,
            ),
        )

        eventBus.takeEvents<ProductEvent>()
        with(eventBus.takeEvents<ProductOptionEvent>().last()) {
            assertThat(productVariations).hasSize(1)
            assertThat(productVariations[0].name).isEqualTo("Color")
            assertThat(productVariations[0].value).isEqualTo("Red")
            assertThat(prices).hasSize(1)
            assertThat(prices[0].wholesalePrice?.amountCents).isEqualTo(1000L)
            assertThat(prices[0].retailPrice?.amountCents).isEqualTo(2000L)
            assertThat(brandCode).isEqualTo("RED-001")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        }
    }

    @Test
    fun `option prices are created with geo constraints derived from currency`() {
        val brandToken = Token.generate<BRAND>()

        catalogsRPCServiceInternalCreateProductBlockingServer.InternalCreateProduct(
            InternalCreateProductRequest(
                product = CreateInternalProduct(
                    name = "Product With Geo Prices",
                    options = listOf(
                        CreateInternalProductOption(
                            idempotenceToken = "option-1",
                            prices = listOf(
                                InternalProductOption.Price(
                                    wholesalePrice = FaireMoney(amountCents = 1000L, currency = "USD"),
                                    retailPrice = FaireMoney(amountCents = 2000L, currency = "USD"),
                                ),
                            ),
                        ),
                    ),
                ),
                brandToken = brandToken.id,
            ),
        )

        eventBus.takeEvents<ProductEvent>()
        with(eventBus.takeEvents<ProductOptionEvent>().last()) {
            assertThat(prices).hasSize(1)
            assertThat(prices[0].geoConstraint)
                .isEqualTo(
                    geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnit(CurrencyUnit.USD)
                        ?.priceGeoConstraintToGeoConstraint(),
                )
        }
    }
}
