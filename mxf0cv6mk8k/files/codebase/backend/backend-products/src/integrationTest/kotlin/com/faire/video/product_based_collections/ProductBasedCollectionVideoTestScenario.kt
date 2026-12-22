package com.faire.video.product_based_collections

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.images.uploadImage
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.Measurements
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.taxonomy.TaxonomyTypeTestUtils
import com.faire.test.BrandBuilder
import com.faire.users.AnonymousUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.maker_editor.MakerEditorUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionVideoTestScenario(
    val loggedOutUser: AnonymousUserTester,
    val brand: Brand,
    val otherBrand: Brand,
    val brandUser: BrandUserTester,
    val otherBrandUser: BrandUserTester,
    val retailer: RetailerUserTester,
    val makerEditor: MakerEditorUserTester,
    val productEventTemplate: ProductEvent,
    val productOptionEventTemplate: ProductOptionEvent,
) : TestScenario {

    @Singleton
    class Factory @Inject internal constructor(
        private val anonymousUserTesterFactory: AnonymousUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        private val makerEditorUserTesterFactory: MakerEditorUserTester.Factory,
        private val taxonomyTypeTestUtils: TaxonomyTypeTestUtils,
        private val clock: TestClock,
    ) : TestScenarioFactory<ProductBasedCollectionVideoTestScenario>() {
        override fun create(): ProductBasedCollectionVideoTestScenario {
            // Creating brands and users
            val loggedOutUser = anonymousUserTesterFactory.create()
            val brand = brandBuilderProvider.get().setPrimaryCategory(Brand.PrimaryCategory.WOMENS_APPAREL).build()
            val brandUser = brandUserTesterFactory.signUp(brand.token!!)
            val notOwnerBrand = brandBuilderProvider.get().build()
            val notOwnerBrandUser = brandUserTesterFactory.signUp(notOwnerBrand.token!!)
            val retailer = retailerUserTesterFactory.signUp()
            val makerEditor = makerEditorUserTesterFactory.create()

            val image = brandUser.uploadImage()

            // Setup for creating product based collections
            taxonomyTypeTestUtils.createTaxonomyTypeWithName("Fake Taxonomy")
            val productOptionEventTemplate = ProductOptionEvent(
                token = "po_placeholder".toToken(),
                productToken = "p_placeholder".toToken(),
                brandToken = brand.token!!.toToken(),
                version = 0,
                state = Product.State.FOR_SALE,
                name = "s",
                lifecycleState = Product.LifecycleState.PUBLISHED,
                brandCode = "123",
                globalTradeItemNumber = GlobalTradeItemNumber.createOrThrow("12345670"),
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        wholesalePrice = moneyOf(8_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(16_00L, CurrencyUnit.USD),
                    ),
                    ProductOption.Price(
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.CAN),
                        wholesalePrice = moneyOf(12_00L, CurrencyUnit.CAD),
                        retailPrice = moneyOf(24_00L, CurrencyUnit.CAD),
                    ),
                ),
                extraDataForCatalogSync = ProductOptionEvent.ExtraDataForCatalogSync(
                    physicalMeasurements = Measurements(),
                    createdAt = clock.currentDateTime(),
                    brandAvailability = Product.BrandAvailability.IN_STOCK,
                ),
            )
            val productEventTemplate = ProductEvent(
                token = "p_placeholder".toToken(),
                brandToken = brand.token!!.toToken(),
                version = 0,
                createdAt = clock.currentDateTime(),
                name = "Test product",
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                images = listOf(image),
                unitMultiplier = 10L,
                minOrderQuantity = 10L,
                preorderable = false,
                bestImage = image,
                score = 0,
                makerBestSeller = false,
                taxonomyTypeToken = taxonomyTypeTestUtils.fakeTaxonomyType.token!!.toToken(),
                description = "description",
                machineTranslatedEnglishName = "Test product",
                machineTranslatedEnglishDescription = "description",
                madeInCountry = Country.USA,
                hasActiveCustomizations = false,
                firstPurchasableAt = clock.currentDateTime(),
                backorderedUntilDate = null,
                expectedShipDate = null,
                expectedShipWindowDays = null,
                perStyleMinOrderQuantity = 1,
                allowSalesWhenOutOfStock = true,
                customizations = listOf(),
                testerPrices = listOf(),
                nonReturnableReason = null,
                custom = false,
                merchandisingType = Product.MerchandisingType.REGULAR,
                extraDataForCatalogSync = ProductEvent.ExtraDataForCatalogSync(),
            )

            return ProductBasedCollectionVideoTestScenario(
                loggedOutUser = loggedOutUser,
                brand = brand,
                brandUser = brandUser,
                otherBrand = notOwnerBrand,
                otherBrandUser = notOwnerBrandUser,
                retailer = retailer,
                makerEditor = makerEditor,
                productEventTemplate = productEventTemplate,
                productOptionEventTemplate = productOptionEventTemplate,
            )
        }
    }
}
