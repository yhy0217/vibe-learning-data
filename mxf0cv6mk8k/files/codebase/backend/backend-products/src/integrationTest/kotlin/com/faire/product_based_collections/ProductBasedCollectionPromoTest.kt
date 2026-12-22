package com.faire.product_based_collections

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.api.localizedMessageEquals
import com.faire.brand.BrandQueries
import com.faire.brand.createOrUpdateBrand
import com.faire.brand.onboarding.changeShopCurrency
import com.faire.carts.addDisplayProductToCartV2
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_PROMO_VALIDATION
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.translateAllProducts
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.products.updateProductTranslation
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToCAD
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.events.response_filters.ProductTileImpressionRecordingTestFilter
import com.faire.images.uploadImage
import com.faire.instruments.addPayoutInstrument
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.localization.Translation
import com.faire.money.FakeConversionRateRetriever
import com.faire.orders.advanceToDelivered
import com.faire.orders.brand_orders.getBrandOrderDetails
import com.faire.orders.brand_orders.getPayoutSummary
import com.faire.orders.brand_orders.submitItemMissingReport
import com.faire.orders.item_issues.ScheduledProcessDisputeExpiredIssueReportTask
import com.faire.orders.submitOrder
import com.faire.persistence.Transactor
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSourceTestUtils
import com.faire.product_based_collections.DbDisplayProduct.Companion.DISPLAY_MATERIAL_CHARACTER_LENGTH
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandOrderPayoutSummary.LineItem.Sign.NEGATIVE
import com.faire.proto.data.BrandOrderPayoutSummary.LineItem.Type.DAMAGED_OR_MISSING
import com.faire.proto.data.BrandOrderPayoutSummary.LineItem.Type.DISCOUNT
import com.faire.proto.data.BrandOrderPayoutSummary.LineItem.Type.ITEM_SUBTOTAL
import com.faire.proto.data.DisplayProductMetadata
import com.faire.proto.data.DisplayProductMetadata.Type.COUNTER
import com.faire.proto.data.OrderItemIssueAction
import com.faire.proto.data.PayoutTermEnum
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_AMOUNT
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_QUANTITY
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.Measurements
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByFingerprint
import com.faire.test.WithLogLevel
import com.faire.test_scenario.PbcFreeDisplayPromoTestScenario
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.apache.commons.lang3.RandomStringUtils
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionPromoTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .allowLargeQueries()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var pbcFreeDisplayPromoTestScenario: PbcFreeDisplayPromoTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var productCreationSourceTestUtils: ProductCreationSourceTestUtils

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productTileImpressionRecordingTestFilter: ProductTileImpressionRecordingTestFilter

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var productBasedCollectionPromo: ProductBasedCollectionPromo
    private lateinit var productBasedCollection: ProductBasedCollection
    private lateinit var freeDisplayProduct: Product
    private lateinit var collectionProduct1: Product

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(pbcFreeDisplayPromoTestScenario)
        productBasedCollection = testScenario.productBasedCollection
        productBasedCollectionPromo = testScenario.productBasedCollection.productBasedCollectionPromos.single()
        brandUserTester = testScenario.brandUserTester
        retailerUserTester = testScenario.retailerUserTester
        freeDisplayProduct = testScenario.freeDisplayProduct
        collectionProduct1 = testScenario.collectionProduct1
    }

    @After
    fun resetMultipleCollectionFreeDisplaysSetting() {
        settingsMutator.writeSingleValue(
            ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902,
            true,
        )
    }

    @Test
    fun `able to create free display promo for minimum order amount`() {
        with(productBasedCollectionPromo) {
            assertThat(token).isNotNull()
            assertThat(token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>()).isNotNull()
            assertThat(token).startsWith("pbcp")
            assertThat(type).isEqualTo(ProductBasedCollectionPromo.Type.FREE_DISPLAY)
            assertThat(qualificationType).isEqualTo(MINIMUM_AMOUNT)
            assertThat(minimumOrderAmount).isEqualToUSD(200_00L)
            assertThat(isActive).isTrue()
            assertDefaultDisplayProductMetadata(displayProductMetadata!!)
        }
    }

    @Test
    fun `can create an inactive promo`() {
        val brand2Token = brandBuilderProvider.get().build().token!!
        val brand2User = brandUserTesterFactory.signUp(brand2Token)
        val thumbnailImage = brand2User.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brand2Token.toToken())

        val inactivePromoPbc = brand2User.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brand2Token,
                    collectionProduct,
                ),
                brandToken = brand2Token,
                thumbnailImage = thumbnailImage,
                productBasedCollectionPromos = listOf(
                    productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(
                        thumbnailImage = thumbnailImage,
                        isActive = false,
                    ),
                ),
            ),
        )

        assertThat(inactivePromoPbc.productBasedCollectionPromos.single().isActive).isFalse()
    }

    @Test
    fun `collection tile have display image if display promo is active, featured image otherwise`() {
        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        val brandToken = brandBuilderProvider.get().build().token!!
        val brandUser2 = brandUserTesterFactory.signUp(brandToken)

        val displayImage = brandUser2.uploadImage()
        val featuredImage = brandUser2.uploadImage()
        val collectionProduct2 = productBuilderProvider.get().build(brandToken.toToken())

        val pbc2 = brandUser2.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandToken,
                    collectionProduct2,
                ),
                brandToken = brandToken,
                thumbnailImage = featuredImage,
            ),
        )
        val pbc2Token = pbc2.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        val bPbc2 = brandUser2.getBrandProductBasedCollection(pbc2Token).productCollection!!
        val rpbc2 = retailerUserTester.getRetailerProductBasedCollection(
            token = pbc2Token,
        ).productCollection!!

        assertThat(pbc2.image!!.url).isEqualTo(featuredImage.url)
        assertThat(bPbc2.image!!.url).isEqualTo(featuredImage.url)
        assertThat(rpbc2.image!!.url).isEqualTo(featuredImage.url)

        val pbc2WithPromo = brandUser2.updateProductBasedCollection(
            productBasedCollection = pbc2.copy(
                productBasedCollectionPromos = listOf(
                    productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(
                        thumbnailImage = displayImage,
                    ),
                ),
            ),
        )
        val bPbc2WithPromo = brandUser2.getBrandProductBasedCollection(pbc2Token).productCollection!!
        val rPbc2WithPromo = retailerUserTester.getRetailerProductBasedCollection(
            token = pbc2Token,
        ).productCollection!!

        assertThat(pbc2WithPromo.image!!.url).isEqualTo(featuredImage.url)
        assertThat(bPbc2WithPromo.image!!.url).isEqualTo(featuredImage.url)
        assertThat(rPbc2WithPromo.image!!.url).isEqualTo(displayImage.url)

        val pbc2WithInactivePromo = brandUser2.updateProductBasedCollection(
            productBasedCollection = pbc2WithPromo.copy(
                productBasedCollectionPromos = listOf(
                    pbc2WithPromo.productBasedCollectionPromos.single().copy(isActive = false),
                ),
            ),
        )
        val bPbc2WithInactivePromo = brandUser2.getBrandProductBasedCollection(pbc2Token).productCollection!!
        val rPbc2WithInactivePromo = retailerUserTester.getRetailerProductBasedCollection(
            token = pbc2Token,
        ).productCollection!!

        assertThat(pbc2WithInactivePromo.image!!.url).isEqualTo(featuredImage.url)
        assertThat(bPbc2WithInactivePromo.image!!.url).isEqualTo(featuredImage.url)
        assertThat(rPbc2WithInactivePromo.image!!.url).isEqualTo(featuredImage.url)
    }

    @Test
    fun `brand cannot create second active PBC display promo when multiple free displays setting is disabled`() {
        val brandToken = brandUserTester.brandToken
        settingsMutator.writeSingleValue(
            ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902,
            false,
        )
        val thumbnailImage2 = brandUserTester.uploadImage()
        val collectionProduct2 = productBuilderProvider.get().build(brandToken.toToken())

        val pbc1 = productBasedCollection
        assertThat(pbc1.productBasedCollectionPromos.single().isActive).isTrue()

        val pbc2ToCreate = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
            products = listOf(collectionProduct2),
            brandToken = brandUserTester.brandToken,
            thumbnailImage = thumbnailImage2,
        )

        val pbc2 = brandUserTester.createProductBasedCollection(pbc2ToCreate)
        assertThat(pbc2.productBasedCollectionPromos.single().isActive).isFalse()
    }

    @Test
    fun `brand can independently activate promos on multiple collections when setting is enabled`() {
        val brandToken = brandUserTester.brandToken
        settingsMutator.writeSingleValue(
            ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902,
            true,
        )
        val thumbnailImage2 = brandUserTester.uploadImage()
        val collectionProduct2 = productBuilderProvider.get().build(brandToken.toToken())

        val pbc1 = productBasedCollection
        val pbc2 = brandUserTester.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(collectionProduct2),
                brandToken = brandToken,
                thumbnailImage = thumbnailImage2,
            ),
        )

        assertThat(pbc1.productBasedCollectionPromos.single().isActive).isTrue()
        assertThat(pbc2.productBasedCollectionPromos.single().isActive).isTrue()

        val pbc1WithInactivePromo = brandUserTester.updateProductBasedCollection(
            pbc1.copy(
                productBasedCollectionPromos = listOf(pbc1.productBasedCollectionPromos.single().copy(isActive = false)),
            ),
        )
        val unchangedPbc2 = brandUserTester.getBrandProductBasedCollection(
            pbc2.token!!.toToken(),
        ).productCollection!!

        assertThat(pbc1WithInactivePromo.productBasedCollectionPromos.single().isActive).isFalse()
        assertThat(unchangedPbc2.productBasedCollectionPromos.single().isActive).isTrue()

        val pbc1Reactivated = brandUserTester.updateProductBasedCollection(
            pbc1WithInactivePromo.copy(
                productBasedCollectionPromos = listOf(
                    pbc1WithInactivePromo.productBasedCollectionPromos.single().copy(isActive = true),
                ),
            ),
        )
        val stillActivePbc2 = brandUserTester.getBrandProductBasedCollection(
            pbc2.token!!.toToken(),
        ).productCollection!!

        assertThat(pbc1Reactivated.productBasedCollectionPromos.single().isActive).isTrue()
        assertThat(stillActivePbc2.productBasedCollectionPromos.single().isActive).isTrue()
    }

    @Test
    fun `brand cannot activate a PBC promo while another is active when setting is disabled - PUBLISHED PBC`() {
        val brandToken = brandUserTester.brandToken
        settingsMutator.writeSingleValue(
            ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902,
            false,
        )
        val thumbnailImage2 = brandUserTester.uploadImage()
        val collectionProduct2 = productBuilderProvider.get().build(brandToken.toToken())

        val pbc1 = productBasedCollection
        assertThat(pbc1.productBasedCollectionPromos.single().isActive).isTrue()

        // Active promo can remain active
        val reactivatePbc1 = brandUserTester.updateProductBasedCollection(pbc1)
        assertThat(reactivatePbc1.productBasedCollectionPromos.single().isActive).isTrue()

        val pbc2WithNoPromoProto = productBasedCollectionUtils.createProductBasedCollectionProto(
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUserTester.brandToken,
                collectionProduct2,
            ),
            brandToken = brandUserTester.brandToken,
            thumbnailImage = thumbnailImage2,
        )
        val pbc2WithNoPromo = brandUserTester.createProductBasedCollection(pbc2WithNoPromoProto)
        assertThat(pbc2WithNoPromo.productBasedCollectionPromos).isEmpty()

        // Cannot create an active PBC promo for pbc2
        val promoForPbc2 = productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(thumbnailImage2)
        val pbc2WithInactivePromo = brandUserTester.updateProductBasedCollection(
            pbc2WithNoPromo.copy(
                productBasedCollectionPromos = listOf(promoForPbc2),
            ),
        )
        assertThat(pbc2WithInactivePromo.productBasedCollectionPromos.single().isActive).isFalse()

        // Can deactivate promo for pbc1
        val pbc1WithInactivePromo = brandUserTester.updateProductBasedCollection(
            pbc1.copy(
                productBasedCollectionPromos = listOf(pbc1.productBasedCollectionPromos.single().copy(isActive = false)),
            ),
        )
        assertThat(pbc1WithInactivePromo.productBasedCollectionPromos.single().isActive).isFalse()

        // Can activate promo for pbc2
        val pbc2WithActivePromo = brandUserTester.updateProductBasedCollection(
            pbc2WithInactivePromo.copy(
                productBasedCollectionPromos = listOf(
                    pbc2WithInactivePromo.productBasedCollectionPromos.single().copy(isActive = true),
                ),
            ),
        )
        assertThat(pbc2WithActivePromo.productBasedCollectionPromos.single().isActive).isTrue()
    }

    @Test
    fun `can update existing pbc with new free display promo`() {
        val brandWithNoPromos = brandBuilderProvider.get().build()
        val brandUserWithNoPromos = brandUserTesterFactory.signUp(brandWithNoPromos.token!!)

        val thumbnailImage = brandUserWithNoPromos.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brandWithNoPromos)

        val pbcWithNoPromo = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandWithNoPromos.token!!,
                collectionProduct,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandWithNoPromos.token!!,
            thumbnailImage = thumbnailImage,
        )

        val pbcWithNoDisplayPromo = brandUserWithNoPromos.createProductBasedCollection(pbcWithNoPromo)
        assertThat(pbcWithNoDisplayPromo.productBasedCollectionPromos).isEmpty()

        val pbcPromo = productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(thumbnailImage)

        val pbcWithPromoProto = pbcWithNoDisplayPromo.copy(
            productBasedCollectionPromos = listOf(pbcPromo),
        )

        val pbcWithPromo = brandUserWithNoPromos.updateProductBasedCollection(pbcWithPromoProto)

        with(pbcWithPromo.productBasedCollectionPromos.single()) {
            assertThat(type).isEqualTo(ProductBasedCollectionPromo.Type.FREE_DISPLAY)
            assertThat(qualificationType).isEqualTo(MINIMUM_AMOUNT)
            assertThat(minimumOrderAmount).isEqualToUSD(200_00L)
            assertThat(isActive).isTrue()
            assertDefaultDisplayProductMetadata(displayProductMetadata!!)
        }
    }

    @Test
    @RunJobs
    fun `getting product based collection for brand includes promos`() {
        val pbc = brandUserTester.getBrandProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        assertThat(pbc.productBasedCollectionPromos).isNotEmpty()

        val pbcPromo = pbc.productBasedCollectionPromos.single()

        with(pbcPromo) {
            assertThat(token).isNotNull()
            assertThat(token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>()).isNotNull()
            assertThat(token).startsWith("pbcp")
            assertThat(type).isEqualTo(ProductBasedCollectionPromo.Type.FREE_DISPLAY)
            assertThat(qualificationType).isEqualTo(MINIMUM_AMOUNT)
            assertThat(minimumOrderAmount).isEqualToUSD(200_00L)
            assertThat(isActive).isTrue()
            assertDefaultDisplayProductMetadata(displayProductMetadata!!)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbDisplayProduct = ProductBasedCollectionQueries.findByToken(session, pbc.token!!)
                .promos.single().freeDisplayProduct.product.accessReplicatedAsNotNull()

            with(dbDisplayProduct) {
                assertThat(this.token.id).isEqualTo(freeDisplayProduct.token!!)
                assertThat(this.states.state).isEqualTo(Product.State.DELETED)
                assertThat(this.states.lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
                assertThat(this.merchandisingType).isEqualTo(Product.MerchandisingType.DISPLAY)
                assertThat(this.optionsIncludingDeleted).hasSize(1)
            }
        }

        val source = productCreationSourceTestUtils.findForProduct(freeDisplayProduct.token!!)
        assertThat(source?.createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY)
    }

    @Test
    fun `retailers can see active promo`() {
        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        val rpbc = retailerUserTester.getRetailerProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        assertThat(rpbc.activeDisplayPromo).isNotNull()

        val freeDisplayProductToken = freeDisplayProduct.token!!
        with(rpbc.activeDisplayPromo!!) {
            assertThat(token).isNotNull()
            assertThat(token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>()).isNotNull()
            assertThat(token).startsWith("pbcp")
            assertThat(type).isEqualTo(ProductBasedCollectionPromo.Type.FREE_DISPLAY)
            assertThat(qualificationType).isEqualTo(MINIMUM_AMOUNT)
            assertThat(minimumOrderAmount).isEqualToUSD(200_00L)
            assertThat(freeDisplayProduct!!.tile).isNotNull()
            assertThat(freeDisplayProduct!!.tile!!.product!!.token).isEqualTo(freeDisplayProductToken)
            assertThat(freeDisplayProduct!!.tile!!.selectedProductOptionToken).isNotNull()
            assertDefaultDisplayProductMetadata(freeDisplayProduct!!.metadata!!)
        }
    }

    @Test
    fun `brands see human readable promo text in order line item`() {
        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        val displayProductTile = retailerUserTester.getRetailerProductBasedCollectionDisplayProductTile(
            token = productBasedCollection.token!!.toToken(),
        )
        retailerUserTester.addDisplayProductToCartV2(
            displayProductTile = displayProductTile,
            productsToAddToCart = listOf(collectionProduct1),
            casesProductsToAddToCart = 20L,
        )

        val brandOrderToken = retailerUserTester.submitOrder()
            .advanceToDelivered()
            .getBrandOrder().token!!

        val payoutSummary = brandUserTester.getPayoutSummary(brandOrderToken).summary!!

        assertThat(payoutSummary.orderLineItems.single { it.type == DISCOUNT }.primaryText)
            .isEqualTo("${freeDisplayProduct.name} (Free)")
        assertThat(payoutSummary.orderTotal!!.amount).isEqualToUSD(400_00L) // 20 * 20
    }

    @Test
    @RunJobs
    fun `checkout and payout independently handle displays from multiple collections`() {
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        val brandToken = brandBuilderProvider.get()
            .payoutTerm(PayoutTermEnum.PayoutTerm.ACH_NEXT_DAY)
            .build().token!!
        val brandUser = brandUserTesterFactory.signUp(brandToken) {
            addPayoutInstrument()
        }
        val firstCollectionProduct = productBuilderProvider.get()
            .setName("First Collection Product")
            .setPricesByWholesale(20_00L)
            .setUnitMultiplier(1L)
            .build(brandToken.toToken())
        val secondCollectionProduct = productBuilderProvider.get()
            .setName("Second Collection Product")
            .setPricesByWholesale(25_00L)
            .setUnitMultiplier(1L)
            .build(brandToken.toToken())

        val firstThumbnailImage = brandUser.uploadImage()
        val firstCollectionProto = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
            products = listOf(firstCollectionProduct),
            brandToken = brandToken,
            thumbnailImage = firstThumbnailImage,
        )
        val firstDisplayMetadata = firstCollectionProto.productBasedCollectionPromos.single().displayProductMetadata!!
        val firstUpdatedDisplayMetadata = firstDisplayMetadata.copy(
            name = "First Display",
            productSku = "FIRST-DISPLAY",
        )
        val firstDisplayPromo = firstCollectionProto.productBasedCollectionPromos.single().copy(
            displayProductMetadata = firstUpdatedDisplayMetadata,
        )
        val firstCollection = brandUser.createProductBasedCollection(
            firstCollectionProto.copy(
                name = "First Collection",
                productBasedCollectionPromos = listOf(firstDisplayPromo),
            ),
        )

        val secondThumbnailImage = brandUser.uploadImage()
        val secondCollectionProto = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
            products = listOf(secondCollectionProduct),
            brandToken = brandToken,
            thumbnailImage = secondThumbnailImage,
        )
        val secondDisplayMetadata = secondCollectionProto.productBasedCollectionPromos.single().displayProductMetadata!!
        val secondUpdatedDisplayMetadata = secondDisplayMetadata.copy(
            name = "Second Display",
            displayValue = moneyOf(7_00L, CurrencyUnit.USD),
            productSku = "SECOND-DISPLAY",
        )
        val secondDisplayPromo = secondCollectionProto.productBasedCollectionPromos.single().copy(
            displayProductMetadata = secondUpdatedDisplayMetadata,
        )
        val secondCollection = brandUser.createProductBasedCollection(
            secondCollectionProto.copy(
                name = "Second Collection",
                productBasedCollectionPromos = listOf(secondDisplayPromo),
            ),
        )

        val firstDisplayTile = retailerUserTester.getRetailerProductBasedCollectionDisplayProductTile(
            firstCollection.token!!.toToken(),
        )
        val secondDisplayTile = retailerUserTester.getRetailerProductBasedCollectionDisplayProductTile(
            secondCollection.token!!.toToken(),
        )

        retailerUserTester.addDisplayProductToCartV2(
            displayProductTile = firstDisplayTile,
            productsToAddToCart = listOf(firstCollectionProduct),
            casesProductsToAddToCart = 10L,
        )
        retailerUserTester.addDisplayProductToCartV2(
            displayProductTile = secondDisplayTile,
            productsToAddToCart = listOf(secondCollectionProduct),
            casesProductsToAddToCart = 8L,
        )

        val orderTester = retailerUserTester.submitOrder()
        orderTester.advanceToDelivered()
        val brandOrder = orderTester.getBrandOrderByBrand(brandToken)
        val firstDisplayItem = brandOrder.orderItems.single {
            it.productToken == firstDisplayTile.product!!.token
        }
        val secondDisplayItem = brandOrder.orderItems.single {
            it.productToken == secondDisplayTile.product!!.token
        }
        val brandOrderDetails = brandUser.getBrandOrderDetails(brandOrder.token!!)
        val firstDisplayItemDetails = brandOrderDetails.items.single {
            it.productToken == firstDisplayTile.product!!.token
        }
        val secondDisplayItemDetails = brandOrderDetails.items.single {
            it.productToken == secondDisplayTile.product!!.token
        }

        assertThat(firstDisplayItem.retailerPrice).isEqualToUSD(0L)
        assertThat(secondDisplayItem.retailerPrice).isEqualToUSD(0L)
        assertThat(firstDisplayItemDetails.productOptionType).isEqualTo(ProductOption.Type.DISPLAY)
        assertThat(secondDisplayItemDetails.productOptionType).isEqualTo(ProductOption.Type.DISPLAY)

        val firstDisplayCollection = retailerUserTester.getProductBasedCollectionTokenForDisplayProduct(
            firstDisplayTile.product!!.token!!.toToken(),
        )
        val secondDisplayCollection = retailerUserTester.getProductBasedCollectionTokenForDisplayProduct(
            secondDisplayTile.product!!.token!!.toToken(),
        )
        assertThat(firstDisplayCollection.productBasedCollectionToken).isEqualTo(firstCollection.token)
        assertThat(secondDisplayCollection.productBasedCollectionToken).isEqualTo(secondCollection.token)

        val payoutSummaryBeforeClawback = brandUser.getPayoutSummary(brandOrder.token!!).summary!!
        val firstDisplayDiscount = payoutSummaryBeforeClawback.orderLineItems.single {
            it.type == DISCOUNT && it.primaryText == "First Display (Free)"
        }
        val secondDisplayDiscount = payoutSummaryBeforeClawback.orderLineItems.single {
            it.type == DISCOUNT && it.primaryText == "Second Display (Free)"
        }
        assertThat(payoutSummaryBeforeClawback.orderLineItems.single { it.type == ITEM_SUBTOTAL }.amount)
            .isEqualToUSD(412_00L)
        assertThat(firstDisplayDiscount.amount).isEqualToUSD(5_00L)
        assertThat(firstDisplayDiscount.amountSign).isEqualTo(NEGATIVE)
        assertThat(secondDisplayDiscount.amount).isEqualToUSD(7_00L)
        assertThat(secondDisplayDiscount.amountSign).isEqualTo(NEGATIVE)
        assertThat(payoutSummaryBeforeClawback.orderTotal!!.amount).isEqualToUSD(400_00L)

        retailerUserTester.submitItemMissingReport(
            action = OrderItemIssueAction.CANCEL,
            brandOrderToken = brandOrder.token!!,
            itemToken = firstDisplayItem.token!!,
            quantity = 1L,
            note = "First display did not arrive",
        )
        clock.advance(10, TimeUnit.DAYS)
        taskRunner.runTask<ScheduledProcessDisputeExpiredIssueReportTask>()

        val payoutSummaryAfterClawback = brandUser.getPayoutSummary(brandOrder.token!!).summary!!
        val remainingDisplayDiscount = payoutSummaryAfterClawback.orderLineItems.single { it.type == DISCOUNT }
        assertThat(payoutSummaryAfterClawback.orderLineItems.single { it.type == DAMAGED_OR_MISSING }.amount)
            .isEqualToUSD(5_00L)
        assertThat(remainingDisplayDiscount.primaryText).isEqualTo("Second Display (Free)")
        assertThat(remainingDisplayDiscount.amount).isEqualToUSD(7_00L)
        assertThat(remainingDisplayDiscount.amountSign).isEqualTo(NEGATIVE)
        assertThat(payoutSummaryAfterClawback.orderTotal!!.amount).isEqualToUSD(400_00L)
    }

    @Test
    @RunJobs
    fun `order payout summary with missing free display item`() {
        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        val brand2Token = brandBuilderProvider.get()
            .payoutTerm(PayoutTermEnum.PayoutTerm.ACH_NEXT_DAY)
            .build().token!!
        val brandUserTester2 = brandUserTesterFactory.signUp(brand2Token) {
            addPayoutInstrument()
        }
        val thumbnailImage = brandUserTester2.uploadImage()

        val collectionProduct1 = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .setUnitMultiplier(1L)
            .build(brand2Token.toToken())
        val collectionProduct2 = productBuilderProvider.get()
            .setPricesByWholesale(30_00L)
            .setUnitMultiplier(1L)
            .build(brand2Token.toToken())

        val pbc2 = brandUserTester2.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(collectionProduct1, collectionProduct2),
                brandToken = brand2Token,
                thumbnailImage = thumbnailImage,
            ),
        )
        val displayProductTile = retailerUserTester.getRetailerProductBasedCollectionDisplayProductTile(
            token = pbc2.token!!.toToken(),
        )
        retailerUserTester.addDisplayProductToCartV2(
            displayProductTile = displayProductTile,
            productsToAddToCart = listOf(collectionProduct1),
            casesProductsToAddToCart = 20L,
        )

        // Make order
        val orderTester = retailerUserTester.submitOrder()
        orderTester.advanceToDelivered()
        val brandOrder = orderTester.getBrandOrderByBrand(brand2Token)
        val displayItemToken = brandOrder.orderItems.single { it.productName == "Self Standing Display" }.token!!

        // Report issues
        retailerUserTester.submitItemMissingReport(
            action = OrderItemIssueAction.CANCEL,
            brandOrderToken = brandOrder.token!!,
            itemToken = displayItemToken,
            quantity = 1,
            note = "could not find it in order",
            includesTester = false,
        )
        // Wait for dispute window to expire
        clock.advance(10, TimeUnit.DAYS)
        taskRunner.runTask<ScheduledProcessDisputeExpiredIssueReportTask>()

        val payoutSummary = brandUserTester2.getPayoutSummary(brandOrder.token!!).summary!!
        with(payoutSummary.orderLineItems) {
            assertThat(single { it.type == ITEM_SUBTOTAL }.amount).isEqualToUSD(405_00L) // 20*20 + 5
            assertThat(single { it.type == DAMAGED_OR_MISSING }.amount).isEqualToUSD(5_00L) // missing display
            assertThat(singleOrNull { it.type == DISCOUNT }).isNull()
        }
        assertThat(payoutSummary.orderTotal?.amount).isEqualToUSD(400_00L) // 20*20
    }

    @Test
    fun `brands see human readable promo text in order line item - FR`() {
        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        val eurBrandToken = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setShopCurrency(CurrencyUnit.EUR).build().token!!
        val eurBrandUser = brandUserTesterFactory.signUp(eurBrandToken, localeKey = FRENCH.toProto())

        val thumbnailImage = eurBrandUser.uploadImage()

        val collectionProduct1 = productBuilderProvider.get()
            .setPrices(
                listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(20_00L, EUR),
                        retailPrice = moneyOf(40_00L, EUR),
                    ),
                ),
            )
            .setUnitMultiplier(1L)
            .build(eurBrandToken.toToken())

        val productBasedCollection = eurBrandUser.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(collectionProduct1),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = eurBrandToken,
                thumbnailImage = thumbnailImage,
                currency = CurrencyUnit.EUR,
            ),
        )

        val freeDisplayProduct = transactor.callPrimary { session ->
            val dbDisplayProduct = ProductBasedCollectionPromoQueries.findPbcPromosByBrandToken(
                session = session,
                brandToken = eurBrandToken.toToken(),
            ).single().freeDisplayProduct.product.accessReplicatedAsNotNull()

            wireAdapter.toWire(dbDisplayProduct)
        }

        val displayProductTile = retailerUserTester.getRetailerProductBasedCollectionDisplayProductTile(
            token = productBasedCollection.token!!.toToken(),
        )
        retailerUserTester.addDisplayProductToCartV2(
            displayProductTile = displayProductTile,
            productsToAddToCart = listOf(collectionProduct1),
            casesProductsToAddToCart = 20L,
        )

        val brandOrderToken = retailerUserTester.submitOrder()
            .advanceToDelivered()
            .getBrandOrder().token!!

        val payoutSummary = eurBrandUser.getPayoutSummary(brandOrderToken).summary!!

        val expectedFrDisplayPromoString = stringTranslator.get(
            FRENCH,
            "brand_orders.payout_summary.free_display",
            freeDisplayProduct.name!!,
        )

        assertThat(payoutSummary.orderLineItems.single { it.type == DISCOUNT }.primaryText)
            .isEqualTo(expectedFrDisplayPromoString)
        assertThat(payoutSummary.orderTotal!!.amount).isEqualToEUR(400_00L) // 20 * 20
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `retailers can see active promo in their local language and currency`() {
        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        conversionRateRetriever.configureRate(USD, CAD, 1.5)
        conversionRateRetriever.configureRate(USD, EUR, 0.5)

        serviceEventFixture.createProductTranslation(
            productToken = freeDisplayProduct.token!!.toToken(),
            brandToken = brandUserTester.brandToken.toToken(),
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation("fr:Self Standing Display", Translation.State.TRANSLATED),
            descriptionTranslation = Translation("fr:Some Display Description", Translation.State.TRANSLATED),
        )
        val eurRetailerUser = retailerUserTesterFactory.signUp(country = "FRA", localeKey = LocaleKey.FRENCH)

        val rpbc = eurRetailerUser.getRetailerProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        assertThat(rpbc.activeDisplayPromo).isNotNull()
        with(rpbc.activeDisplayPromo!!) {
            assertThat(minimumOrderAmount).isEqualToEUR(100_00L) // 200 * 0.5 = 100
            assertThat(freeDisplayProduct!!.metadata!!.displayValue).isEqualToEUR(2_50L) // 5 * 0.5 = 2.5
            assertThat(freeDisplayProduct!!.metadata!!.material).isEqualTo("fr:Material: Gold and Silver")
            assertThat(freeDisplayProduct!!.metadata!!.name).isEqualTo("fr:Self Standing Display")
            assertThat(freeDisplayProduct!!.metadata!!.description).isEqualTo("fr:Some Display Description")
        }

        val canadianRetailerUser = retailerUserTesterFactory.signUp(country = "CAN")

        val canRpbc = canadianRetailerUser.getRetailerProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        assertThat(canRpbc.activeDisplayPromo).isNotNull()
        with(canRpbc.activeDisplayPromo!!) {
            assertThat(minimumOrderAmount).isEqualToCAD(300_00L) // 200 * 1.5 = 300
            assertThat(freeDisplayProduct!!.metadata!!.displayValue).isEqualToCAD(7_50L) // 5 * 1.5 = 7.5
            assertThat(freeDisplayProduct!!.metadata!!.material).isEqualTo("Material: Gold and Silver")
            assertThat(freeDisplayProduct!!.metadata!!.name).isEqualTo("Self Standing Display")
            assertThat(freeDisplayProduct!!.metadata!!.description).isEqualTo("Some Display Description")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `updating localizable text fields updates the translations`() {
        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        // Create French translations for the free display product
        serviceEventFixture.createProductTranslation(
            productToken = freeDisplayProduct.token!!.toToken(),
            brandToken = freeDisplayProduct.brandToken!!.toToken(),
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation(
                text = "fr:Self Standing Display",
                state = Translation.State.TRANSLATED,
            ),
            descriptionTranslation = Translation(
                text = "fr:Some Display Description",
                state = Translation.State.TRANSLATED,
            ),
        )

        val eurRetailerUser = retailerUserTesterFactory.signUp(country = "FRA", localeKey = LocaleKey.FRENCH)
        val rpbc = eurRetailerUser.getRetailerProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        assertThat(rpbc.activeDisplayPromo).isNotNull()
        with(rpbc.activeDisplayPromo!!.freeDisplayProduct!!.metadata!!) {
            assertThat(name).isEqualTo("fr:Self Standing Display")
            assertThat(description).isEqualTo("fr:Some Display Description")
            assertThat(material).isEqualTo("fr:Material: Gold and Silver")
        }

        val newPromoProto = productBasedCollectionPromo.copy(
            displayProductMetadata = productBasedCollectionPromo.displayProductMetadata!!.copy(
                name = "Some Updated Display Name",
                description = "Some Updated Display Description",
                material = null,
            ),
        )

        brandUserTester.updateProductBasedCollection(
            productBasedCollection.copy(
                productBasedCollectionPromos = listOf(newPromoProto),
            ),
        )

        // Update the product event to match the new display metadata
        serviceEventFixture.updateProduct(freeDisplayProduct.token!!.toToken()) { event ->
            event.copy(
                name = "Some Updated Display Name",
                description = "Some Updated Display Description",
            )
        }

        // Regenerate translations for all products including the updated display product
        serviceEventFixture.translateAllProducts(listOf(LocaleKey.FRENCH))

        val updatedRpbc = eurRetailerUser.getRetailerProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        assertThat(updatedRpbc.activeDisplayPromo).isNotNull()
        with(updatedRpbc.activeDisplayPromo!!.freeDisplayProduct!!.metadata!!) {
            assertThat(name).isEqualTo("fr:Some Updated Display Name")
            assertThat(description).isEqualTo("fr:Some Updated Display Description")
            assertThat(material).isNull()
        }

        val withMaterialPromoProto = productBasedCollectionPromo.copy(
            displayProductMetadata = productBasedCollectionPromo.displayProductMetadata!!.copy(
                material = "Some Updated Material",
            ),
        )

        brandUserTester.updateProductBasedCollection(
            productBasedCollection.copy(
                productBasedCollectionPromos = listOf(withMaterialPromoProto),
            ),
        )

        // Note: Material changes don't affect product name/description, so no translation updates needed here

        val withMaterialPbc = eurRetailerUser.getRetailerProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        assertThat(withMaterialPbc.activeDisplayPromo).isNotNull()
        assertThat(withMaterialPbc.activeDisplayPromo!!.freeDisplayProduct!!.metadata!!.material)
            .isEqualTo("fr:Some Updated Material")
    }

    @Test
    fun `brand from non-USA country can set minQualifyingAmount & displayPrice to non-USD currency`() {
        val eurBrandToken = brandBuilderProvider.get().setShopCurrency(CurrencyUnit.EUR).create().token!!
        val eurBrandUser = brandUserTesterFactory.create(eurBrandToken.toToken())
        val thumbnailImage = eurBrandUser.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(eurBrandToken.toToken())

        val euroPbcProto = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
            products = listOf(collectionProduct),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = eurBrandToken,
            thumbnailImage = thumbnailImage,
            currency = CurrencyUnit.EUR,
        )

        val euroPbc = eurBrandUser.createProductBasedCollection(euroPbcProto)

        with(euroPbc.productBasedCollectionPromos.single()) {
            assertThat(minimumOrderAmount).isEqualToEUR(200_00L)
            assertThat(displayProductMetadata!!.displayValue).isEqualToEUR(5_00L)
        }
    }

    @Test
    fun `brand cannot set promo prices in different currency`() {
        val euroPbcProto = with(productBasedCollection) {
            copy(
                productBasedCollectionPromos = listOf(
                    productBasedCollectionPromos.single().copy(
                        minimumOrderAmount = moneyOf(300_00L, CurrencyUnit.EUR),
                    ),
                ),
            )
        }
        assertThatThrownBy {
            brandUserTester.updateProductBasedCollection(euroPbcProto)
        }.isBadRequest("minOrderCurrencyUnit EUR does not match existing promo Currency Unit USD.")

        val euroDisplayValuePbcProto = with(productBasedCollection) {
            copy(
                productBasedCollectionPromos = listOf(
                    productBasedCollectionPromos.single().copy(
                        displayProductMetadata = productBasedCollectionPromos.single().displayProductMetadata!!.copy(
                            displayValue = moneyOf(25_00L, CurrencyUnit.EUR),
                        ),
                    ),
                ),
            )
        }
        assertThatThrownBy {
            brandUserTester.updateProductBasedCollection(euroDisplayValuePbcProto)
        }.isBadRequest("Display Currency Unit EUR does not match Brand's Shop Currency Unit USD")
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `brand can change shop currency and promo currencies are updated using backfill`() {
        conversionRateRetriever.configureRate(USD, EUR, 0.5)
        val adminUserTester = adminUserTesterFactory.getOrCreateDefault()
        val brandToken = brandUserTester.brandToken.toToken<BRAND>()

        adminUserTester.createOrUpdateBrand(Brand(token = brandToken.id, basedIn = Country.FRA.name))

        adminUserTester.changeShopCurrency(brandToken, CurrencyUnit.EUR)

        val frenchPbc = brandUserTester.getBrandProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!

        with(frenchPbc.productBasedCollectionPromos.single()) {
            assertThat(displayProductMetadata!!.displayValue).isEqualToEUR(2_50L)
            assertThat(minimumOrderAmount).isEqualToEUR(100_00L)
        }

        // reset back to USA
        adminUserTester.createOrUpdateBrand(Brand(token = brandToken.id, basedIn = Country.USA.name))
        adminUserTester.changeShopCurrency(brandToken, CurrencyUnit.USD)

        val englishPbc = brandUserTester.getBrandProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!

        with(englishPbc.productBasedCollectionPromos.single()) {
            assertThat(displayProductMetadata!!.displayValue).isEqualToUSD(5_00L)
            assertThat(minimumOrderAmount).isEqualToUSD(200_00L)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `brand can change shop currency and promo currencies are updated`() {
        conversionRateRetriever.configureRate(USD, EUR, 0.5)
        val adminUserTester = adminUserTesterFactory.getOrCreateDefault()
        val brandToken = brandUserTester.brandToken.toToken<BRAND>()

        adminUserTester.createOrUpdateBrand(Brand(token = brandToken.id, basedIn = Country.FRA.name))
        adminUserTester.changeShopCurrency(brandToken, CurrencyUnit.EUR)

        val frenchPbc = brandUserTester.getBrandProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!

        with(frenchPbc.productBasedCollectionPromos.single()) {
            assertThat(displayProductMetadata!!.displayValue).isEqualToEUR(2_50L)
            assertThat(minimumOrderAmount).isEqualToEUR(100_00L)
        }

        // reset back to USA
        adminUserTester.createOrUpdateBrand(Brand(token = brandToken.id, basedIn = Country.USA.name))
        adminUserTester.changeShopCurrency(brandToken, CurrencyUnit.USD)

        val englishPbc = brandUserTester.getBrandProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!

        with(englishPbc.productBasedCollectionPromos.single()) {
            assertThat(displayProductMetadata!!.displayValue).isEqualToUSD(5_00L)
            assertThat(minimumOrderAmount).isEqualToUSD(200_00L)
        }
    }

    @Test
    fun `inactive product based collection promos are only visible to the owning brand`() {
        val pbcWithInactivePromo = productBasedCollection.copy(
            productBasedCollectionPromos = listOf(
                productBasedCollectionPromo.copy(isActive = false),
            ),
        )
        brandUserTester.updateProductBasedCollection(pbcWithInactivePromo)

        val pbc = brandUserTester.getBrandProductBasedCollection(
            token = pbcWithInactivePromo.token!!.toToken(),
        ).productCollection!!
        assertThat(pbc.productBasedCollectionPromos).isNotEmpty()

        val rpbc = retailerUserTester.getRetailerProductBasedCollection(
            token = pbcWithInactivePromo.token!!.toToken(),
        ).productCollection!!
        assertThat(rpbc.activeDisplayPromo).isNull()
    }

    @Test
    fun `get endpoints doesn't return promos when none exist`() {
        val brandWithNoPromos = brandBuilderProvider.get().build()
        val brandUserWithNoPromos = brandUserTesterFactory.signUp(brandWithNoPromos.token!!)

        val thumbnailImage = brandUserWithNoPromos.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brandWithNoPromos)

        val pbcWithNoPromo = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandWithNoPromos.token!!,
                collectionProduct,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandWithNoPromos.token!!,
            thumbnailImage = thumbnailImage,
        )

        val pbcWithInactiveDisplayPromo = brandUserWithNoPromos.createProductBasedCollection(pbcWithNoPromo)

        val pbc = brandUserWithNoPromos.getBrandProductBasedCollection(
            token = pbcWithInactiveDisplayPromo.token!!.toToken(),
        ).productCollection!!
        assertThat(pbc.productBasedCollectionPromos).isEmpty()

        val rpbc = retailerUserTester.getRetailerProductBasedCollection(
            token = pbcWithInactiveDisplayPromo.token!!.toToken(),
        ).productCollection!!
        assertThat(rpbc.activeDisplayPromo).isNull()
    }

    @Test
    fun `brands can update display promos`() {
        val newDisplayProductImage = brandUserTester.uploadImage()

        val pbc = brandUserTester.getBrandProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        val oldImage = pbc.productBasedCollectionPromos.single().displayProductMetadata!!.image

        var updatedPbcPromo = ProductBasedCollectionPromo(
            token = pbc.productBasedCollectionPromos.single().token,
            type = ProductBasedCollectionPromo.Type.FREE_DISPLAY,
            qualificationType = MINIMUM_AMOUNT,
            minimumOrderAmount = moneyOf(30_00L, CurrencyUnit.USD),
            isActive = false,
            displayProductMetadata = DisplayProductMetadata(
                name = "Self UPDATED Standing Display",
                type = COUNTER,
                description = "Some UPDATED Display Description",
                material = "Material: UPDATED Gold and Silver",
                measurements = Measurements(length = 20.0, width = 20.0, height = 20.0),
                image = newDisplayProductImage,
                displayValue = moneyOf(10_00L, CurrencyUnit.USD),
            ),
        )

        var updatedPbc = pbc.copy(
            productBasedCollectionPromos = listOf(updatedPbcPromo),
        )

        productBasedCollection = brandUserTester.updateProductBasedCollection(updatedPbc)
        productBasedCollection = brandUserTester.updateProductBasedCollection(updatedPbc) // check idempotence

        // Type, material, displayValue are stored in backend, but name, description, measurements stored in catalog service
        // so we need to simulate these events. It's messy, but this is what happened in production.
        // There is initiate to move the product base collection to catalog service, which should simplify this.
        serviceEventFixture.updateProduct(freeDisplayProduct.token!!.toToken()) { event ->
            event.copy(
                name = "Self UPDATED Standing Display",
                description = "Some UPDATED Display Description",
            )
        }
        serviceEventFixture.updateProductTranslation(freeDisplayProduct.token!!.toToken(), LocaleKey.ENGLISH) { event ->
            event.copy(
                nameTranslation = Translation("Self UPDATED Standing Display", Translation.State.TRANSLATED),
                descriptionTranslation = Translation("Some UPDATED Display Description", Translation.State.TRANSLATED),
            )
        }
        serviceEventFixture.updateProductOption(freeDisplayProduct.options.single().token!!.toToken()) { event ->
            event.copy(
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    physicalMeasurements = Measurements(length = 20.0, width = 20.0, height = 20.0),
                ),
            )
        }

        updatedPbc = brandUserTester.getBrandProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!

        updatedPbcPromo = updatedPbc.productBasedCollectionPromos.single()
        with(updatedPbcPromo) {
            assertThat(token).isEqualTo(pbc.productBasedCollectionPromos.single().token)
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(30_00L, CurrencyUnit.USD))
            assertThat(isActive).isFalse()
        }
        with(updatedPbcPromo.displayProductMetadata!!) {
            assertThat(name).isEqualTo("Self UPDATED Standing Display")
            assertThat(type).isEqualTo(COUNTER)
            assertThat(material).isEqualTo("Material: UPDATED Gold and Silver")
            assertThat(description).isEqualTo("Some UPDATED Display Description")
            assertThat(measurements)
                .isEqualTo(Measurements(length = 20.0, width = 20.0, height = 20.0))
            assertThat(displayValue).isEqualToUSD(10_00L)
            assertThat(image!!.url).isNotEqualTo(oldImage!!.url)
            assertThat(image!!.url).isEqualTo(newDisplayProductImage.url)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `brand and retailer users are able to fetch collection for a display product`() {
        val displayProductToken = freeDisplayProduct.token!!.toToken<PRODUCT>()
        val pbcToken = productBasedCollection.token!!.toToken<PRODUCT_BASED_COLLECTION>()

        // Sanity check test setup
        assertThat(productBasedCollection.name!!).isEqualTo("Starter Collection")

        // Check brand response
        var response = brandUserTester.getProductBasedCollectionTokenForDisplayProduct(displayProductToken)
        with(response) {
            assertThat(this.productBasedCollectionToken!!).isEqualTo(pbcToken.id)
            assertThat(this.productBasedCollectionName!!).isEqualTo("Starter Collection")
        }

        // Check retailer response
        response = retailerUserTester.getProductBasedCollectionTokenForDisplayProduct(displayProductToken)
        with(response) {
            assertThat(this.productBasedCollectionToken!!).isEqualTo(pbcToken.id)
            assertThat(this.productBasedCollectionName!!).isEqualTo("Starter Collection")
        }

        val frenchRetailerUserTester = retailerUserTesterFactory.signUp(localeKey = LocaleKey.FRENCH)
        response = frenchRetailerUserTester.getProductBasedCollectionTokenForDisplayProduct(displayProductToken)
        with(response) {
            assertThat(this.productBasedCollectionToken!!).isEqualTo(pbcToken.id)
            assertThat(this.productBasedCollectionName!!).isEqualTo("fr:Starter Collection")
        }
    }

    @Test
    fun `collection for a display product is hidden from retailers when the brand is inactive`() {
        val displayProductToken = freeDisplayProduct.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            BrandQueries.findByToken(session, brandUserTester.brandToken).active = false
        }

        val retailerResponse = retailerUserTester.getProductBasedCollectionTokenForDisplayProduct(displayProductToken)
        with(retailerResponse) {
            assertThat(productBasedCollectionToken).isNull()
            assertThat(productBasedCollectionName).isNull()
        }

        val brandResponse = brandUserTester.getProductBasedCollectionTokenForDisplayProduct(displayProductToken)
        assertThat(brandResponse.productBasedCollectionToken).isEqualTo(productBasedCollection.token)
    }

    @Test
    fun `collection for a display product is hidden from retailers when the collection is archived`() {
        val displayProductToken = freeDisplayProduct.token!!.toToken<PRODUCT>()
        val currentCollection = brandUserTester.getBrandProductBasedCollection(
            token = productBasedCollection.token!!.toToken(),
        ).productCollection!!
        brandUserTester.updateProductBasedCollection(currentCollection.copy(state = ProductBasedCollectionState.ARCHIVED))

        val retailerResponse = retailerUserTester.getProductBasedCollectionTokenForDisplayProduct(displayProductToken)
        with(retailerResponse) {
            assertThat(productBasedCollectionToken).isNull()
            assertThat(productBasedCollectionName).isNull()
        }

        val brandResponse = brandUserTester.getProductBasedCollectionTokenForDisplayProduct(displayProductToken)
        assertThat(brandResponse.productBasedCollectionToken).isEqualTo(productBasedCollection.token)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `fetching collection token for a non-display product returns null`() {
        val productToken = productBuilderProvider.get()
            .build(brandUserTester.brandToken.toToken())
            .token!!.toToken<PRODUCT>()

        val response = brandUserTester.getProductBasedCollectionTokenForDisplayProduct(productToken)
        with(response) {
            assertThat(productBasedCollectionToken).isNull()
            assertThat(productBasedCollectionName).isNull()
        }

        assertThat(TestWarningAppender.takeLastMessage()!!).isEqualTo("Product $productToken is not a Display product.")
    }

    @Test
    fun `input validation for creating product based collection with display`() {
        val brand2 = brandBuilderProvider.get().build()
        val brandUserTester2 = brandUserTesterFactory.signUp(brand2.token!!)

        val thumbnailImage = brandUserTester2.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brand2)

        val validPbcDisplayProto = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
            products = listOf(collectionProduct),
            brandToken = brandUserTester2.brandToken,
            thumbnailImage = thumbnailImage,
        )

        val pbcPromo = validPbcDisplayProto.productBasedCollectionPromos.single()
        val productMetadata = pbcPromo.displayProductMetadata!!

        // Too many promos
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(pbcPromo, pbcPromo),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)
            .localizedMessageEquals(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION.localizedMessage()!!)

        // Missing / Invalid qualificationTypes
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(qualificationType = null)),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(qualificationType = MINIMUM_QUANTITY)),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing promo type
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(type = null)),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing isActive field
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(isActive = null)),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata entirely
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(displayProductMetadata = null)),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.type
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(type = null)),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.type
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(type = null)),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.description
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(description = null)),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(description = "")),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.value
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(displayValue = null)),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.measurements
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(measurements = null)),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.name
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(name = null)),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.image
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(image = null)),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Material too long
        assertThatThrownBy {
            val invalidPbc = validPbcDisplayProto.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(
                        displayProductMetadata = productMetadata.copy(
                            material = RandomStringUtils.randomAlphabetic(DISPLAY_MATERIAL_CHARACTER_LENGTH + 1),
                        ),
                    ),
                ),
            )

            brandUserTester2.createProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Sanity check that this valid proto is indeed valid
        val response = brandUserTester2.createProductBasedCollection(validPbcDisplayProto)
        assertThat(response.token).isNotNull()
        assertThat(response.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
        assertThat(response.productBasedCollectionPromos).hasSize(1)
    }

    @Test
    fun `creating product based collection with display does not require material field`() {
        val brand2 = brandBuilderProvider.get().build()
        val brandUserTester2 = brandUserTesterFactory.signUp(brand2.token!!)

        val thumbnailImage = brandUserTester2.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brand2)

        val validPbcDisplayProto = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
            products = listOf(collectionProduct),
            brandToken = brandUserTester2.brandToken,
            thumbnailImage = thumbnailImage,
        )

        val pbcPromo = validPbcDisplayProto.productBasedCollectionPromos.single()
        val displayProductMetadata = pbcPromo.displayProductMetadata!!.copy(material = null)

        val updatedPbcDisplayProto = validPbcDisplayProto.copy(
            productBasedCollectionPromos = listOf(pbcPromo.copy(displayProductMetadata = displayProductMetadata)),
        )

        val response = brandUserTester2.createProductBasedCollection(updatedPbcDisplayProto)
        with(response) {
            assertThat(this.token).isNotNull()
            assertThat(this.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
            assertThat(this.productBasedCollectionPromos).hasSize(1)
            assertThat(this.productBasedCollectionPromos.single().displayProductMetadata!!.material).isNull()
        }
    }

    @Test
    fun `input validation for updating product based collection with display`() {
        val pbcPromo = productBasedCollectionPromo
        val productMetadata = pbcPromo.displayProductMetadata!!

        // Too many promos
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(pbcPromo, pbcPromo),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing / Invalid qualificationTypes
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(qualificationType = null)),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(qualificationType = MINIMUM_QUANTITY)),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing promo type
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(type = null)),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing isActive field
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(isActive = null)),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata entirely
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(pbcPromo.copy(displayProductMetadata = null)),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.type
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(type = null)),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.type
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(type = null)),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.description
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(description = null)),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(description = "")),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.value
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(displayValue = null)),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.measurements
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(measurements = null)),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.name
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(name = null)),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Missing displayProductMetadata.image
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(displayProductMetadata = productMetadata.copy(image = null)),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Material too long
        assertThatThrownBy {
            val invalidPbc = productBasedCollection.copy(
                productBasedCollectionPromos = listOf(
                    pbcPromo.copy(
                        displayProductMetadata = productMetadata.copy(
                            material = RandomStringUtils.randomAlphabetic(DISPLAY_MATERIAL_CHARACTER_LENGTH + 1),
                        ),
                    ),
                ),
            )

            brandUserTester.updateProductBasedCollection(invalidPbc)
        }.isServiceException(PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)

        // Stale request that resends the saved promo without its token
        assertThatThrownBy {
            val stalePbc = productBasedCollection.copy(
                name = "Renamed collection",
                productBasedCollectionPromos = listOf(pbcPromo.copy(token = null)),
            )

            brandUserTester.updateProductBasedCollection(stalePbc)
        }.isBadRequest("Request is missing an existing ProductBasedCollectionPromo")
        assertThat(
            brandUserTester.getBrandProductBasedCollection(productBasedCollection.token!!.toToken())
                .productCollection!!
                .name,
        ).isEqualTo(productBasedCollection.name)

        val validPbc = productBasedCollection.copy(
            productBasedCollectionPromos = listOf(
                pbcPromo.copy(displayProductMetadata = productMetadata.copy(material = null)),
            ),
        )
        var response = brandUserTester.updateProductBasedCollection(validPbc)
        assertThat(response.productBasedCollectionPromos.single().displayProductMetadata!!.material).isNull()

        // Sanity check that this valid proto is indeed valid
        response = brandUserTester.updateProductBasedCollection(productBasedCollection)
        assertThat(response.token).isNotNull()
        assertThat(response.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
        assertThat(response.productBasedCollectionPromos).hasSize(1)
    }

    @Test
    fun `display product SKU can be changed after creation`() {
        val brandWithNoPromos = brandBuilderProvider.get().build()
        val brandUserWithNoPromos = brandUserTesterFactory.signUp(brandWithNoPromos.token!!)

        val thumbnailImage = brandUserWithNoPromos.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brandWithNoPromos)

        val pbcPromo = productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(thumbnailImage)
        val pbcPromoWithInitialSku = pbcPromo.copy(
            displayProductMetadata = pbcPromo.displayProductMetadata!!.copy(productSku = "initial sku"),
        )

        val pbcProto = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandWithNoPromos.token!!,
                collectionProduct,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandWithNoPromos.token!!,
            thumbnailImage = thumbnailImage,
            productBasedCollectionPromos = listOf(pbcPromoWithInitialSku),
        )

        var productBasedCollection = brandUserWithNoPromos.createProductBasedCollection(pbcProto)
        assertThat(productBasedCollection.productBasedCollectionPromos).hasSize(1)

        var displayProductMetadata = productBasedCollection.productBasedCollectionPromos.single().displayProductMetadata!!
        with(displayProductMetadata) {
            assertThat(this.type).isEqualTo(DisplayProductMetadata.Type.SELF_STANDING)
            assertThat(this.material).isEqualTo("Material: Gold and Silver")
            assertThat(this.name).isEqualTo("Self Standing Display")
            assertThat(this.description).isEqualTo("Some Display Description")
            assertThat(this.measurements).isEqualTo(Measurements(length = 10.0, width = 10.0, height = 10.0))
            assertThat(this.displayValue).isEqualToUSD(5_00L)
            assertThat(this.productSku).isEqualTo("initial sku")
        }

        // Set a SKU where none existed
        val pbcPromoWithUpdatedSku = productBasedCollection.productBasedCollectionPromos.single().copy(
            displayProductMetadata = pbcPromo.displayProductMetadata!!.copy(productSku = "NewSku"),
        )

        val pbcWithPromoProto = productBasedCollection.copy(
            productBasedCollectionPromos = listOf(pbcPromoWithUpdatedSku),
        )

        productBasedCollection = brandUserWithNoPromos.updateProductBasedCollection(pbcWithPromoProto)

        displayProductMetadata = productBasedCollection.productBasedCollectionPromos.single().displayProductMetadata!!
        with(displayProductMetadata) {
            assertThat(this.type).isEqualTo(DisplayProductMetadata.Type.SELF_STANDING)
            assertThat(this.material).isEqualTo("Material: Gold and Silver")
            assertThat(this.name).isEqualTo("Self Standing Display")
            assertThat(this.description).isEqualTo("Some Display Description")
            assertThat(this.measurements).isEqualTo(Measurements(length = 10.0, width = 10.0, height = 10.0))
            assertThat(this.displayValue).isEqualToUSD(5_00L)
            assertThat(this.productSku).isEqualTo("NewSku")
        }

        // Edit an existing SKU
        val pbcPromoWithUpdatedSku2 = productBasedCollection.productBasedCollectionPromos.single().copy(
            displayProductMetadata = pbcPromo.displayProductMetadata!!.copy(productSku = "AnotherSku"),
        )

        val pbcWithPromoProto2 = productBasedCollection.copy(
            productBasedCollectionPromos = listOf(pbcPromoWithUpdatedSku2),
        )

        productBasedCollection = brandUserWithNoPromos.updateProductBasedCollection(pbcWithPromoProto2)

        displayProductMetadata = productBasedCollection.productBasedCollectionPromos.single().displayProductMetadata!!
        assertThat(displayProductMetadata.productSku).isEqualTo("AnotherSku")
    }

    // This tests asserts against the values in test scenario
    private fun assertDefaultDisplayProductMetadata(displayProductMetadata: DisplayProductMetadata) {
        with(displayProductMetadata) {
            assertThat(type).isEqualTo(DisplayProductMetadata.Type.SELF_STANDING)
            assertThat(material).isEqualTo("Material: Gold and Silver")
            assertThat(name).isEqualTo("Self Standing Display")
            assertThat(description).isEqualTo("Some Display Description")
            assertThat(measurements).isEqualTo(Measurements(length = 10.0, width = 10.0, height = 10.0))
            assertThat(displayValue).isEqualToUSD(5_00L)
            assertThat(productSku).isEqualTo("PYA12")
        }
    }
}
