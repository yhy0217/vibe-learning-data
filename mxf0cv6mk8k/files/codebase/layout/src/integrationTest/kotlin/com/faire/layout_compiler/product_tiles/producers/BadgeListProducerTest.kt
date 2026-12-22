package com.faire.layout_compiler.product_tiles.producers

import com.faire.badges.BadgesService
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.enrichment.products.producers.BadgeListProducer
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BADGES)
internal class BadgeListProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var badgeListProducer: BadgeListProducer

    private lateinit var retailerUserTester: RetailerUserTester

    private lateinit var brand: BrandEvent
    private lateinit var orderedProduct: BadgesService.Product
    private lateinit var unorderedProduct: BadgesService.Product

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        orderedProduct = testSetupHelper.createProductForBrand(brand.token).toBadgeServiceProduct()
        retailerUserTester.orderProduct(orderedProduct.token, brand.token)
        unorderedProduct = testSetupHelper.createProductForBrand(brand.token).toBadgeServiceProduct()

        clock.advance(45, timeUnit = TimeUnit.DAYS)
    }

    @Test
    fun `extended page has previously ordered badge`() {
        val productsByRenderingConfig = mapOf(LegacyRenderingConfig.EVALUATE to listOf(orderedProduct, unorderedProduct))
        val badgeListMap = retailerUserTester.inSession {
            badgeListProducer.produces(productsByRenderingConfig)
        }

        val orderedProductTile = badgeListMap.filter { it.key.second.id == orderedProduct.token.id }
        assertThat(getBadgeTypes(orderedProductTile.values.single())).contains(Badge.BadgeType.PREVIOUSLY_ORDERED)

        val unorderedProductTile = badgeListMap.filter { it.key.second.id == unorderedProduct.token.id }
        assertThat(getBadgeTypes(unorderedProductTile.values.single())).doesNotContain(Badge.BadgeType.PREVIOUSLY_ORDERED)
    }

    private fun ProductEvent.toBadgeServiceProduct(): BadgesService.Product {
        return BadgesService.Product(
            token = this.token,
            brandToken = this.brandToken,
            firstPurchasableAt = this.firstPurchasableAt,
            isShowroomBrandApparelProduct = false,
            isNewBrand = BadgesService.Product.BrandAge.UNKNOWN,
            taxonomyTypeToken = this.taxonomyTypeToken,
        )
    }

    private fun getBadgeTypes(badgeList: BadgeList?): List<Badge.BadgeType> {
        if (badgeList == null) return listOf()
        return badgeList.badges.mapNotNull { it.type }
    }
}
