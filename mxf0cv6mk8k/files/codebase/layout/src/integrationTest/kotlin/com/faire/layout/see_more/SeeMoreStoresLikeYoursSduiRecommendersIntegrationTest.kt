package com.faire.layout.see_more

import com.faire.address.TradeZone
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.layout.LayoutServiceSetting.STORES_LIKE_YOURS_XP_261126
import com.faire.layout.OnClickEventNames.SEE_MORE_PRODUCTS_YOU_MIGHT_KNOW
import com.faire.layout.OnClickEventNames.SEE_MORE_STORES_LIKE_YOURS_POPULAR_NEAR_YOU
import com.faire.layout.OnClickEventNames.SEE_MORE_STORES_LIKE_YOURS_TOP_REORDERED
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.getComponents
import com.faire.layout.retailers.off_faire_match.RetailerOffFaireMatchTestHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.Component
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.retailers.nux.NuxGoogleStoreTypeLocationKey
import com.faire.retailers.nux.NuxGoogleStoreTypeTradeZoneKey
import com.faire.retailers.nux.NuxPopularNearYouByGstLocationDataProvider
import com.faire.retailers.nux.NuxRetailerGoogleStoreTypeDataProvider
import com.faire.retailers.nux.NuxTopReorderedProductsByGstTradeZoneDataProvider
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_COUNT = 12
private const val WEBSITE_URL = "https://www.stores-like-yours-see-more-test.com"

@TagProductArea(ProductArea.SEE_MORE_PAGE)
@MiskTest(startService = true)
internal class SeeMoreStoresLikeYoursSduiRecommendersIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var retailerOffFaireMatchTestHelper: RetailerOffFaireMatchTestHelper
    @Inject private lateinit var dataProviderTester: DataProviderTester
    @Inject private lateinit var nuxRetailerGoogleStoreTypeDataProvider: NuxRetailerGoogleStoreTypeDataProvider
    @Inject private lateinit var topReorderedProductsProvider: NuxTopReorderedProductsByGstTradeZoneDataProvider
    @Inject private lateinit var popularNearYouProvider: NuxPopularNearYouByGstLocationDataProvider

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
    }

    @Test
    fun `matches your style opens a grid of the products matched to the retailer's website`() {
        val (retailerUser, productTokens) = givenTreatedRetailerWithProducts()

        val component = retailerUser.seeMoreComponents(SeeMoreRecommenderType.PRODUCTS_YOU_MIGHT_KNOW).single()

        assertThat(component.loggingData!!.componentName).isEqualTo(SEE_MORE_PRODUCTS_YOU_MIGHT_KNOW)
        assertThat(component.tileTokens()).isNotEmpty().isSubsetOf(productTokens.map { it.id })
    }

    @Test
    fun `top reordered opens a grid of the products reordered by stores of the retailer's type`() {
        val (retailerUser, productTokens) = givenTreatedRetailerWithProducts()
        dataProviderTester.insertIntoDynamo(
            dataProvider = topReorderedProductsProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ)
                    to productTokens,
            ),
        )

        val component = retailerUser.seeMoreComponents(SeeMoreRecommenderType.STORES_LIKE_YOURS_TOP_REORDERED).single()

        assertThat(component.loggingData!!.componentName).isEqualTo(SEE_MORE_STORES_LIKE_YOURS_TOP_REORDERED)
        assertThat(component.tileTokens()).isNotEmpty().isSubsetOf(productTokens.map { it.id })
    }

    @Test
    fun `popular near you opens a grid of the products popular among stores of the retailer's type nearby`() {
        val (retailerUser, productTokens) = givenTreatedRetailerWithProducts()
        dataProviderTester.insertIntoDynamo(
            dataProvider = popularNearYouProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeLocationKey(googleStoreType = "gift_shop", location = "usa") to productTokens,
            ),
        )

        val component = retailerUser.seeMoreComponents(SeeMoreRecommenderType.STORES_LIKE_YOURS_POPULAR_NEAR_YOU)
            .single()

        assertThat(component.loggingData!!.componentName).isEqualTo(SEE_MORE_STORES_LIKE_YOURS_POPULAR_NEAR_YOU)
        assertThat(component.tileTokens()).isNotEmpty().isSubsetOf(productTokens.map { it.id })
    }

    @Test
    fun `the pages are empty for a retailer in the control arm`() {
        val (retailerUser, productTokens) = givenTreatedRetailerWithProducts()
        dataProviderTester.insertIntoDynamo(
            dataProvider = topReorderedProductsProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ)
                    to productTokens,
            ),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = popularNearYouProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeLocationKey(googleStoreType = "gift_shop", location = "usa") to productTokens,
            ),
        )
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL)

        assertThat(retailerUser.seeMoreComponents(SeeMoreRecommenderType.PRODUCTS_YOU_MIGHT_KNOW)).isEmpty()
        assertThat(retailerUser.seeMoreComponents(SeeMoreRecommenderType.STORES_LIKE_YOURS_TOP_REORDERED)).isEmpty()
        assertThat(retailerUser.seeMoreComponents(SeeMoreRecommenderType.STORES_LIKE_YOURS_POPULAR_NEAR_YOU)).isEmpty()
    }

    private fun givenTreatedRetailerWithProducts(): Pair<RetailerUserTester, List<Token<PRODUCT>>> {
        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()
        val retailerUser = retailerUserTesterFactory.create(websiteUrl = WEBSITE_URL)
        val productTokens = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = WEBSITE_URL,
            numberOfProducts = PRODUCT_COUNT,
            numberOfBrands = 6,
        ).toList()
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxRetailerGoogleStoreTypeDataProvider,
            keyToValue = mapOf(retailerUser.token.id to "gift_shop"),
        )
        settingsMutator.writeSingleValue(
            STORES_LIKE_YOURS_XP_261126,
            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS,
        )
        return retailerUser to productTokens
    }

    private fun RetailerUserTester.seeMoreComponents(type: SeeMoreRecommenderType): List<Component> {
        return getSeeMoreViewLayout(seeMoreType = type.value.toString()).getComponents()
    }

    private fun Component.tileTokens(): List<String> {
        return gridComponent!!.tiles.map { it.productWithBrandInfoTile!!.product!!.product!!.token!! }
    }
}
