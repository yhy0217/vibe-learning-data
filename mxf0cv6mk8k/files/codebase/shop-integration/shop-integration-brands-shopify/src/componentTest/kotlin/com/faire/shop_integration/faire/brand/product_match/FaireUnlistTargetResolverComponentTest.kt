package com.faire.shop_integration.faire.brand.product_match

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.measurements.Measurements
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosProductPersistor
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val SECOND_SHOP_ID = "other-test-shop"
private const val EXTRA_SKU = "extra-sku"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireUnlistTargetResolverComponentTest {
    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            @Provides
            @Named("brandPosProductOptionImportEnableListeners")
            fun provideEnableListeners(): Boolean = false
        },
    )

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifyDbPosProductPersistor: ShopifyDbPosProductPersistor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var brandProductOptionMatchFactory: DbBrandProductOptionMatch.Factory

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()

        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `does not unlist when a matched variant was recreated as an unmatched live sibling`() {
        val posProductId = createSingleMatchedProduct()
        val faireProductToken = getSingleFaireProductToken()
        val matchedPosOptionId = getPosProductOptionIdForMatchedToken(faireProductToken)
        addUnmatchedPosVariant(posProductId)
        deletePosOption(matchedPosOptionId)

        assertThat(resolveUnlistTargets(setOf(matchedPosOptionId))).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `unlists when the pos product is deleted`() {
        val posProductId = createSingleMatchedProduct()
        val faireProductToken = getSingleFaireProductToken()
        val matchedPosOptionId = getPosProductOptionIdForMatchedToken(faireProductToken)
        transactor.callPrimary { session ->
            session.load(posProductId).deleted = true
        }

        assertProductUnlisted(faireProductToken, resolveUnlistTargets(setOf(matchedPosOptionId)))
    }

    @Test
    fun `unlists when every pos variant is deleted`() {
        val posProductId = createSingleMatchedProduct()
        val faireProductToken = getSingleFaireProductToken()
        val deletedPosOptionIds = transactor.callPrimary { session ->
            session.load(posProductId).options.onEach { it.delete() }.mapToSet { it.id }
        }

        assertProductUnlisted(faireProductToken, resolveUnlistTargets(deletedPosOptionIds))
    }

    @Test
    fun `unlists when the only live sibling is in the deleted option set`() {
        val posProductId = createSingleMatchedProduct()
        val faireProductToken = getSingleFaireProductToken()
        val matchedPosOptionId = getPosProductOptionIdForMatchedToken(faireProductToken)
        addUnmatchedPosVariant(posProductId)
        deletePosOption(matchedPosOptionId)
        val unmatchedLivePosOptionId = getLivePosOptionIds(posProductId).single()

        assertProductUnlisted(
            faireProductToken,
            resolveUnlistTargets(setOf(matchedPosOptionId, unmatchedLivePosOptionId)),
        )
    }

    @Test
    fun `does not unlist when one of two matched pos products is deleted`() {
        val firstPosProductId = createSingleMatchedProduct(productId = 1)
        val faireProductToken = getSingleFaireProductToken()
        val firstMatchedPosOptionId = getPosProductOptionIdForMatchedToken(faireProductToken)
        val secondPosProductId = createSingleMatchedProduct(productId = 2)
        addUnmatchedPosVariant(secondPosProductId)
        addFaireOptionMatchedToPosProduct(faireProductToken, "999")
        transactor.callPrimary { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .single { it.faire_product_option.sku == EXTRA_SKU }
                .faire_product_option
                .lifecycle_state2 = Product.LifecycleState.SOFT_DELETED
            session.load(firstPosProductId).deleted = true
        }

        assertThat(resolveUnlistTargets(setOf(firstMatchedPosOptionId))).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `does not unlist when the only live pos backing is on a soft-deleted faire option`() {
        val posProductId = createSingleMatchedProduct()
        val faireProductToken = getSingleFaireProductToken()
        addUnmatchedPosVariant(posProductId)
        addFaireOptionMatchedToPosProduct(faireProductToken, "999")
        val extraPosOptionId = getPosProductOptionIdForSku(EXTRA_SKU)
        deletePosOption(extraPosOptionId)
        transactor.callPrimary { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first {
                    it.faire_product_option.productToken == faireProductToken &&
                        it.faire_product_option.sku != EXTRA_SKU
                }
                .faire_product_option
                .lifecycle_state2 = Product.LifecycleState.SOFT_DELETED
        }

        assertThat(resolveUnlistTargets(setOf(extraPosOptionId))).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `unlists when the only live pos match belongs to a different brand link`() {
        val firstPosProductId = createSingleMatchedProduct(productId = 1)
        val faireProductToken = getSingleFaireProductToken()
        val firstMatchedPosOptionId = getPosProductOptionIdForMatchedToken(faireProductToken)
        val brandLinkId = brandsPosTester.getBrandLinkId()
        val secondPosProductId = createSingleMatchedProduct(productId = 2)
        addUnmatchedPosVariant(secondPosProductId)
        addFaireOptionMatchedToPosProduct(faireProductToken, "999")
        val secondBrandLinkId = addSecondBrandLink()

        transactor.callPrimary { session ->
            val extraMatch = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
                .single { it.faire_product_option.sku == EXTRA_SKU }
            extraMatch.brand_link = session.load(secondBrandLinkId)
            session.update(extraMatch)
            session.flush()
            brandProductOptionMatchFactory.create(
                session = session,
                brandLink = session.load(brandLinkId),
                dbFaireBrandProductOption = extraMatch.faire_product_option,
            )
            session.load(firstPosProductId).deleted = true
        }

        assertProductUnlisted(
            faireProductToken,
            resolveUnlistTargets(
                deletedPosOptionIds = setOf(firstMatchedPosOptionId),
                brandLinkId = brandLinkId,
            ),
        )
    }

    @Test
    fun `unlists when the match has a null pos product option`() {
        createSingleMatchedProduct()
        val faireProductToken = getSingleFaireProductToken()
        val deletedPosOptionId = transactor.callPrimary { session ->
            val match = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
            val posOptionId = match.pos_product_option!!.id
            match.pos_product_option = null
            session.update(match)
            posOptionId
        }

        val targets = transactor.callReplicaReadOnly { session ->
            FaireUnlistTargetResolver.resolveUnlistTargets(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                deletedPosOptionIds = setOf(deletedPosOptionId),
                matchesForDeletedPosOptions = BrandProductOptionMatchQueries.findByBrandLinkId(
                    session,
                    brandsPosTester.getBrandLinkId(),
                ).filter { it.faire_product_option.productToken == faireProductToken },
            )
        }

        assertProductUnlisted(faireProductToken, targets)
    }

    private fun resolveUnlistTargets(
        deletedPosOptionIds: Collection<Id<DbPosProductOption>>,
        brandLinkId: Id<DbBrandLink> = brandsPosTester.getBrandLinkId(),
    ): FaireUnlistTargets {
        return transactor.callReplicaReadOnly { session ->
            FaireUnlistTargetResolver.resolveUnlistTargets(
                session = session,
                brandLinkId = brandLinkId,
                deletedPosOptionIds = deletedPosOptionIds.toSet(),
                matchesForDeletedPosOptions = BrandProductOptionMatchQueries.getByPosOptionIds(
                    session = session,
                    brandLinkId = brandLinkId,
                    posOptionIds = deletedPosOptionIds,
                ),
            )
        }
    }

    private fun assertProductUnlisted(faireProductToken: Token<PRODUCT>, targets: FaireUnlistTargets) {
        with(targets) {
            assertThat(productTokens).containsExactly(faireProductToken)
            assertThat(optionTargets).isEmpty()
        }
    }

    private fun createSingleMatchedProduct(productId: Long = 1): Id<DbPosProduct> {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = productId))
        shopifyIntegrationTester.runPullTasks()
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(productSelectionType = ALL_PRODUCTS, productCreationLifecycleState = DRAFT),
        )
        return getPosProductIdForExternalId(productId.toString())
    }

    private fun getSingleFaireProductToken(): Token<PRODUCT> {
        return brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().token!!.toToken()
    }

    private fun getPosProductOptionIdForMatchedToken(faireProductToken: Token<PRODUCT>): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
                .pos_product_option!!.id
        }
    }

    private fun getPosProductOptionIdForSku(sku: String): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .single { it.faire_product_option.sku == sku }
                .pos_product_option!!.id
        }
    }

    private fun getPosProductIdForExternalId(externalId: String): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, externalId).id
        }
    }

    private fun getLivePosOptionIds(posProductId: Id<DbPosProduct>): Set<Id<DbPosProductOption>> {
        return transactor.callPrimaryReadOnly { session ->
            session.load(posProductId).options.filter { !it.deleted }.mapToSet { it.id }
        }
    }

    private fun deletePosOption(posOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            session.load(posOptionId).delete()
        }
    }

    private fun addUnmatchedPosVariant(posProductId: Id<DbPosProduct>) {
        clock.advance(1L, TimeUnit.MINUTES)
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbPosLink = PosLinkQueries.findById(session, brandsPosTester.posLinkId!!)!!
            val shopifyProduct = shopifyClient.products.values.first {
                it.id!!.toString() == dbPosProduct.external_id
            }
            val newVariant = ShopifyProductVariant(
                id = 999,
                updatedAt = clock.currentInstant().toString(),
                option1 = "Unmatched Variant",
                sku = "SKU-999",
                weight = 1.0,
                weightUnit = "lb",
            )
            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant().toString(),
                variants = shopifyProduct.variants + newVariant,
                options = listOf(
                    shopifyProduct.options.single().copy(
                        values = (shopifyProduct.variants + newVariant).mapNotNull { it.option1 },
                    ),
                ),
            )
            shopifyDbPosProductPersistor.updateProduct(
                session = session,
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                shopifyProduct = updatedProduct,
                useCompareAtPriceIfMeetsCriteria = true,
                shouldUndeleteProduct = false,
            )
        }
    }

    private fun addFaireOptionMatchedToPosProduct(
        faireProductToken: Token<PRODUCT>,
        posOptionExternalId: String,
    ) {
        val extraOptionEvent = serviceEventFixture.createProductOption(
            name = "Extra",
            productToken = faireProductToken,
            brandToken = brandsPosTester.brandToken,
            lifecycleState = LifecycleState.PUBLISHED,
            prices = listOf(),
            measurements = Measurements(),
            brandCode = EXTRA_SKU,
            productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Style", value = "Extra")),
        )
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProductToken,
            productOptionToken = extraOptionEvent.token,
            onHandQuantity = InventoryQuantity.Untracked,
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(extraOptionEvent.token, posOptionExternalId, releaseConflictingMatches = true)
    }

    private fun addSecondBrandLink(): Id<DbBrandLink> {
        shopifyAppLinker.installSalesChannelApp(SECOND_SHOP_ID)
        return transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session = session,
                shopifyStoreId = ShopifyStoreId.fromMerchantId(SECOND_SHOP_ID),
            )!!
            brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandsPosTester.brandToken),
                importProductsToFaireAsPublished = false,
            ).id
        }
    }
}
