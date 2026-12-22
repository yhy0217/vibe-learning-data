package com.faire.layout_compiler.product_tiles.producers

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.brands.BrandEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.enrichment.products.producers.ProductPromoPricesProducer
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductPromoPricesProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandProductPromoPriceCalculatorFactory: BrandProductPromoPriceCalculator.Factory

    @Inject
    private lateinit var productPromoPricesProducer: ProductPromoPricesProducer

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(initialProductCount = 0)
    }

    @Test
    fun `checks if product promo is set`() {
        val usaRetailerUser = retailerUserTesterFactory.create(country = Country.USA)

        val product = testSetupHelper.createProductForBrand(brand.token, name = "product 1", createProductOption = false)
        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = product.brandToken,
            prices =
            listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(13_00L, CurrencyUnit.USD),
                    retailPrice = moneyOf(26_00L, CurrencyUnit.USD),
                ),
            ),
        )

        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            type = BrandPromoCollection.Type.PRODUCT,
            startAt = clock.currentDateTime(),
            endAt = null,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    productToken = product.token,
                    discountBps = 40_00L,
                ),
            ),
        )

        val productPricingData = option.prices.map { price ->
            ProductPromoPricesProducer.ProductPricingData(
                productToken = product.token,
                brandToken = product.brandToken,
                minOptionWholesalePrice = price.wholesalePrice,
                minOptionRetailPrice = price.retailPrice,
                minOptionBrandCode = option.brandCode,
            )
        }

        val productPromoData = ProductData(brandToken = brand.token, productToken = product.token, testerPrice = null)
        val calculator = usaRetailerUser.inSession {
            brandProductPromoPriceCalculatorFactory.createForProducts(
                products = setOf(productPromoData),
                retailerToken = usaRetailerUser.token,
            )
        }

        val promoPrice = usaRetailerUser.inSession {
            productPromoPricesProducer.produces(
                productPricingData = productPricingData,
                calculator = calculator,
                promoProductData = setOf(productPromoData),
                currencyUnit = USD,
            ).values.single()
        }

        with(promoPrice) {
            assertThat(minOptionWholesalePrice).isEqualToUSD(13_00L)
            assertThat(minOptionRetailPrice).isEqualToUSD(26_00L)
        }

        with(promoPrice.itemPromoPrice!!) {
            assertThat(discountBps).isEqualTo(40_00L)
            assertThat(discountedItemPrice).isEqualToUSD(7_80L) // 13 * 60%
            assertThat(discountAmount).isEqualToUSD(5_20L)
            assertThat(originalItemPrice).isEqualToUSD(13_00L)
        }
    }
}
