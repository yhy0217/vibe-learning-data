package com.faire.catalogs.products

import com.faire.address.Country.USA
import com.faire.brands.BrandEvent
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.event.ServiceEventFixture
import com.faire.core.money.moneyOf
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UserRole
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.DistanceUnit.CENTIMETERS
import com.faire.proto.measurements.MassUnit.GRAMS
import com.faire.proto.measurements.Measurements
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD

internal class BatchUpdateTestScenario(
    val brandUserTester: BrandUserTester,
    val brand: BrandEvent,
    val products: List<Product>,
    val adminUser: AdminUserTester,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val serviceEventFixture: ServiceEventFixture,
    ) : TestScenarioFactory<BatchUpdateTestScenario>() {
        override fun create(): BatchUpdateTestScenario {
            val brand = brandBuilderProvider.get().build()
            val brandUser = brandUserTesterFactory.signUp(brand)
            val adminUser = adminUserTesterFactory.create(
                additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
            )

            val fakeTaxonomyType = serviceEventFixture.fakeTaxonomyType()

            val products = listOf(
                brandUser.buildDefaultProduct(fakeTaxonomyType),
                brandUser.buildDefaultProduct(fakeTaxonomyType),
                brandUser.buildDefaultProduct(fakeTaxonomyType),
                brandUser.buildDefaultProduct(fakeTaxonomyType),
            )

            return BatchUpdateTestScenario(brandUser, brand, products, adminUser)
        }

        private fun BrandUserTester.buildDefaultProduct(taxonomyType: TaxonomyType, numberOfOptions: Int = 1): Product {
            val myOptions = mutableListOf<ProductOption>()
            repeat(numberOfOptions) {
                myOptions.add(
                    ProductOption(
                        variations = listOf(ProductVariation(name = "Color", value_ = "White")),
                        brandCode = "DEFAULT_BRAND_CODE",
                        measurements = Measurements(GRAMS, 1.0, CENTIMETERS, 1.0, 1.0, 1.0),
                        availableUnits = 1L,
                        prices = listOf(
                            ProductOption.Price(
                                geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                                retailPrice = moneyOf(2_00L, USD),
                                wholesalePrice = moneyOf(1_00L, USD),
                            ),
                        ),
                        tariffCode = "123456",
                        lifecycleState = PUBLISHED,
                        state = FOR_SALE,
                    ),
                )
            }
            return createProduct(
                Product(
                    brandToken = brandToken,
                    madeInCountry = "VAT",
                    taxonomyType = taxonomyType,
                    allowSalesWhenOutOfStock = false,
                    minOrderQuantity = 1L,
                    name = "Default Name",
                    description = "Default Description",
                    unitMultiplier = 1L,
                    variationMap = ProductVariationMap(
                        entries = listOf(ProductVariationMap.Entry(name = "Color", values = listOf("White"))),
                    ),
                    options = myOptions,
                    productInformation = listOf(ProductInformation(APPAREL_FABRIC_CONTENT, "100% Cotton")),
                    lifecycleState = PUBLISHED,
                    state = FOR_SALE,
                    images = listOf(uploadImage()),
                ),
            ).product!!
        }
    }
}
