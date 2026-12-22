package com.faire.layout.faire_pay

import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.OnClickEventNames.FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL
import com.faire.layout.OnClickEventNames.FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.GetLayoutV3FairePaySetupCompleteAction
import com.faire.layout.getComponentsByName
import com.faire.layout.users.RetailerUserTester
import com.faire.payments.FairePaySetting.REDUCE_FAIRE_PAY_ENROLLMENT_DEAD_ENDS_260923
import com.faire.proto.data.RpcProduct
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingBrandCart
import com.faire.proto.inference.streaming.StreamingBrandCart.BrandCartForStreamingBrandCart
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.rfc3339.Timestamp
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_PAY)
@MiskTest(startService = true)
internal class GetLayoutV3FairePaySetupCompleteActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var clock: Clock
    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var fairePaySetupCompleteLayoutFetcher: FairePaySetupCompleteLayoutFetcher
    @Inject private lateinit var getLayoutV3FairePaySetupCompleteAction: GetLayoutV3FairePaySetupCompleteAction
    @Inject private lateinit var searchServiceClient: TestSearchServiceClient
    @Inject private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient
    @Inject private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `renders the complete-your-cart carousel when at least the minimum number of brands are eligible`() {
        val retailerUser = retailerUserTesterFactory.create()
        val activeCartToken = retailerUser.getRetailer().activeCartToken!!

        val cartBrands = List(MIN_ELIGIBLE_BRANDS) { testSetupHelper.createBrand() }
        seedCartedBrands(cartBrands, activeCartToken)
        seedMoreFromBrandProducts(cartBrands)

        val ideasForYouBrand = testSetupHelper.createBrand()
        val ideasForYouProducts = List(6) { testSetupHelper.createProductForBrand(brandToken = ideasForYouBrand.token) }
        searchServiceClient.addRecommendedRpcProducts(
            ideasForYouProducts.map { RpcProduct(token = it.token.id, productCandidateId = it.token.id) },
        )

        val viewLayout = retailerUser.inSession {
            fairePaySetupCompleteLayoutFetcher.getPage(retailerUser.token)
        }

        val completeYourCartComponents = viewLayout.getComponentsByName(FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL)
        val carouselComponent = completeYourCartComponents.single { it.carouselComponent != null }
        assertThat(carouselComponent.carouselComponent!!.tiles.mapNotNull { it.brandHighlightTile })
            .hasSize(MIN_ELIGIBLE_BRANDS)

        val ideasForYouComponents = viewLayout.getComponentsByName(FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID)
        assertThat(ideasForYouComponents).hasSize(1)
        assertThat(ideasForYouComponents.single().gridComponent!!.tiles).hasSize(ideasForYouProducts.size)
    }

    @Test
    fun `does not render the complete-your-cart section when fewer than the minimum number of brands are eligible`() {
        val retailerUser = retailerUserTesterFactory.create()
        val activeCartToken = retailerUser.getRetailer().activeCartToken!!

        val cartBrands = List(MIN_ELIGIBLE_BRANDS - 1) { testSetupHelper.createBrand() }
        seedCartedBrands(cartBrands, activeCartToken)
        seedMoreFromBrandProducts(cartBrands)

        val viewLayout = retailerUser.inSession {
            fairePaySetupCompleteLayoutFetcher.getPage(retailerUser.token)
        }

        val completeYourCartComponents = viewLayout.getComponentsByName(FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL)
        assertThat(completeYourCartComponents).isEmpty()
    }

    @Test
    fun `endpoint is not found when the enrollment dead ends setting is disabled`() {
        settingsMutator.writeSingleValue(REDUCE_FAIRE_PAY_ENROLLMENT_DEAD_ENDS_260923, false)
        val retailerUser = retailerUserTesterFactory.create()

        assertThatThrownBy {
            retailerUser.inSession { getLayoutV3FairePaySetupCompleteAction.apiFairePaySetupCompleteSDUI() }
        }.isNotFound()
    }

    @Test
    fun `endpoint returns the page when the enrollment dead ends setting is enabled`() {
        settingsMutator.writeSingleValue(REDUCE_FAIRE_PAY_ENROLLMENT_DEAD_ENDS_260923, true)
        val retailerUser = retailerUserTesterFactory.create()

        val viewLayout = retailerUser.inSession { getLayoutV3FairePaySetupCompleteAction.apiFairePaySetupCompleteSDUI() }

        assertThat(viewLayout).isNotNull()
    }

    private fun seedCartedBrands(cartBrands: List<BrandEvent>, activeCartToken: String) {
        val cartedProducts = cartBrands.map { brand -> testSetupHelper.createProductForBrand(brandToken = brand.token) }

        streamingFeatureStoreServiceClient.setBrandsInCart(
            cartBrands.map { brand ->
                StreamingBrandCart(
                    brandCartForStreamingBrandCart = BrandCartForStreamingBrandCart(
                        brandToken = brand.token.id,
                        cartToken = activeCartToken,
                        brandCartVersion = 1L,
                        activeInCartWithPositiveQuantityItem = true,
                        lastItemAddedAt = Timestamp(clock.currentTimeSeconds()),
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
        streamingFeatureStoreServiceClient.setCartedProducts(
            cartBrands.zip(cartedProducts).map { (brand, cartedProduct) ->
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = cartedProduct.token.id,
                        taxonomyTypeToken = cartedProduct.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                        brandToken = brand.token.id,
                        quantity = 1L,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 50),
                )
            },
        )
    }

    private fun seedMoreFromBrandProducts(brands: List<BrandEvent>) {
        // The fake search client returns this same list for every brand's "more from brand" request,
        // so seed PRODUCTS_PER_BRAND_HIGHLIGHT_TILE (4) products per brand here, letting the tile-service
        // fetch resolve every brand's own profileImage instead of dropping it.
        val moreFromBrandProducts = brands.flatMap { brand ->
            List(4) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        }
        searchServiceClient.addMoreFromBrandRpcProducts(
            moreFromBrandProducts.map { RpcProduct(token = it.token.id, productCandidateId = it.token.id) },
        )
    }
}

private const val MIN_ELIGIBLE_BRANDS = 4
