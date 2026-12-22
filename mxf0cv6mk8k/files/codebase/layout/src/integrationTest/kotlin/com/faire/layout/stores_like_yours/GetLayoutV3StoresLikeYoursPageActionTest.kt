package com.faire.layout.stores_like_yours

import com.faire.address.TradeZone
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.images.ImageTags.CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.LayoutServiceSetting.STORES_LIKE_YOURS_XP_261126
import com.faire.layout.OnClickEventNames.STORES_LIKE_YOURS_HUB_BRANDS
import com.faire.layout.OnClickEventNames.STORES_LIKE_YOURS_HUB_MATCHES_YOUR_STYLE_PRODUCTS
import com.faire.layout.OnClickEventNames.STORES_LIKE_YOURS_HUB_POPULAR_NEAR_YOU_PRODUCTS
import com.faire.layout.OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS
import com.faire.layout.OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_STOCKED_CATEGORIES
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.GetLayoutV3StoresLikeYoursPageAction
import com.faire.layout.getComponentsByName
import com.faire.layout.retailers.off_faire_match.RetailerOffFaireMatchTestHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.retailers.nux.NuxBrandYouMightLikeByGstTradeZoneDataProvider
import com.faire.retailers.nux.NuxGoogleStoreTypeLocationKey
import com.faire.retailers.nux.NuxGoogleStoreTypeTradeZoneKey
import com.faire.retailers.nux.NuxPopularNearYouByGstLocationDataProvider
import com.faire.retailers.nux.NuxRetailerGoogleStoreTypeDataProvider
import com.faire.retailers.nux.NuxTopReorderedProductsByGstTradeZoneDataProvider
import com.faire.retailers.nux.NuxTopStockedCategoriesByGstTradeZoneDataProvider
import com.faire.retailers.nux.NuxTopStockedCategory
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class GetLayoutV3StoresLikeYoursPageActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var getLayoutV3StoresLikeYoursPageAction: GetLayoutV3StoresLikeYoursPageAction
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var retailerOffFaireMatchTestHelper: RetailerOffFaireMatchTestHelper
    @Inject private lateinit var dataProviderTester: DataProviderTester
    @Inject private lateinit var nuxRetailerGoogleStoreTypeDataProvider: NuxRetailerGoogleStoreTypeDataProvider
    @Inject private lateinit var topReorderedProductsProvider: NuxTopReorderedProductsByGstTradeZoneDataProvider
    @Inject private lateinit var popularNearYouProvider: NuxPopularNearYouByGstLocationDataProvider
    @Inject private lateinit var brandYouMightLikeProvider: NuxBrandYouMightLikeByGstTradeZoneDataProvider
    @Inject private lateinit var topStockedCategoriesProvider: NuxTopStockedCategoriesByGstTradeZoneDataProvider
    @Inject private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `endpoint is not found for the control arm`() {
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL)
        val retailerUser = retailerUserTesterFactory.create()

        assertThatThrownBy {
            retailerUser.inSession { getLayoutV3StoresLikeYoursPageAction.apiStoresLikeYoursPageSDUI() }
        }.isNotFound()
    }

    @Test
    fun `renders the scraped matches as a product carousel without brands`() {
        val websiteUrl = "https://www.stores-like-yours-hub-test.com"
        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()
        val retailerUser = retailerUserTesterFactory.create(websiteUrl = websiteUrl)
        retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = websiteUrl,
            numberOfProducts = 12,
            numberOfBrands = 6,
        )
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        val viewLayout = retailerUser.inSession { getLayoutV3StoresLikeYoursPageAction.apiStoresLikeYoursPageSDUI() }

        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS)).isEmpty()
        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_POPULAR_NEAR_YOU_PRODUCTS)).isEmpty()
        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_MATCHES_YOUR_STYLE_PRODUCTS)).hasSize(1)
        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_BRANDS)).isEmpty()
    }

    @Test
    fun `each product carousel has a shop all button that opens its own see-more page`() {
        val websiteUrl = "https://www.stores-like-yours-hub-test.com"
        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()
        val retailerUser = retailerUserTesterFactory.create(websiteUrl = websiteUrl)
        val productTokens = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = websiteUrl,
            numberOfProducts = 12,
            numberOfBrands = 6,
        ).toList()
        val topReorderedTokens = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = "https://www.stores-like-yours-top-reordered-test.com",
            numberOfProducts = 12,
            numberOfBrands = 6,
        ).toList()
        val popularNearYouTokens = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = "https://www.stores-like-yours-popular-test.com",
            numberOfProducts = 12,
            numberOfBrands = 6,
        ).toList()
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxRetailerGoogleStoreTypeDataProvider,
            keyToValue = mapOf(retailerUser.token.id to "gift_shop"),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = topReorderedProductsProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ)
                    to topReorderedTokens,
            ),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = popularNearYouProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeLocationKey(googleStoreType = "gift_shop", location = "usa") to popularNearYouTokens,
            ),
        )
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        val viewLayout = retailerUser.inSession { getLayoutV3StoresLikeYoursPageAction.apiStoresLikeYoursPageSDUI() }

        val shopAllLinks = listOf(
            STORES_LIKE_YOURS_HUB_MATCHES_YOUR_STYLE_PRODUCTS,
            STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS,
            STORES_LIKE_YOURS_HUB_POPULAR_NEAR_YOU_PRODUCTS,
        ).map { viewLayout.getComponentsByName(it).single().shopAllLink() }
        assertThat(shopAllLinks).containsExactly(
            "/see-more?seeMoreType=5",
            "/see-more?seeMoreType=7",
            "/see-more?seeMoreType=8",
        )
    }

    @Test
    fun `renders the top reordered products from the table for the retailer's store type and trade zone`() {
        val websiteUrl = "https://www.stores-like-yours-hub-test.com"
        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()
        val retailerUser = retailerUserTesterFactory.create(websiteUrl = websiteUrl)
        val productTokens = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = websiteUrl,
            numberOfProducts = 12,
            numberOfBrands = 6,
        ).toList()
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxRetailerGoogleStoreTypeDataProvider,
            keyToValue = mapOf(retailerUser.token.id to "gift_shop"),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = topReorderedProductsProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ)
                    to productTokens,
            ),
        )
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        val viewLayout = retailerUser.inSession { getLayoutV3StoresLikeYoursPageAction.apiStoresLikeYoursPageSDUI() }

        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS)).hasSize(1)
    }

    @Test
    fun `renders the popular near you products from the table for the retailer's store type and country`() {
        val websiteUrl = "https://www.stores-like-yours-hub-test.com"
        retailerOffFaireMatchTestHelper.setUpOffFaireProductMatchingRelatedDynamoTables()
        val retailerUser = retailerUserTesterFactory.create(websiteUrl = websiteUrl)
        val productTokens = retailerOffFaireMatchTestHelper.loadAndGetSimulatedVectorMatchedFaireProductTokens(
            websiteUrl = websiteUrl,
            numberOfProducts = 12,
            numberOfBrands = 6,
        ).toList()
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxRetailerGoogleStoreTypeDataProvider,
            keyToValue = mapOf(retailerUser.token.id to "gift_shop"),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = popularNearYouProvider,
            keyToValue = mapOf(NuxGoogleStoreTypeLocationKey(googleStoreType = "gift_shop", location = "usa") to productTokens),
        )
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        val viewLayout = retailerUser.inSession { getLayoutV3StoresLikeYoursPageAction.apiStoresLikeYoursPageSDUI() }

        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_POPULAR_NEAR_YOU_PRODUCTS)).hasSize(1)
    }

    @Test
    fun `renders the brands from the table for the retailer's store type and trade zone`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brandTokens = List(5) { index -> testSetupHelper.createBrand(name = "Hub Brand $index").token }
        for (brandToken in brandTokens) {
            testSetupHelper.createProductForBrand(brandToken = brandToken)
        }
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxRetailerGoogleStoreTypeDataProvider,
            keyToValue = mapOf(retailerUser.token.id to "gift_shop"),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = brandYouMightLikeProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ)
                    to brandTokens,
            ),
        )
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        val viewLayout = retailerUser.inSession { getLayoutV3StoresLikeYoursPageAction.apiStoresLikeYoursPageSDUI() }

        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_BRANDS)).hasSize(1)
    }

    @Test
    fun `renders the top-stocked categories grid from the table for the retailer's store type and trade zone`() {
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "home",
            englishDisplayName = "Home",
            withLocaleKeysForLocalizedData = setOf(ENGLISH),
        )
        val categoryNames = mapOf("home|home_decor" to "Home Decor", "home|candles" to "Candles")
        for ((pathIdentifier, name) in categoryNames) {
            testSetupHelper.createCategoryTreeNode(
                pathIdentifier = pathIdentifier,
                englishDisplayName = name,
                parentNodePathIdentifier = "home",
                treeLevel = 2,
                withLocaleKeysForLocalizedData = setOf(ENGLISH),
                images = setOf(SQUARE_CATEGORY_IMAGE_TAG, CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG).mapToSet { tag ->
                    Image(token = Token.generate<IMAGE>().id, url = "https://cdn.faire.com/$pathIdentifier-$tag", tags = listOf(tag))
                },
            )
        }
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxRetailerGoogleStoreTypeDataProvider,
            keyToValue = mapOf(retailerUser.token.id to "gift_shop"),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = topStockedCategoriesProvider,
            keyToValue = mapOf(
                NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ) to listOf(
                    NuxTopStockedCategory(c2CategoryPath = "home|home_decor", share = 0.37),
                    NuxTopStockedCategory(c2CategoryPath = "home|candles", share = 0.3),
                ),
            ),
        )
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)

        val viewLayout = retailerUser.inSession { getLayoutV3StoresLikeYoursPageAction.apiStoresLikeYoursPageSDUI() }

        val grid = viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_TOP_STOCKED_CATEGORIES).single()
        assertThat(grid.gridComponent?.tiles?.map { it.visualNavTile?.title }).containsExactly("Home Decor", "Candles")
    }

    @Test
    fun `renders no modules for a retailer without scraped matches`() {
        settingsMutator.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)
        val retailerUser = retailerUserTesterFactory.create()

        val viewLayout = retailerUser.inSession { getLayoutV3StoresLikeYoursPageAction.apiStoresLikeYoursPageSDUI() }

        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS)).isEmpty()
        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_POPULAR_NEAR_YOU_PRODUCTS)).isEmpty()
        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_TOP_STOCKED_CATEGORIES)).isEmpty()
        assertThat(viewLayout.getComponentsByName(STORES_LIKE_YOURS_HUB_BRANDS)).isEmpty()
    }

    private fun Component.shopAllLink(): String {
        val carousel = carouselComponent!!
        val onClick = carousel.action?.onClick ?: carousel.ctaButton!!.onClick
        return onClick.single().navigate!!.link!!
    }
}
