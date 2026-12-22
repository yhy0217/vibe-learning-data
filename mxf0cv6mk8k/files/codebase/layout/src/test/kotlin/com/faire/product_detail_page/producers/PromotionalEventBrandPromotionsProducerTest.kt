package com.faire.product_detail_page.producers

import com.faire.brand.promos.LayoutBrandPromoCollectionService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.layout.LayoutRetailer
import faire.promotional_events.FeaturedPromotionalEvent
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_TOKEN = Token.generate<BRAND>()

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class PromotionalEventBrandPromotionsProducerTest {

    private val layoutBrandPromoCollectionService = mockk<LayoutBrandPromoCollectionService>()

    private val producer = PromotionalEventBrandPromotionsProducer(
        layoutBrandPromoCollectionService = layoutBrandPromoCollectionService,
    )

    private val promoCollections = mapOf(BRAND_TOKEN to BrandPromoCollection(brandToken = BRAND_TOKEN.id))

    @Test
    fun `returns the eligible promo collections for the retailer when upcoming promos should load`() {
        stubEligibleCollections(retailerToken = RETAILER_TOKEN, collections = promoCollections)

        val result = producer.produces(
            retailer = LayoutRetailer(token = RETAILER_TOKEN.id),
            featuredPromotionalEvent = featuredEvent(shouldLoadUpcomingPromos = true),
        )

        assertThat(result).isEqualTo(promoCollections)
    }

    @Test
    fun `returns nothing when the featured event does not want upcoming promos loaded`() {
        val result = producer.produces(
            retailer = LayoutRetailer(token = RETAILER_TOKEN.id),
            featuredPromotionalEvent = featuredEvent(shouldLoadUpcomingPromos = false),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns nothing when there is no featured promotional event`() {
        val result = producer.produces(
            retailer = LayoutRetailer(token = RETAILER_TOKEN.id),
            featuredPromotionalEvent = null,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns nothing when the featured event carries no retailer features`() {
        val result = producer.produces(
            retailer = LayoutRetailer(token = RETAILER_TOKEN.id),
            featuredPromotionalEvent = FeaturedPromotionalEvent(retailerFeatures = null),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `looks up collections without a retailer token when there is no replicated retailer`() {
        stubEligibleCollections(retailerToken = null, collections = promoCollections)

        val result = producer.produces(
            retailer = null,
            featuredPromotionalEvent = featuredEvent(shouldLoadUpcomingPromos = true),
        )

        assertThat(result).isEqualTo(promoCollections)
    }

    // Stubs on the exact expected token, so a producer that passed anything else would leave the call
    // unstubbed and fail rather than silently filtering against the wrong retailer.
    private fun stubEligibleCollections(
        retailerToken: Token<RETAILER>?,
        collections: Map<Token<BRAND>, BrandPromoCollection>,
    ) {
        every {
            layoutBrandPromoCollectionService
                .getEligiblePromoCollectionsForNextOrActivePromotionalEventFromCache(retailerToken)
        } returns collections
    }

    private fun featuredEvent(shouldLoadUpcomingPromos: Boolean): FeaturedPromotionalEvent = FeaturedPromotionalEvent(
        retailerFeatures = FeaturedPromotionalEvent.RetailerFeatures(
            shouldLoadUpcomingPromos = shouldLoadUpcomingPromos,
        ),
    )
}
