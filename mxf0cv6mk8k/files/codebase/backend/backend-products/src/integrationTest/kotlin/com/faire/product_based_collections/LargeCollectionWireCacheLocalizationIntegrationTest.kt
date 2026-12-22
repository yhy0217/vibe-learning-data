package com.faire.product_based_collections

import com.faire.catalogs.products.translateAllProducts
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.localization.LocaleKey
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.ProductBasedCollectionSettings.LARGE_COLLECTION_PRODUCT_CACHE_THRESHOLD
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.languages.Language
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class LargeCollectionWireCacheLocalizationIntegrationTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private val locales = setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH)
    private val frPrefix = "fr:"

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales)
        settingsMutator.writeSingleValue(LARGE_COLLECTION_PRODUCT_CACHE_THRESHOLD, 0)
    }

    @Test
    fun `retailer product based collection returns localized product tiles when wire cache path is enabled`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand.token!!)

        val firstProduct = productBuilderProvider.get().setName("First Product").build(brand)
        val secondProduct = productBuilderProvider.get().setName("Second Product").build(brand)

        serviceEventFixture.translateAllProducts(listOf(LocaleKey.FRENCH))

        val collectionToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(firstProduct, secondProduct),
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val frenchRetailer = retailerUserTesterFactory.signUp(language = Language.FRA)
        val englishRetailer = retailerUserTesterFactory.signUp(language = Language.ENG)

        assertThat(
            frenchRetailer.getRetailerProductBasedCollection(collectionToken).productTiles.map { it.product!!.name },
        ).containsExactlyInAnyOrder(
            "${frPrefix}First Product",
            "${frPrefix}Second Product",
        )

        assertThat(
            englishRetailer.getRetailerProductBasedCollection(collectionToken).productTiles.map { it.product!!.name },
        ).containsExactlyInAnyOrder(
            "First Product",
            "Second Product",
        )
    }
}
