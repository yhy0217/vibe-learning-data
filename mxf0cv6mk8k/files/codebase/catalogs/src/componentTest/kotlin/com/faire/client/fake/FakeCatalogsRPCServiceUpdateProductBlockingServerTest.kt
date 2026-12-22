package com.faire.client.fake

import com.faire.address.Country
import com.faire.api.isIllegalStateException
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductBlockingServer
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductInformationEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toIso8601
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.time.TestClock
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.redOption
import com.faire.product.setTimeForPreorderDates
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedBy
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceUpdateProductBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceUpdateProductBlockingServer: FakeCatalogsRPCServiceUpdateProductBlockingServer

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var replicationBasedProductBuilder: ReplicationBasedProductBuilder

    @Inject
    @field:Named("CatalogRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `updating a product emits product and option events`() {
        val brandToken = Token.generate<BRAND>()

        // First create a product to update with an option
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Product",
            description = "Original description",
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        // Create an initial product option to update
        val existingOption = serviceEventFixture.createProductOption(
            productToken = existingProduct.token,
            brandToken = brandToken,
            brandCode = "original-option",
            globalTradeItemNumber = GlobalTradeItemNumber.createOrThrow("12345670"),
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(
                    name = "Color",
                    value = "Red",
                ),
            ),
        )

        // Store the original tokens to verify they remain the same
        val originalProductToken = existingProduct.token
        val originalOptionToken = existingOption.token

        eventBus.clearAllEvents()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                name = "Updated Product Name",
                description = "Updated product description",
                shortDescription = "Updated short description",
                lifecycleState = Product.LifecycleState.PUBLISHED,
                madeInCountry = Country.CAN.name,
                taxonomyType = TaxonomyType(name = "Updated Taxonomy"),
                makerRelativePosition = 5,
                backorderedUntilDate = null,
                minOrderQuantity = 2,
                unitMultiplier = 1,
                allowSalesWhenOutOfStock = false,
                perStyleMinOrderQuantity = 1,
                images = listOf(
                    Image(
                        type = Image.Type.HERO,
                        url = "https://example.com/updated-image.jpg",
                        altText = "Updated Test Image",
                    ),
                ),
                variationMap = ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            name = "Color",
                            type = ProductVariationType.COLOR,
                            entryValues = listOf(
                                ProductVariationMap.Entry.Value(
                                    value_ = "Blue",
                                ),
                            ),
                        ),
                    ),
                ),
                options = listOf(
                    BrandProductOptionUpdate(
                        token = existingOption.token.id, // Use the existing option token
                        brandCode = "updated-option",
                        gtin = "12345670",
                        backorderedUntilDate = null,
                        hasTesters = true,
                        measurements = Measurements(
                            massUnit = MassUnit.GRAMS,
                            weight = 500.0,
                            distanceUnit = DistanceUnit.CENTIMETERS,
                            length = 10.0,
                            width = 5.0,
                            height = 2.0,
                        ),
                        caseMeasurements = Measurements(
                            massUnit = MassUnit.GRAMS,
                            weight = 1000.0,
                            distanceUnit = DistanceUnit.CENTIMETERS,
                            length = 20.0,
                            width = 10.0,
                            height = 4.0,
                        ),
                        idempotenceToken = "updated-option-idempotence-token",
                        variations = listOf(
                            ProductVariation(
                                name = "Color",
                                value_ = "Blue",
                                type = ProductVariationType.COLOR,
                            ),
                        ),
                        tariffCode = "updated-tariff-code",
                        state = Product.State.FOR_SALE,
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        expectedShipDate = clock.currentDateTime().plusDays(14).setTimeForPreorderDates().millis,
                        expectedShipWindowDays = 3,
                        orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
                        stopSellingAt = null,
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>().build(),
                        prices = listOf(
                            ProductOption.Price(
                                geoConstraint = GeoConstraint(
                                    countryGroup = CountryGroup.EUROPE,
                                    stateOrProvince = null,
                                ),
                                wholesalePrice = FaireMoney(
                                    amountCents = 2000L, // $20.00
                                    currency = "USD",
                                ),
                                retailPrice = FaireMoney(
                                    amountCents = 3000L, // $30.00
                                    currency = "USD",
                                ),
                            ),
                        ),
                        images = listOf(
                            Image(
                                type = Image.Type.HERO,
                                url = "https://example.com/updated-option-image.jpg",
                                altText = "Updated Test Option Image",
                            ),
                        ),
                    ),
                ),
            ),
            source = ProductCreationSource(
                createdBy = CreatedBy.BRAND,
                createdByUserToken = Token.generate<TokenType.USER>().id,
                createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
                createdWithApiPartnerToken = null,
            ),
        )

        val response = catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        // Verify that the product token remains the same
        assertThat(response.product?.token).isEqualTo(originalProductToken.id)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(token).isEqualTo(originalProductToken) // Verify token is preserved
            assertThat(token.id).isEqualTo(response.product?.token)
            assertThat(name).isEqualTo("Updated Product Name")
            assertThat(description).isEqualTo("Updated product description")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(madeInCountry).isEqualTo(Country.CAN)
            assertThat(taxonomyTypeToken).isEqualTo(response.product?.taxonomyType?.token)
            assertThat(minOrderQuantity).isEqualTo(2)
            assertThat(allowSalesWhenOutOfStock).isFalse()
            assertThat(perStyleMinOrderQuantity).isEqualTo(1)

            assertThat(images).hasSize(1)
            assertThat(images[0].type).isEqualTo(Image.Type.HERO)
            assertThat(images[0].url).isEqualTo("https://example.com/updated-image.jpg")
            assertThat(images[0].altText).isEqualTo("Updated Test Image")

            assertThat(extraDataForCatalogSync!!.shortDescription).isEqualTo("Updated short description")
        }

        // Verify that the option token remains the same
        assertThat(response.product?.options?.single()?.token).isEqualTo(originalOptionToken.id)

        // Check that product option event was emitted
        with(eventBus.takeEvents<ProductOptionEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(token).isEqualTo(originalOptionToken) // Verify token is preserved
            assertThat(token.id).isEqualTo(response.product?.options?.first()?.token)
            assertThat(brandCode).isEqualTo("updated-option")
            assertThat(globalTradeItemNumber!!.code).isEqualTo("12345670")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
            assertThat(expectedShipDate?.toIso8601()).isEqualTo(
                clock.currentDateTime().plusDays(14).setTimeForPreorderDates().toIso8601(),
            )
            assertThat(expectedShipWindowDays).isEqualTo(3)
            assertThat(prices).hasSize(1)
            assertThat(prices[0].geoConstraint?.countryGroup).isEqualTo(CountryGroup.EUROPE)
            assertThat(prices[0].geoConstraint?.stateOrProvince).isNull()
            assertThat(prices[0].wholesalePrice?.amountCents).isEqualTo(2000L) // $20.00
            assertThat(prices[0].wholesalePrice?.currency).isEqualTo("USD")
            assertThat(prices[0].retailPrice?.amountCents).isEqualTo(3000L) // $30.00
            assertThat(prices[0].retailPrice?.currency).isEqualTo("USD")
            assertThat(images).hasSize(1)
            assertThat(images[0].type).isEqualTo(Image.Type.HERO)
            assertThat(images[0].url).isEqualTo("https://example.com/updated-option-image.jpg")
            assertThat(images[0].altText).isEqualTo("Updated Test Option Image")
            assertThat(productVariations).hasSize(1)
            assertThat(productVariations[0].name).isEqualTo("Color")
            assertThat(productVariations[0].value).isEqualTo("Blue")
            assertThat(tariffCode).isEqualTo("updated-tariff-code")
            assertThat(caseMeasurements).isNotNull()
            assertThat(caseMeasurements!!.massUnit).isEqualTo(MassUnit.GRAMS)
            assertThat(caseMeasurements!!.weight).isEqualTo(1000.0)
            assertThat(caseMeasurements!!.distanceUnit).isEqualTo(DistanceUnit.CENTIMETERS)
            assertThat(caseMeasurements!!.length).isEqualTo(20.0)
            assertThat(caseMeasurements!!.width).isEqualTo(10.0)
            assertThat(caseMeasurements!!.height).isEqualTo(4.0)
            assertThat(physicalMeasurements).isNotNull()
            assertThat(physicalMeasurements!!.massUnit).isEqualTo(MassUnit.GRAMS)
            assertThat(physicalMeasurements!!.weight).isEqualTo(500.0)
            assertThat(physicalMeasurements!!.distanceUnit).isEqualTo(DistanceUnit.CENTIMETERS)
            assertThat(physicalMeasurements!!.length).isEqualTo(10.0)
            assertThat(physicalMeasurements!!.width).isEqualTo(5.0)
            assertThat(physicalMeasurements!!.height).isEqualTo(2.0)
        }

        with(eventBus.takeEvents<ProductVariationMapEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(existingProduct.token)
            assertThat(entries).hasSize(1)
            assertThat(entries[0].name).isEqualTo("Color")
            assertThat(entries[0].type).isEqualTo(ProductVariationType.COLOR)
            assertThat(entries[0].values).containsExactly(ProductVariationMapEvent.Value("Blue", 0))
        }
    }

    @Test
    fun `updating only product name does not affect other fields`() {
        val brandToken = Token.generate<BRAND>()

        // Create a product with specific values
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            description = "Original Description",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        // Update only the name
        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                name = "Updated Name Only",
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Updated Name Only")
            assertThat(description).isEqualTo("Original Description") // Should remain unchanged
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED) // Should remain unchanged
        }
    }

    @Test
    fun `will throw when request recorder is configured to throw`() {
        requestRecorder.throwException(CatalogsRPCServiceClient::UpdateProduct) {
            throw IllegalStateException("Test exception")
        }

        assertThatCode {
            catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(
                request = UpdateProductRequest(
                    BrandProductUpdate(
                        token = Token.generate<PRODUCT>().id,
                        brandToken = Token.generate<BRAND>().id,
                    ),
                ),
            )
        }.isIllegalStateException().hasMessage("Test exception")
    }

    @Test
    fun `updating non-existent product throws error`() {
        val nonExistentProductToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = nonExistentProductToken.id,
                brandToken = brandToken.id,
                name = "Some Name",
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .build(),
            ),
        )

        assertThatCode {
            catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)
        }.hasMessageContaining("Product $nonExistentProductToken does not exist")
    }

    @Test
    fun `updating only description updates description field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            description = "Original Description",
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                description = "Updated Description",
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::description)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(description).isEqualTo("Updated Description")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT) // Should remain unchanged
        }
    }

    @Test
    fun `updating only shortDescription updates shortDescription field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            shortDescription = "Original Short Description",
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                shortDescription = "Updated Short Description",
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::shortDescription)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(extraDataForCatalogSync!!.shortDescription).isEqualTo("Updated Short Description")
        }
    }

    @Test
    fun `updating only lifecycleState updates lifecycleState field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::lifecycleState)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        }
    }

    @Test
    fun `updating only madeInCountry updates madeInCountry field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            madeInCountry = Country.USA,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                madeInCountry = Country.CAN.name,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::madeInCountry)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(madeInCountry).isEqualTo(Country.CAN)
        }
    }

    @Test
    fun `updating only taxonomyType updates taxonomyType field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                taxonomyType = TaxonomyType(name = "Updated Taxonomy"),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::taxonomyType)
                    .build(),
            ),
        )

        val response = catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(taxonomyTypeToken).isEqualTo(response.product?.taxonomyType?.token)
        }
    }

    @Test
    fun `updating only makerBestSeller updates makerBestSeller field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            makerBestSeller = false,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                makerBestSeller = true,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::makerBestSeller)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(makerBestSeller).isTrue()
        }
    }

    @Test
    fun `updating only unitMultiplier updates unitMultiplier field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            unitMultiplier = 1,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                unitMultiplier = 5,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::unitMultiplier)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(unitMultiplier).isEqualTo(5L)
        }
    }

    @Test
    fun `updating only minOrderQuantity updates minOrderQuantity field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            minOrderQuantity = InventoryQuantity.Quantity.get(1),
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                minOrderQuantity = 10,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::minOrderQuantity)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(minOrderQuantity).isEqualTo(10L)
        }
    }

    @Test
    fun `updating only allowSalesWhenOutOfStock updates allowSalesWhenOutOfStock field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            allowSalesWhenOutOfStock = false,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                allowSalesWhenOutOfStock = true,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::allowSalesWhenOutOfStock)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(allowSalesWhenOutOfStock).isTrue()
        }
    }

    @Test
    fun `updating only images updates images field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            images = listOf(
                Image(
                    type = Image.Type.HERO,
                    url = "https://example.com/original-image.jpg",
                    altText = "Original Image",
                ),
            ),
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                images = listOf(
                    Image(
                        type = Image.Type.HERO,
                        url = "https://example.com/updated-image.jpg",
                        altText = "Updated Image",
                    ),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::images)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Original Name") // Should remain unchanged
            assertThat(images).hasSize(1)
            assertThat(images[0].type).isEqualTo(Image.Type.HERO)
            assertThat(images[0].url).isEqualTo("https://example.com/updated-image.jpg")
            assertThat(images[0].altText).isEqualTo("Updated Image")
        }
    }

    @Test
    fun `nulling out backorderedUntilDate succeeds`() {
        val brandToken = Token.generate<BRAND>()
        val product = replicationBasedProductBuilder
            .addVariations("Color", "red", "green")
            .build(brandToken)

        val backorderDate = clock.currentDateTime().plusDays(30)
        serviceEventFixture.updateProductOption(product.redOption().token!!.toToken()) { event ->
            event.copy(
                state = Product.State.SALES_PAUSED,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    backorderedUntilDate = backorderDate,
                ),
            )
        }
        eventBus.clearEvents<ProductOptionEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = product.token,
                brandToken = brandToken.id,
                options = listOf(
                    BrandProductOptionUpdate(
                        token = product.redOption().token,
                        backorderedUntilDate = null, // Nulling out the backorder date
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::backorderedUntilDate)
                            .build(),
                    ),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::options)
                    .build(),
            ),
        )
        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductOptionEvent>().single()) {
            assertThat(extraDataForCatalogSync).isNotNull() // Should be null after update
            assertThat(extraDataForCatalogSync?.backorderedUntilDate).isNull() // Should be null after update
        }
    }

    @Test
    fun `updating multiple fields with multiple update masks`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Original Name",
            description = "Original Description",
            lifecycleState = Product.LifecycleState.DRAFT,
            madeInCountry = Country.USA,
            makerBestSeller = false,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                name = "Updated Name",
                description = "Updated Description",
                lifecycleState = Product.LifecycleState.PUBLISHED,
                madeInCountry = Country.CAN.name,
                makerBestSeller = true,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .add(BrandProductUpdate::description)
                    .add(BrandProductUpdate::lifecycleState)
                    .add(BrandProductUpdate::madeInCountry)
                    .add(BrandProductUpdate::makerBestSeller)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(name).isEqualTo("Updated Name")
            assertThat(description).isEqualTo("Updated Description")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(madeInCountry).isEqualTo(Country.CAN)
            assertThat(makerBestSeller).isTrue()
        }
    }

    @Test
    fun `updating attributes only updates attributes field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(brandToken = brandToken)
        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        val constrainedAttribute = serviceEventFixture.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val constrainedAttributeValuePlastic = serviceEventFixture.createTaxonomyAttributeValue(
            attributeToken = constrainedAttribute.token,
            value = "Plastic",
        )
        val constrainedAttributeValueWool = serviceEventFixture.createTaxonomyAttributeValue(
            attributeToken = constrainedAttribute.token,
            value = "Wool",
        )
        val textAttribute = serviceEventFixture.createTaxonomyAttribute(
            name = "Pattern",
            type = TaxonomyAttributeType.TEXT,
        )

        // Add Material:Plastic and Pattern:Striped attributes to the product
        val attributesToAdd = listOf(
            ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(
                    token = constrainedAttribute.token.id,
                    type = constrainedAttribute.type,
                ),
                values = listOf(
                    ProductTaxonomyAttributeValue(token = constrainedAttributeValuePlastic.token.id),
                ),
            ),
            ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(
                    token = textAttribute.token.id,
                    type = textAttribute.type,
                ),
                values = listOf(
                    ProductTaxonomyAttributeValue(strValue = "Striped"),
                ),
            ),
        )

        eventBus.clearEvents<ProductEvent>()
        var request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                attributeValues = attributesToAdd,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::attributeValues)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        // Verify that the correct events were emitted
        var events = eventBus.takeEvents<ProductTaxonomyAttributeValueEvent>()
        assertThat(events).hasSize(2)
        assertThat(events)
            .extracting<Token<TAXONOMY_ATTRIBUTE>> { it.taxonomyAttributeToken }
            .containsExactlyInAnyOrder(constrainedAttribute.token, textAttribute.token)
        with(events.single { it.taxonomyAttributeToken == constrainedAttribute.token }) {
            assertThat(taxonomyAttributeValueToken).isEqualTo(constrainedAttributeValuePlastic.token)
            assertThat(intValue).isNull()
            assertThat(strValue).isNull()
            assertThat(deleted).isFalse()
        }
        with(events.single { it.taxonomyAttributeToken == textAttribute.token }) {
            assertThat(taxonomyAttributeValueToken).isNull()
            assertThat(intValue).isNull()
            assertThat(strValue).isEqualTo("Striped")
            assertThat(deleted).isFalse()
        }

        eventBus.clearAllEvents()

        // Now add Material:Wool and remove Pattern:Striped, Material:Plastic
        val updatedAttributes = listOf(
            ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(
                    token = constrainedAttribute.token.id,
                    type = constrainedAttribute.type,
                ),
                values = listOf(
                    ProductTaxonomyAttributeValue(token = constrainedAttributeValueWool.token.id),
                ),
            ),
        )

        request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                attributeValues = updatedAttributes,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::attributeValues)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        events = eventBus.takeEvents<ProductTaxonomyAttributeValueEvent>()
        assertThat(events).hasSize(3)
        assertThat(events)
            .extracting<Token<TAXONOMY_ATTRIBUTE>> { it.taxonomyAttributeToken }
            .containsExactlyInAnyOrder(constrainedAttribute.token, constrainedAttribute.token, textAttribute.token)

        // Check that Material:Plastic is marked deleted and Material:Wool is added
        val materialAttributeValues = events.filter { it.taxonomyAttributeToken == constrainedAttribute.token }
        assertThat(materialAttributeValues).hasSize(2)
        with(materialAttributeValues.single { it.taxonomyAttributeValueToken == constrainedAttributeValuePlastic.token }) {
            assertThat(intValue).isNull()
            assertThat(strValue).isNull()
            assertThat(deleted).isTrue()
        }
        with(materialAttributeValues.single { it.taxonomyAttributeValueToken == constrainedAttributeValueWool.token }) {
            assertThat(intValue).isNull()
            assertThat(strValue).isNull()
            assertThat(deleted).isFalse()
        }

        // Check that Pattern:Striped is marked deleted
        with(events.single { it.taxonomyAttributeToken == textAttribute.token }) {
            assertThat(taxonomyAttributeValueToken).isNull()
            assertThat(intValue).isNull()
            assertThat(strValue).isEqualTo("Striped")
            assertThat(deleted).isTrue()
        }
    }

    @Test
    fun `updating product information only updates product information fields`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(brandToken = brandToken)
        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        // Add a product information field Fabric:100% Cotton
        val request = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                productInformation = listOf(
                    ProductInformation(
                        fieldName = ProductInformation.FieldName.APPAREL_FABRIC_CONTENT,
                        fieldContent = "100% Cotton",
                    ),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::productInformation)
                    .build(),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(request)

        with(eventBus.takeEvents<ProductInformationEvent>().single()) {
            assertThat(fieldName).isEqualTo(ProductInformation.FieldName.APPAREL_FABRIC_CONTENT)
            assertThat(fieldContent).isEqualTo("100% Cotton")
        }

        eventBus.clearAllEvents()

        // Update the existing Fabric field and add a new Care Instructions field
        val updateRequest = UpdateProductRequest(
            product = BrandProductUpdate(
                token = existingProduct.token.id,
                brandToken = brandToken.id,
                productInformation = listOf(
                    ProductInformation(
                        fieldName = ProductInformation.FieldName.APPAREL_FABRIC_CONTENT,
                        fieldContent = "50% Cotton, 50% Polyester",
                    ),
                    ProductInformation(
                        fieldName = ProductInformation.FieldName.APPAREL_CARE_INSTRUCTIONS,
                        fieldContent = "Machine wash cold",
                    ),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::productInformation)
                    .build(),
            ),
        )
        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(updateRequest)
        val events = eventBus.takeEvents<ProductInformationEvent>()
        assertThat(events).hasSize(2)
        with(events.single { it.fieldName == ProductInformation.FieldName.APPAREL_FABRIC_CONTENT }) {
            assertThat(fieldContent).isEqualTo("50% Cotton, 50% Polyester")
        }
        with(events.single { it.fieldName == ProductInformation.FieldName.APPAREL_CARE_INSTRUCTIONS }) {
            assertThat(fieldContent).isEqualTo("Machine wash cold")
        }
    }

    @Test
    fun `updating images with an empty list does not clear existing images`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Product With Images",
            images = listOf(
                Image(
                    type = Image.Type.HERO,
                    url = "https://example.com/original-image.jpg",
                    altText = "Original Image",
                ),
            ),
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        eventBus.clearEvents<ProductEvent>()

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    token = existingProduct.token.id,
                    brandToken = brandToken.id,
                    images = listOf(),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::images)
                        .build(),
                ),
            ),
        )

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(images).hasSize(1)
            assertThat(images[0].url).isEqualTo("https://example.com/original-image.jpg")
        }
    }

    @Test
    fun `updating option measurements with null does not overwrite existing physicalMeasurements`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Product With Option Measurements",
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )

        val existingOption = serviceEventFixture.createProductOption(
            productToken = existingProduct.token,
            brandToken = brandToken,
            measurements = Measurements(
                massUnit = MassUnit.GRAMS,
                weight = 500.0,
                distanceUnit = DistanceUnit.CENTIMETERS,
                length = 10.0,
            ),
        )

        eventBus.clearAllEvents()

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    token = existingProduct.token.id,
                    brandToken = brandToken.id,
                    options = listOf(
                        BrandProductOptionUpdate(
                            token = existingOption.token.id,
                            measurements = null,
                            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                                .add(BrandProductOptionUpdate::measurements)
                                .build(),
                        ),
                    ),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .build(),
                ),
            ),
        )

        with(eventBus.takeEvents<ProductOptionEvent>().single()) {
            assertThat(physicalMeasurements).isNotNull()
            assertThat(physicalMeasurements!!.massUnit).isEqualTo(MassUnit.GRAMS)
            assertThat(physicalMeasurements!!.weight).isEqualTo(500.0)
            assertThat(physicalMeasurements!!.distanceUnit).isEqualTo(DistanceUnit.CENTIMETERS)
            assertThat(physicalMeasurements!!.length).isEqualTo(10.0)
        }
    }
}
