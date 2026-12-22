package com.faire.client.fake

import com.faire.address.Country
import com.faire.api.isIllegalStateException
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceCreateProductBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductBlockingServer
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCustomization
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.getProductCustomizationsByProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toIso8601
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.time.TestClock
import com.faire.product.setTimeForPreorderDates
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedBy
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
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
internal class FakeCatalogsRpcServiceCreateProductBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var catalogsRPCServiceCreateProductBlockingServer: FakeCatalogsRPCServiceCreateProductBlockingServer

    @Inject
    private lateinit var catalogsRPCServiceUpdateProductBlockingServer: FakeCatalogsRPCServiceUpdateProductBlockingServer

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    @field:Named("CatalogRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `creating a product emits product and option events`() {
        val brandToken = Token.generate<BRAND>()

        val request = CreateProductRequest(
            product = BrandProductUpdate(
                brandToken = brandToken.id,
                idempotenceToken = "product-idempotence-token",
                name = "Test Product",
                description = "This is a test product",
                shortDescription = "This is a test product",
                lifecycleState = Product.LifecycleState.PUBLISHED,
                madeInCountry = Country.USA.name,
                taxonomyType = TaxonomyType(name = "Test Taxonomy"),
                makerRelativePosition = 0,
                backorderedUntilDate = null,
                minOrderQuantity = 1,
                unitMultiplier = 1,
                allowSalesWhenOutOfStock = true,
                images = listOf(
                    Image(
                        type = Image.Type.HERO,
                        url = "https://example.com/image.jpg",
                        altText = "Test Image",
                    ),
                ),
                options = listOf(
                    BrandProductOptionUpdate(
                        brandCode = "test-option",
                        gtin = "12312312312302",
                        backorderedUntilDate = null,
                        hasTesters = false,
                        measurements = Measurements(
                            massUnit = MassUnit.KILOGRAMS,
                            weight = 1000.0,
                            distanceUnit = DistanceUnit.INCHES,
                            length = 1.0,
                            width = 1.0,
                            height = 1.0,
                        ),
                        caseMeasurements = Measurements(
                            massUnit = MassUnit.KILOGRAMS,
                            weight = 2000.0,
                            distanceUnit = DistanceUnit.INCHES,
                            length = 2.0,
                            width = 2.0,
                            height = 2.0,
                        ),
                        idempotenceToken = "option-idempotence-token",
                        variations = listOf(
                            ProductVariation(
                                name = "Size",
                                value_ = "Small",
                                type = ProductVariationType.SIZE,
                            ),
                        ),
                        tariffCode = "no-tariff-code",
                        state = Product.State.FOR_SALE,
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        expectedShipDate = clock.currentDateTime().plusDays(30).setTimeForPreorderDates().millis,
                        expectedShipWindowDays = 1,
                        orderabilityType = ProductOption.OrderabilityType.PREORDER,
                        stopSellingAt = null,
                        prices = listOf(
                            ProductOption.Price(
                                geoConstraint = GeoConstraint(
                                    countryGroup = CountryGroup.NORTH_AMERICA,
                                    stateOrProvince = null,
                                ),
                                wholesalePrice = FaireMoney(
                                    amountCents = 1000L, // $10.00
                                    currency = "USD",
                                ),
                                retailPrice = FaireMoney(
                                    amountCents = 1500L, // $15.00
                                    currency = "USD",
                                ),
                            ),
                        ),
                        images = listOf(
                            Image(
                                type = Image.Type.HERO,
                                url = "https://example.com/option-image.jpg",
                                altText = "Test Option Image",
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

        val response = catalogsRPCServiceCreateProductBlockingServer.CreateProduct(request)

        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(token.id).isEqualTo(response.product?.token)
            assertThat(name).isEqualTo("Test Product")
            assertThat(description).isEqualTo("This is a test product")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(madeInCountry).isEqualTo(Country.USA)
            assertThat(taxonomyTypeToken).isEqualTo(response.product?.taxonomyType?.token)
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)

            assertThat(images).hasSize(1)
            assertThat(images[0].type).isEqualTo(Image.Type.HERO)
            assertThat(images[0].url).isEqualTo("https://example.com/image.jpg")
            assertThat(images[0].altText).isEqualTo("Test Image")

            val extraData = extraDataForCatalogSync!!
            assertThat(extraData.idempotenceToken).isEqualTo("product-idempotence-token")
            assertThat(extraData.shortDescription).isEqualTo("This is a test product")
        }

        // we will get multiple product option events because we fake the async creation of images
        // which will trigger a version bump for each option
        with(eventBus.takeEvents<ProductOptionEvent>().last()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(token.id).isEqualTo(response.product?.options?.first()?.token)
            assertThat(brandCode).isEqualTo("test-option")
            assertThat(globalTradeItemNumber!!.code).isEqualTo("12312312312302")
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
            assertThat(expectedShipDate?.toIso8601()).isEqualTo(
                clock.currentDateTime().plusDays(30).setTimeForPreorderDates().toIso8601(),
            )
            assertThat(expectedShipWindowDays).isEqualTo(1)
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
            assertThat(prices).hasSize(1)
            assertThat(prices[0].geoConstraint?.countryGroup).isEqualTo(CountryGroup.NORTH_AMERICA)
            assertThat(prices[0].geoConstraint?.stateOrProvince).isNull()
            assertThat(prices[0].wholesalePrice?.amountCents).isEqualTo(1000L) // $10.00
            assertThat(prices[0].wholesalePrice?.currency).isEqualTo("USD")
            assertThat(prices[0].retailPrice?.amountCents).isEqualTo(1500L) // $15.00
            assertThat(prices[0].retailPrice?.currency).isEqualTo("USD")
            assertThat(images).hasSize(1)
            assertThat(images[0].type).isEqualTo(Image.Type.HERO)
            assertThat(images[0].url).isEqualTo("https://example.com/option-image.jpg")
            assertThat(images[0].altText).isEqualTo("Test Option Image")
            assertThat(productVariations).hasSize(1)
            assertThat(productVariations[0].name).isEqualTo("Size")
            assertThat(productVariations[0].value).isEqualTo("Small")
            assertThat(tariffCode).isEqualTo("no-tariff-code")
            assertThat(caseMeasurements).isNotNull()
            assertThat(caseMeasurements!!.massUnit).isEqualTo(MassUnit.KILOGRAMS)
            assertThat(caseMeasurements!!.weight).isEqualTo(2000.0)
            assertThat(caseMeasurements!!.distanceUnit).isEqualTo(DistanceUnit.INCHES)
            assertThat(caseMeasurements!!.length).isEqualTo(2.0)
            assertThat(caseMeasurements!!.width).isEqualTo(2.0)
            assertThat(caseMeasurements!!.height).isEqualTo(2.0)
            assertThat(physicalMeasurements).isNotNull()
            assertThat(physicalMeasurements!!.massUnit).isEqualTo(MassUnit.KILOGRAMS)
            assertThat(physicalMeasurements!!.weight).isEqualTo(1000.0)
            assertThat(physicalMeasurements!!.distanceUnit).isEqualTo(DistanceUnit.INCHES)
            assertThat(physicalMeasurements!!.length).isEqualTo(1.0)
            assertThat(physicalMeasurements!!.width).isEqualTo(1.0)
            assertThat(physicalMeasurements!!.height).isEqualTo(1.0)
            assertThat(extraDataForCatalogSync!!.stopSellingAt).isNull()
        }
    }

    @Test
    fun `will throw when request recorder is configured to throw`() {
        requestRecorder.throwException(CatalogsRPCServiceClient::CreateProduct) {
            throw IllegalStateException("Test exception")
        }

        assertThatCode {
            catalogsRPCServiceCreateProductBlockingServer.CreateProduct(
                request = CreateProductRequest(
                    BrandProductUpdate(
                        brandToken = Token.generate<BRAND>().id,
                    ),
                ),
            )
        }.isIllegalStateException().hasMessage("Test exception")
    }

    @Test
    fun `a customizationsV2 write stores the charge on the first active field and zero on the rest`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Product",
            lifecycleState = Product.LifecycleState.DRAFT,
        )
        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )
        val charge = FaireMoney(amountCents = 5_00L, currency = "USD")

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    token = existingProduct.token.id,
                    brandToken = brandToken.id,
                    customizationsV2 = ProductCustomizationsV2(
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                                additionalCharge = charge,
                            ),
                        ),
                        customizations = listOf(
                            ProductCustomizationV2(
                                type = CustomizationType.TEXT,
                                active = true,
                                fieldName = "Field",
                            ),
                            ProductCustomizationV2(
                                type = CustomizationType.LIST,
                                active = true,
                                fieldName = "Field",
                            ),
                            ProductCustomizationV2(
                                type = CustomizationType.IMAGE,
                                active = true,
                                fieldName = "Field",
                            ),
                        ),
                    ),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::customizations)
                        .build(),
                ),
            ),
        )

        val storedChargesByType = serviceEventFixture.getProductCustomizationsByProduct(existingProduct.token)
            .associate { it.type to it.additionalChargeAmount.single().chargeAmount }
        assertThat(storedChargesByType).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                CustomizationType.TEXT to charge,
                CustomizationType.LIST to charge.copy(amountCents = 0L),
                CustomizationType.IMAGE to charge.copy(amountCents = 0L),
            ),
        )
    }

    @Test
    fun `a customizationsV2 write deactivates an omitted existing TEXT field`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Product",
            lifecycleState = Product.LifecycleState.DRAFT,
        )
        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )
        val keptCustomization = serviceEventFixture.createProductCustomization(
            productToken = existingProduct.token,
            brandToken = brandToken,
            type = CustomizationType.TEXT,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity.Zero,
            instructions = "",
            retailerInputMaxChars = 255L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
            fieldName = "Kept",
            orderIndex = 0,
        )
        val omittedCustomization = serviceEventFixture.createProductCustomization(
            productToken = existingProduct.token,
            brandToken = brandToken,
            type = CustomizationType.TEXT,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity.Zero,
            instructions = "",
            retailerInputMaxChars = 255L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
            fieldName = "Omitted",
            orderIndex = 1,
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    token = existingProduct.token.id,
                    brandToken = brandToken.id,
                    customizationsV2 = ProductCustomizationsV2(
                        customizations = listOf(
                            ProductCustomizationV2(
                                token = keptCustomization.token.id,
                                type = CustomizationType.TEXT,
                                active = true,
                                fieldName = "Kept",
                            ),
                        ),
                    ),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::customizations)
                        .build(),
                ),
            ),
        )

        val storedCustomizations = serviceEventFixture.getProductCustomizationsByProduct(existingProduct.token)
            .associateBy { it.token }
        assertThat(storedCustomizations[keptCustomization.token]?.active).isTrue()
        assertThat(storedCustomizations[omittedCustomization.token]?.active).isFalse()
    }
}
