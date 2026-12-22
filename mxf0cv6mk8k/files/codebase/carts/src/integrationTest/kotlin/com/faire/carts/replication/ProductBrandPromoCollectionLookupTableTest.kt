package com.faire.carts.replication

import com.faire.brand.promos.BrandPromoEvent
import com.faire.brand.promos.ProductBrandPromoCollectionLookupTable
import com.faire.brand.promos.ProductData
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.proto.data.BrandPromoCollection.State.CANCELED
import com.faire.proto.data.BrandPromoCollection.State.EXPIRED
import com.faire.proto.data.BrandPromoCollection.Type.PRODUCT
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS
import java.util.concurrent.TimeUnit.MINUTES

@TagProductArea(ProductArea.BRAND_PROMOS)
@MiskTest(startService = true)
internal class ProductBrandPromoCollectionLookupTableTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productBrandPromoCollectionLookupTable: ProductBrandPromoCollectionLookupTable

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `multiple brands and products are correctly surfaced`() {
        val brandToken1 = Token.generate<BRAND>()
        val brand1 = testSetupHelper.createBrand(brandToken1)
        val productToken11 = Token.generate<PRODUCT>()
        val productToken12 = Token.generate<PRODUCT>()
        val product11 = testSetupHelper.publishProduct(productToken11, brand1.token)
        val product12 = testSetupHelper.publishProduct(productToken12, brand1.token)

        val brandToken2 = Token.generate<BRAND>()
        val brand2 = testSetupHelper.createBrand(brandToken2)
        val productToken21 = Token.generate<PRODUCT>()
        val productToken22 = Token.generate<PRODUCT>()
        val productToken23 = Token.generate<PRODUCT>()
        val product21 = testSetupHelper.publishProduct(productToken21, brand2.token)
        val product22 = testSetupHelper.publishProduct(productToken22, brand2.token)
        val product23 = testSetupHelper.publishProduct(productToken23, brand2.token)

        val brand1PromoEndAt = clock.currentDateTime().plusDays(2)
        val brand1Promo = testSetupHelper.createBrandPromoCollection(
            brand1.token,
            type = PRODUCT,
            startAt = clock.currentDateTime(),
            endAt = brand1PromoEndAt,
            childPromos = listOf(productToken11, productToken12).mapIndexed { i, productToken ->
                BrandPromoEvent(
                    token = "bp_brand1product${i + 1}".toToken(),
                    productToken = productToken,
                    freeShipping = false,
                    discountCents = null,
                    discountBps = 50_00L,
                    minimumCents = 0L,
                    countries = setOf(),
                    countryGroups = setOf(),
                    orderIndex = 0,
                    currency = USD,
                    discountAmounts = listOf(),
                )
            },
        )

        // Create tiered promo that should be ignored since it's not a product promo
        testSetupHelper.createBrandPromoCollection(
            brand2.token,
            type = TIERED,
            startAt = clock.currentDateTime(),
            endAt = clock.currentDateTime().plusMonths(2),
            childPromos = listOf(
                BrandPromoEvent(
                    token = "bp_tieredpromo".toToken(),
                    productToken = null,
                    freeShipping = false,
                    discountCents = null,
                    discountBps = 10_00L,
                    minimumCents = 5_00L,
                    countries = setOf(),
                    countryGroups = setOf(),
                    orderIndex = 0,
                    currency = USD,
                    discountAmounts = listOf(),
                ),
            ),
        )

        val brand2PromoEndAt = clock.currentDateTime().plusDays(4)

        val brand2Product1Promo = testSetupHelper.createProductBrandPromo(
            product21.token,
            brand2.token,
            code = "BRAND2PRODUCT1",
            discountBps = 45_00L,
            endAt = brand2PromoEndAt,
        )

        val brand2Product2Promo = testSetupHelper.createProductBrandPromo(
            product22.token,
            brand2.token,
            code = "BRAND2PRODUCT2",
            discountBps = 30_00L,
            startAt = clock.currentDateTime(),
            endAt = brand2PromoEndAt,
        )

        val productData = setOf(
            ProductData(brand1.token, product11.token, testerPrice = moneyOf(0, USD)),
            ProductData(brand1.token, product12.token, testerPrice = moneyOf(0, USD)),
            ProductData(brand2.token, product21.token, testerPrice = moneyOf(0, USD)),
            ProductData(brand2.token, product22.token, testerPrice = moneyOf(0, USD)),
            ProductData(brand2.token, product23.token, testerPrice = moneyOf(0, USD)),
        )

        val results = productBrandPromoCollectionLookupTable.getActivePromosForProducts(productData)

        with(results.getValue(product11.token)) {
            val productPromo = brand1Promo.brandPromos.single { it.productToken == product11.token }
            assertThat(promoToken).isEqualTo(productPromo.token)
            assertThat(promoCollectionToken).isEqualTo(brand1Promo.token)
        }

        with(results.getValue(product12.token)) {
            val productPromo = brand1Promo.brandPromos.single { it.productToken == product12.token }
            assertThat(promoToken).isEqualTo(productPromo.token)
            assertThat(promoCollectionToken).isEqualTo(brand1Promo.token)
        }

        with(results.getValue(product21.token)) {
            assertThat(promoToken).isEqualTo(brand2Product1Promo.brandPromos.single().token)
            assertThat(promoCollectionToken).isEqualTo(brand2Product1Promo.token)
        }

        with(results.getValue(product22.token)) {
            assertThat(promoToken).isEqualTo(brand2Product2Promo.brandPromos.single().token)
            assertThat(promoCollectionToken).isEqualTo(brand2Product2Promo.token)
        }

        // Tiered promos are not returned
        assertThat(results[product23.token]).isNull()

        // Advance clock so brand1Promo expires

        clock.setNow(brand1PromoEndAt.plusMinutes(10))

        with(productBrandPromoCollectionLookupTable.getActivePromosForProducts(productData)) {
            assertThat(this[product11.token]).isNull()
            assertThat(this[product12.token]).isNull()

            assertThat(getValue(product21.token).promoToken).isEqualTo(brand2Product1Promo.brandPromos.single().token)
            assertThat(getValue(product21.token).promoCollectionToken).isEqualTo(brand2Product1Promo.token)

            assertThat(getValue(product22.token).promoToken).isEqualTo(brand2Product2Promo.brandPromos.single().token)
            assertThat(getValue(product22.token).promoCollectionToken).isEqualTo(brand2Product2Promo.token)

            assertThat(this[product23.token]).isNull()
        }

        // Advance clock so brand2Product1Promo and brand2Product2Promo are about to expire but not expired

        clock.setNow(brand2PromoEndAt)

        with(productBrandPromoCollectionLookupTable.getActivePromosForProducts(productData)) {
            assertThat(this[product11.token]).isNull()
            assertThat(this[product12.token]).isNull()

            assertThat(getValue(product21.token).promoToken).isEqualTo(brand2Product1Promo.brandPromos.single().token)
            assertThat(getValue(product21.token).promoCollectionToken).isEqualTo(brand2Product1Promo.token)

            assertThat(getValue(product22.token).promoToken).isEqualTo(brand2Product2Promo.brandPromos.single().token)
            assertThat(getValue(product22.token).promoCollectionToken).isEqualTo(brand2Product2Promo.token)

            assertThat(this[product23.token]).isNull()
        }

        // Advance clock so all promos expire

        clock.advance(10, DAYS)

        assertThat(productBrandPromoCollectionLookupTable.getActivePromosForProducts(productData)).isEmpty()
    }

    @Test
    fun `promo collection lifecycle events cause invalidation of brand's promo collections`() {
        val brandToken1 = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(brandToken1)
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val product1 = testSetupHelper.publishProduct(productToken1, brand.token)
        val product2 = testSetupHelper.publishProduct(productToken2, brand.token)

        val productPromo1 = testSetupHelper.createProductBrandPromo(
            product1.token,
            brand.token,
            code = "PRODUCT1",
            endAt = clock.currentDateTime().plusDays(2),
        )

        val productPromo2 = testSetupHelper.createProductBrandPromo(
            product2.token,
            brand.token,
            code = "PRODUCT2",
            endAt = null,
        )

        val productData = setOf(
            ProductData(brand.token, product1.token, testerPrice = moneyOf(0, USD)),
            ProductData(brand.token, product2.token, testerPrice = moneyOf(0, USD)),
        )

        with(productBrandPromoCollectionLookupTable.getActivePromosForProducts(productData)) {
            assertThat(getValue(product1.token).promoToken).isEqualTo(productPromo1.brandPromos.single().token)
            assertThat(getValue(product1.token).promoCollectionToken).isEqualTo(productPromo1.token)
            assertThat(getValue(product2.token).promoToken).isEqualTo(productPromo2.brandPromos.single().token)
            assertThat(getValue(product2.token).promoCollectionToken).isEqualTo(productPromo2.token)
        }

        clock.advance(2, DAYS)
        clock.advance(1, MINUTES)

        // productPromo1 has expired and will not be returned even though its state hasn't been set to EXPIRED
        with(productBrandPromoCollectionLookupTable.getActivePromosForProducts(productData)) {
            assertThat(this[product1.token]).isNull()
            assertThat(getValue(product2.token).promoToken).isEqualTo(productPromo2.brandPromos.single().token)
            assertThat(getValue(product2.token).promoCollectionToken).isEqualTo(productPromo2.token)
        }

        // productPromo1 now has its state set to EXPIRED

        eventBus.simulatePublish(productPromo1.copy(version = 1L, state = EXPIRED))

        with(productBrandPromoCollectionLookupTable.getActivePromosForProducts(productData)) {
            assertThat(this[product1.token]).isNull()
            assertThat(getValue(product2.token).promoToken).isEqualTo(productPromo2.brandPromos.single().token)
            assertThat(getValue(product2.token).promoCollectionToken).isEqualTo(productPromo2.token)
        }

        // Manually expire productPromo2 since it doesn't expire

        eventBus.simulatePublish(productPromo2.copy(version = 1L, state = CANCELED))

        assertThat(productBrandPromoCollectionLookupTable.getActivePromosForProducts(productData)).isEmpty()
    }
}
