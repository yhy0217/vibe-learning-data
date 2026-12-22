package com.faire.product_based_collections

import com.faire.address.GeoConstraints
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.events.response_filters.ProductTileImpressionRecordingTestFilter
import com.faire.images.uploadImage
import com.faire.money.FakeConversionRateRetriever
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.proto.iso3166.ISO3166Alpha3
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
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class CountrySpecificPricingFilterProductBasedCollectionTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var productTileImpressionRecordingTestFilter: ProductTileImpressionRecordingTestFilter

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var thumbnailImage: Image
    private lateinit var usaRetailerUser: RetailerUserTester
    private lateinit var gbrRetailerUser: RetailerUserTester
    private lateinit var deuRetailerUser: RetailerUserTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Before
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        thumbnailImage = brandUser.uploadImage()
        usaRetailerUser = retailerUserTesterFactory.signUp(country = ISO3166Alpha3.USA.name)
        gbrRetailerUser = retailerUserTesterFactory.signUp(country = ISO3166Alpha3.GBR.name)
        deuRetailerUser = retailerUserTesterFactory.signUp(country = ISO3166Alpha3.DEU.name)

        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false
    }

    @Test
    fun `check geo-specific pricing when calculating wholesale and retail prices for collection`() {
    /* Product 1
          W   R
    USA  10  20
    EUR  20  40
    GBR  15  30
        Product 2
          W   R
    USA  15  30
    EUR  25  50
    GBR  20  35
     */

        val geoSpecificProduct = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(10_00L, USD),
                        retailPrice = moneyOf(20_00L, USD),
                    ),
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(20_00L, EUR),
                        retailPrice = moneyOf(40_00L, EUR),
                    ),
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(15_00L, GBP),
                        retailPrice = moneyOf(30_00L, GBP),
                    ),
                ),
            )
            .build(brand)
        val geoSpecificProduct2 = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(15_00L, USD),
                        retailPrice = moneyOf(30_00L, USD),
                    ),
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(25_00L, EUR),
                        retailPrice = moneyOf(50_00L, EUR),
                    ),
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(20_00L, GBP),
                        retailPrice = moneyOf(35_00L, GBP),
                    ),
                ),
            )
            .build(brand)

        val pbcItems = productBasedCollectionUtils.createProductBasedCollectionItems(
            brand.token.toString(),
            geoSpecificProduct,
            geoSpecificProduct2,
        )

        val createdPbc = brandUser.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                items = pbcItems,
                brandToken = brand.token.toString(),
                thumbnailImage = thumbnailImage,
                productBasedCollectionPromos = listOf(
                    productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(thumbnailImage),
                ),
            ),
        )

        val collectionForUsaRetailer = usaRetailerUser.getRetailerProductBasedCollection(createdPbc.token!!.toToken())

        with(collectionForUsaRetailer.productTiles[0]) {
            assertThat(this.minOptionWholesalePrice).isEqualToUSD(10_00L)
            assertThat(this.minOptionRetailPrice).isEqualToUSD(20_00L)
        }

        with(collectionForUsaRetailer.productTiles[1]) {
            assertThat(minOptionWholesalePrice).isEqualToUSD(15_00L)
            assertThat(minOptionRetailPrice).isEqualToUSD(30_00L)
        }

        val collectionForDeuRetailer = deuRetailerUser.getRetailerProductBasedCollection(createdPbc.token!!.toToken())

        with(collectionForDeuRetailer.productTiles[0]) {
            assertThat(minOptionWholesalePrice).isEqualToEUR(20_00L)
            assertThat(minOptionRetailPrice).isEqualToEUR(40_00L)
        }

        with(collectionForDeuRetailer.productTiles[1]) {
            assertThat(minOptionWholesalePrice).isEqualToEUR(25_00L)
            assertThat(minOptionRetailPrice).isEqualToEUR(50_00L)
        }

        val collectionForGbrRetailer = gbrRetailerUser.getRetailerProductBasedCollection(createdPbc.token!!.toToken())

        with(collectionForGbrRetailer.productTiles[0]) {
            assertThat(minOptionWholesalePrice).isEqualToGBP(15_00L)
            assertThat(minOptionRetailPrice).isEqualToGBP(30_00L)
        }

        with(collectionForGbrRetailer.productTiles[1]) {
            assertThat(minOptionWholesalePrice).isEqualToGBP(20_00L)
            assertThat(minOptionRetailPrice).isEqualToGBP(35_00L)
        }
    }

    @Test
    fun `check pricing conversion when calculating wholesale and retail prices for collection`() {
        conversionRateRetriever.configureRate(GBP, USD, 1.8)
        conversionRateRetriever.configureRate(EUR, USD, 1.5)

    /*  Product 1
          W   R
    USA  9  18
    EUR  6  12
    GBR  5  10
        Product 2
          W   R
    USA  27  54
    EUR  18  36
    GBR  15  30
     */

        val usaProduct = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(9_00L, USD),
                        retailPrice = moneyOf(18_00L, USD),
                    ),
                ),
            )
            .build(brand)
        val usaProduct2 = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(27_00L, USD),
                        retailPrice = moneyOf(54_00L, USD),
                    ),
                ),
            )
            .build(brand)
        val pbcItems = productBasedCollectionUtils.createProductBasedCollectionItems(
            brand.token.toString(),
            usaProduct,
            usaProduct2,
        )

        val createdPbc = brandUser.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                items = pbcItems,
                brandToken = brand.token.toString(),
                thumbnailImage = thumbnailImage,
                productBasedCollectionPromos = listOf(
                    productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(thumbnailImage),
                ),
            ),
        )

        val collectionForUsaRetailer = usaRetailerUser.getRetailerProductBasedCollection(createdPbc.token!!.toToken())

        with(collectionForUsaRetailer.productTiles[0]) {
            assertThat(this.minOptionWholesalePrice).isEqualToUSD(9_00L)
            assertThat(this.minOptionRetailPrice).isEqualToUSD(18_00L)
        }

        with(collectionForUsaRetailer.productTiles[1]) {
            assertThat(minOptionWholesalePrice).isEqualToUSD(27_00L)
            assertThat(minOptionRetailPrice).isEqualToUSD(54_00L)
        }

        val collectionForDeuRetailer = deuRetailerUser.getRetailerProductBasedCollection(createdPbc.token!!.toToken())

        with(collectionForDeuRetailer.productTiles[0]) {
            assertThat(minOptionWholesalePrice).isEqualToEUR(6_00L)
            assertThat(minOptionRetailPrice).isEqualToEUR(12_00L)
        }

        with(collectionForDeuRetailer.productTiles[1]) {
            assertThat(minOptionWholesalePrice).isEqualToEUR(18_00L)
            assertThat(minOptionRetailPrice).isEqualToEUR(36_00L)
        }

        val collectionForGbrRetailer = gbrRetailerUser.getRetailerProductBasedCollection(createdPbc.token!!.toToken())

        with(collectionForGbrRetailer.productTiles[0]) {
            assertThat(minOptionWholesalePrice).isEqualToGBP(5_00L)
            assertThat(minOptionRetailPrice).isEqualToGBP(10_00L)
        }

        with(collectionForGbrRetailer.productTiles[1]) {
            assertThat(minOptionWholesalePrice).isEqualToGBP(15_00L)
            assertThat(minOptionRetailPrice).isEqualToGBP(30_00L)
        }
    }
}
