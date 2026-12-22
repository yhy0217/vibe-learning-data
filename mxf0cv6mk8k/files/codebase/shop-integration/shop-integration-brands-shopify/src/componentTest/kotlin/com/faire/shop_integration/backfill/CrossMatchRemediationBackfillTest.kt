package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.products.deleteProduct
import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobLocker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.load
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductVariation
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.addVariants
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportLock
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.DbBrandPosProductOptionImportMetadata
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionTable
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosProductPersistor
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val S3_FILE_NAME = "cross_match_remediation.jsonl"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class CrossMatchRemediationBackfillTest {
    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            @Provides
            @Named("brandPosProductOptionImportEnableListeners")
            fun provideEnableListeners(): Boolean = false
        },
    )

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifyDbPosProductPersistor: ShopifyDbPosProductPersistor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: FakeEnv

    // ponytail: plain Gson (not the injected snake_case-policy one) since remediationItemsJson
    // is documented and parsed as camelCase by CrossMatchRemediationBackfill.
    private val gson = Gson()

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        // This test file drives product creation explicitly via createBrandCatalogImport/ProductBuilder.
        // Auto-creation would otherwise fire during runPullTasks() and pre-match a Faire product to the
        // POS product before that setup runs, making match-count assertions wrong (see BrandCatalogImportFilteringTest
        // for the same disable).
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `resolves true-duplicate cross match and deletes stale product when commitDeletes is true`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
        assertThat(countActiveOptionsForProduct(survivorToken)).isEqualTo(1)
    }

    @Test
    fun `resolves distinct-product cross match by importing stray variants onto survivor`() {
        val (posProductId, survivorToken, staleToken) = setupDistinctProductCrossMatch()

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getMatchedPosOptionCountForSurvivor(posProductId, survivorToken)).isEqualTo(2)
        assertThat(countActiveOptionsForProduct(survivorToken)).isEqualTo(2)
        assertThat(getProductLifecycleState(staleToken)).isEqualTo(SOFT_DELETED)
    }

    @Test
    fun `when another variant import holds the product lock, fails the batch for a retry without deleting the stale product`() {
        val (posProductId, survivorToken, staleToken) = setupDistinctProductCrossMatch()

        val lockAcquisitionResult = refreshableGlobalLock.tryAcquire(
            lockName = BrandPosProductOptionImportLock.name(brandsPosTester.brandLinkToken!!, posProductId),
            lockDuration = JobLocker.DEFAULT_LOCK_DURATION,
        ) {
            assertThatThrownBy {
                runBackfill(
                    posProductId = posProductId,
                    survivorToken = survivorToken,
                    staleTokens = listOf(staleToken),
                    commitDeletes = true,
                )
            }.isInstanceOfSatisfying(Throwable::class.java) { thrown ->
                assertThat(generateSequence(thrown) { it.cause }.toList()).anySatisfy { cause ->
                    assertThat(cause)
                        .isInstanceOf(RetriableCrossMatchRemediationException::class.java)
                        .hasMessageContaining("Variant import lock unavailable")
                }
            }
        }

        assertThat(lockAcquisitionResult).isInstanceOf(LockAcquisitionResult.Held::class.java)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `does not delete stale products when verification fails`() {
        val (posProductId, survivorToken, staleToken) = setupDistinctProductCrossMatch()
        addUnmatchedPosVariant(posProductId)

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
        assertThat(countIgnoredMatchesForStaleProduct(staleToken, posProductId)).isGreaterThanOrEqualTo(1)
    }

    @Test
    fun `dry run makes no writes`() {
        val (posProductId, survivorToken, staleToken) = setupDistinctProductCrossMatch()
        val staleMatchStatusBefore = getMatchStatusForStaleProduct(staleToken)

        backfila.createDryRun<CrossMatchRemediationBackfill>(
            parameters = buildParams(
                posProductId = posProductId,
                survivorToken = survivorToken,
                staleTokens = listOf(staleToken),
                commitDeletes = true,
            ),
        ).execute()

        assertThat(getMatchStatusForStaleProduct(staleToken)).isEqualTo(staleMatchStatusBefore)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(2)
    }

    @Test
    fun `skips POS product that is not cross-matched`() {
        val posProductId = createSingleMatchedProduct()
        val survivorToken = getSingleFaireProductToken()
        val staleToken = createFaireProduct(
            brandCode = "unused",
            variationValue = "Z",
        ).token!!.toToken<PRODUCT>()

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `aborts when nothing is currently matched to the POS product`() {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))
        shopifyIntegrationTester.runPullTasks()
        val posProductId = getPosProductIdForExternalId("1")

        val survivorToken = createFaireProduct(
            brandCode = "unmatched-survivor",
            variationValue = "S",
        ).token!!.toToken<PRODUCT>()
        val staleToken = createFaireProduct(
            brandCode = "unmatched-stale",
            variationValue = "T",
        ).token!!.toToken<PRODUCT>()
        brandsPosTester.runFaireBrandPullTasks()

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(0)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `aborts when survivor token is not among matched products`() {
        val (posProductId, survivorToken, staleToken) = setupDistinctProductCrossMatch()
        val unrelatedProductToken = createFaireProduct(
            brandCode = "unrelated",
            variationValue = "U",
        ).token!!.toToken<PRODUCT>()
        brandsPosTester.runFaireBrandPullTasks()

        runBackfill(
            posProductId = posProductId,
            survivorToken = unrelatedProductToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(2)
        assertThat(getMatchStatusForStaleProduct(staleToken)).isEqualTo(MatchStatus.MATCHED)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `does not delete stale products when commitDeletes is false`() {
        val (posProductId, survivorToken, staleToken) = setupDistinctProductCrossMatch()

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = false,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `does not delete an ignore-stray item's stale product even when commitDeletes is true`() {
        val (posProductId, survivorToken, staleToken) = setupDistinctProductCrossMatch()

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
            deleteStaleProducts = false,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getMatchedPosOptionCountForSurvivor(posProductId, survivorToken)).isEqualTo(2)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `treats stale token as covered when Faire product is already deleted from Faire`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()
        setMatchStatusToDeletedFromFaire(staleToken)

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `remediates cross match when one stale token was already ignored by a prior run`() {
        val (posProductId, survivorToken, staleTokenA) = setupTrueDuplicateCrossMatch()
        val posOptionExternalId = getFirstPosOptionExternalId(posProductId)
        val staleProductB = createFaireProduct(
            brandCode = "duplicate-b",
            variationValue = "DuplicateB",
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(
            staleProductB.options.single().token!!.toToken(),
            posOptionExternalId,
            allowCrossProductMatch = true,
        )
        val staleTokenB = staleProductB.token!!.toToken<PRODUCT>()

        ignoreMatchForStaleProduct(staleTokenA)

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleTokenA, staleTokenB),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleTokenA)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(staleTokenB)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `does not delete a stale product that still has an active match outside the remediated POS product`() {
        val posProductId = createSingleMatchedProduct()
        val survivorToken = getSingleFaireProductToken()
        val posOptionExternalId = getFirstPosOptionExternalId(posProductId)

        val staleProduct = createFaireProduct(
            brandCode = "duplicate",
            variationValue = "Duplicate",
            additionalOptions = listOf("elsewhere" to "Elsewhere"),
        )
        brandsPosTester.runFaireBrandPullTasks()
        val staleToken = staleProduct.token!!.toToken<PRODUCT>()
        val duplicateOptionToken = staleProduct.options.single { it.brandCode == "duplicate" }.token!!.toToken<PRODUCT_OPTION>()
        val elsewhereOptionToken = staleProduct.options.single { it.brandCode == "elsewhere" }.token!!.toToken<PRODUCT_OPTION>()

        brandsPosTester.matchSingle(duplicateOptionToken, posOptionExternalId, allowCrossProductMatch = true)
        brandsPosTester.matchSingle(
            elsewhereOptionToken,
            createUnrelatedPosOptionExternalId(),
            allowCrossProductMatch = true,
        )

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `resets stuck import metadata when a stale match was already ignored before the item became not-cross-matched`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()
        ignoreMatchForStaleProduct(staleToken)
        val staleOptionId = getPosProductOptionIdForMatchedToken(staleToken)
        markImportMetadataAsWasMatched(staleOptionId)

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = false,
        )

        assertThat(getWasMatchedAfterLastMadeAvailable(staleOptionId)).isFalse()
    }

    @Test
    fun `resets stuck import metadata when a stale match was already deleted from Faire before the item became not-cross-matched`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()
        setMatchStatusToDeletedFromFaire(staleToken)
        val staleOptionId = getPosProductOptionIdForMatchedToken(staleToken)
        markImportMetadataAsWasMatched(staleOptionId)

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = false,
        )

        assertThat(getWasMatchedAfterLastMadeAvailable(staleOptionId)).isFalse()
    }

    @Test
    fun `aborts when not cross-matched and survivor token does not match the currently matched product`() {
        val posProductId = createSingleMatchedProduct()
        val actualToken = getSingleFaireProductToken()
        val bogusSurvivorToken = createFaireProduct(
            brandCode = "bogus-survivor",
            variationValue = "BogusSurvivor",
        ).token!!.toToken<PRODUCT>()
        val staleToken = createFaireProduct(
            brandCode = "unused-stale",
            variationValue = "UnusedStale",
        ).token!!.toToken<PRODUCT>()

        runBackfill(
            posProductId = posProductId,
            survivorToken = bogusSurvivorToken,
            staleTokens = listOf(staleToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(actualToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `run-level posLinkToken is used for all items in a multi-item run`() {
        val (posProductId1, survivorToken1, staleToken1) = setupTrueDuplicateCrossMatch()
        val posProductId2 = createSingleMatchedProduct(productId = 2)
        val survivorToken2 = getSingleMatchedFaireProductTokenForPosProduct(posProductId2)
        val staleProduct2 = createFaireProduct(
            brandCode = "duplicate-2",
            variationValue = "Duplicate2",
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(
            staleProduct2.options.single().token!!.toToken(),
            getFirstPosOptionExternalId(posProductId2),

            allowCrossProductMatch = true,
        )
        val staleToken2 = staleProduct2.token!!.toToken<PRODUCT>()

        val itemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId1.id,
                    survivorToken = survivorToken1.id,
                    staleTokens = listOf(staleToken1.id),
                ),
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId2.id,
                    survivorToken = survivorToken2.id,
                    staleTokens = listOf(staleToken2.id),
                ),
            ),
        )

        backfila.createWetRun<CrossMatchRemediationBackfill>(
            parameters = CrossMatchRemediationBackfill.Params(
                posLinkToken = brandsPosTester.posLinkToken!!.id,
                remediationItemsJson = itemsJson,
                commitDeletes = true,
            ),
        ).execute()
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(getDistinctMatchedProductCount(posProductId1)).isEqualTo(1)
        assertThat(getDistinctMatchedProductCount(posProductId2)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken1)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(staleToken2)).isEqualTo(SOFT_DELETED)
    }

    @Test
    fun `deserializes legacy params without run-level posLinkToken using per-item link tokens`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()
        val itemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posLinkToken = brandsPosTester.posLinkToken!!.id,
                    posProdId = posProductId.id,
                    survivorToken = survivorToken.id,
                    staleTokens = listOf(staleToken.id),
                ),
            ),
        )

        backfila.createWetRun<CrossMatchRemediationBackfill>(
            parameters = CrossMatchRemediationBackfill.Params(
                remediationItemsJson = itemsJson,
                commitDeletes = true,
            ),
        ).execute()
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken)).isEqualTo(SOFT_DELETED)
    }

    @Test
    fun `aborts when stale tokens omitted and survivor token is not among matched products`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()
        val bogusSurvivorToken = createFaireProduct(
            brandCode = "bogus-survivor-inferred",
            variationValue = "BogusInferred",
        ).token!!.toToken<PRODUCT>()

        val itemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId.id,
                    survivorToken = bogusSurvivorToken.id,
                    staleTokens = null,
                ),
            ),
        )

        backfila.createWetRun<CrossMatchRemediationBackfill>(
            parameters = CrossMatchRemediationBackfill.Params(
                posLinkToken = brandsPosTester.posLinkToken!!.id,
                remediationItemsJson = itemsJson,
                commitDeletes = true,
            ),
        ).execute()
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(2)
        assertThat(getMatchStatusForStaleProduct(staleToken)).isEqualTo(MatchStatus.MATCHED)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `infers stale tokens when omitted for a 2-way cross-match`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()

        val itemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId.id,
                    survivorToken = survivorToken.id,
                    staleTokens = null,
                ),
            ),
        )

        backfila.createWetRun<CrossMatchRemediationBackfill>(
            parameters = CrossMatchRemediationBackfill.Params(
                posLinkToken = brandsPosTester.posLinkToken!!.id,
                remediationItemsJson = itemsJson,
                commitDeletes = true,
            ),
        ).execute()
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
        assertThat(countActiveOptionsForProduct(survivorToken)).isEqualTo(1)
    }

    @Test
    fun `infers all stale tokens for an N-way cross-match with 3+ products`() {
        val (posProductId, survivorToken, staleTokenA) = setupTrueDuplicateCrossMatch()
        val posOptionExternalId = getFirstPosOptionExternalId(posProductId)

        val staleProductB = createFaireProduct(
            brandCode = "duplicate-b",
            variationValue = "DuplicateB",
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(
            staleProductB.options.single().token!!.toToken(),
            posOptionExternalId,
            allowCrossProductMatch = true,
        )
        val staleTokenB = staleProductB.token!!.toToken<PRODUCT>()

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(3)

        val itemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId.id,
                    survivorToken = survivorToken.id,
                    staleTokens = null,
                ),
            ),
        )

        backfila.createWetRun<CrossMatchRemediationBackfill>(
            parameters = CrossMatchRemediationBackfill.Params(
                posLinkToken = brandsPosTester.posLinkToken!!.id,
                remediationItemsJson = itemsJson,
                commitDeletes = true,
            ),
        ).execute()
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleTokenA)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(staleTokenB)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `proceeds cleanly when stale tokens omitted and POS product is not cross-matched`() {
        val posProductId = createSingleMatchedProduct()
        val survivorToken = getSingleFaireProductToken()

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)

        val itemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId.id,
                    survivorToken = survivorToken.id,
                    staleTokens = null,
                ),
            ),
        )

        backfila.createWetRun<CrossMatchRemediationBackfill>(
            parameters = CrossMatchRemediationBackfill.Params(
                posLinkToken = brandsPosTester.posLinkToken!!.id,
                remediationItemsJson = itemsJson,
                commitDeletes = false,
            ),
        ).execute()
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `aborts when explicit stale tokens do not match actual cross-match set`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()
        val unrelatedProductToken = createFaireProduct(
            brandCode = "unrelated",
            variationValue = "Unrelated",
        ).token!!.toToken<PRODUCT>()
        brandsPosTester.runFaireBrandPullTasks()

        runBackfill(
            posProductId = posProductId,
            survivorToken = survivorToken,
            staleTokens = listOf(unrelatedProductToken),
            commitDeletes = true,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(2)
        assertThat(getMatchStatusForStaleProduct(staleToken)).isEqualTo(MatchStatus.MATCHED)
        assertThat(getProductLifecycleState(staleToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `S3 variant remediates lines with run-level posLinkToken and skips unparseable lines`() {
        val (posProductId, survivorToken, staleToken) = setupTrueDuplicateCrossMatch()
        val line = gson.toJson(
            CrossMatchRemediationBackfill.RemediationItemConfig(
                posProdId = posProductId.id,
                survivorToken = survivorToken.id,
                staleTokens = listOf(staleToken.id),
            ),
        )

        runS3Backfill(
            fileContent = "not json\n\n$line",
            posLinkToken = brandsPosTester.posLinkToken!!.id,
        )

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getProductLifecycleState(staleToken)).isEqualTo(SOFT_DELETED)
        assertThat(getProductLifecycleState(survivorToken)).isNotEqualTo(SOFT_DELETED)
    }

    @Test
    fun `S3 variant resolves each line from its own brandLinkToken when no run-level posLinkToken is set`() {
        val (posProductId, survivorToken, staleToken) = setupDistinctProductCrossMatch()
        val line = gson.toJson(
            CrossMatchRemediationBackfill.RemediationItemConfig(
                brandLinkToken = brandsPosTester.brandLinkToken!!.id,
                posProdId = posProductId.id,
                survivorToken = survivorToken.id,
            ),
        )

        runS3Backfill(fileContent = line, posLinkToken = null)

        assertThat(getDistinctMatchedProductCount(posProductId)).isEqualTo(1)
        assertThat(getMatchedPosOptionCountForSurvivor(posProductId, survivorToken)).isEqualTo(2)
        assertThat(getProductLifecycleState(staleToken)).isEqualTo(SOFT_DELETED)
    }

    private fun runS3Backfill(fileContent: String, posLinkToken: String?) {
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = S3_FILE_NAME,
                content = fileContent,
            )
            backfila.runBackfill<CrossMatchRemediationS3Backfill, CrossMatchRemediationS3Backfill.Params>(
                params = CrossMatchRemediationS3Backfill.Params(
                    fileName = S3_FILE_NAME,
                    posLinkToken = posLinkToken,
                    commitDeletes = true,
                ),
            )
        }
        brandsPosTester.runFaireBrandPullTasks()
    }

    private fun runBackfill(
        posProductId: Id<DbPosProduct>,
        survivorToken: Token<PRODUCT>,
        staleTokens: List<Token<PRODUCT>>,
        commitDeletes: Boolean,
        deleteStaleProducts: Boolean = true,
    ) {
        backfila.createWetRun<CrossMatchRemediationBackfill>(
            parameters = buildParams(
                posProductId = posProductId,
                survivorToken = survivorToken,
                staleTokens = staleTokens,
                commitDeletes = commitDeletes,
                deleteStaleProducts = deleteStaleProducts,
            ),
        ).execute()
        brandsPosTester.runFaireBrandPullTasks()
    }

    private fun buildParams(
        posProductId: Id<DbPosProduct>,
        survivorToken: Token<PRODUCT>,
        staleTokens: List<Token<PRODUCT>>,
        commitDeletes: Boolean,
        deleteStaleProducts: Boolean = true,
    ): CrossMatchRemediationBackfill.Params {
        val itemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId.id,
                    survivorToken = survivorToken.id,
                    staleTokens = staleTokens.map { it.id },
                    deleteStaleProducts = deleteStaleProducts,
                ),
            ),
        )
        return CrossMatchRemediationBackfill.Params(
            posLinkToken = brandsPosTester.posLinkToken!!.id,
            remediationItemsJson = itemsJson,
            commitDeletes = commitDeletes,
        )
    }

    private fun setupTrueDuplicateCrossMatch(): Triple<Id<DbPosProduct>, Token<PRODUCT>, Token<PRODUCT>> {
        val posProductId = createSingleMatchedProduct()
        val survivorToken = getSingleFaireProductToken()
        val posOptionExternalId = getFirstPosOptionExternalId(posProductId)

        val staleProduct = createFaireProduct(
            brandCode = "duplicate",
            variationValue = "Duplicate",
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(
            staleProduct.options.single().token!!.toToken(),
            posOptionExternalId,

            allowCrossProductMatch = true,
        )

        return Triple(posProductId, survivorToken, staleProduct.token!!.toToken())
    }

    private fun setupDistinctProductCrossMatch(): Triple<Id<DbPosProduct>, Token<PRODUCT>, Token<PRODUCT>> {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 1))
        shopifyIntegrationTester.runPullTasks()

        val shopifyProduct = shopifyClient.products.values.first()
        val newVariant = TestShopifyProducts.buildValidShopifyProductVariant(
            productId = shopifyProduct.id!!,
            index = 2,
            option1Value = "Color 1 - 2",
        )
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(product = shopifyProduct.addVariants(listOf(newVariant)))
        }

        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(productSelectionType = ALL_PRODUCTS, productCreationLifecycleState = DRAFT),
        )

        val posProductId = getPosProductIdForExternalId(shopifyProduct.id!!.toString())
        val survivorToken = getSingleFaireProductToken()
        val staleProduct = createFaireProduct(
            brandCode = "stale-sku",
            variationValue = "Stale",
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.matchSingle(
            staleProduct.options.single().token!!.toToken(),
            newVariant.id!!.toString(),

            allowCrossProductMatch = true,
        )
        markPosOptionAsPreviouslyMatchedToFaire(posProductId, newVariant.id!!.toString())

        return Triple(posProductId, survivorToken, staleProduct.token!!.toToken())
    }

    private fun markPosOptionAsPreviouslyMatchedToFaire(
        posProductId: Id<DbPosProduct>,
        posOptionExternalId: String,
    ) {
        transactor.callPrimary { session ->
            val dbPosProductOption = session.load(posProductId).options.single { it.external_id == posOptionExternalId }
            session.save(
                DbBrandPosProductOptionImportMetadata().apply {
                    brandLink = session.load(brandsPosTester.getBrandLinkId())
                    posProductOption = session.load(dbPosProductOption.id)
                    wasMatchedAfterLastMadeAvailable = true
                },
            )
        }
    }

    private fun createUnrelatedPosOptionExternalId(): String {
        clock.advance(1L, TimeUnit.MINUTES)
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 3, numberOfVariants = 1))
        shopifyIntegrationTester.runPullTasks()
        val posProductId = getPosProductIdForExternalId("3")
        return getFirstPosOptionExternalId(posProductId)
    }

    private fun getPosProductOptionIdForMatchedToken(faireProductToken: Token<PRODUCT>): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
                .pos_product_option!!.id
        }
    }

    private fun markImportMetadataAsWasMatched(posProductOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            val brandLinkId = brandsPosTester.getBrandLinkId()
            val existing = BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
                session = session,
                brandLinkId = brandLinkId,
                posProductOptionIds = listOf(posProductOptionId),
            )[posProductOptionId]
            if (existing != null) {
                existing.wasMatchedAfterLastMadeAvailable = true
                session.update(existing)
            } else {
                session.save(
                    DbBrandPosProductOptionImportMetadata().apply {
                        brandLink = session.load(brandLinkId)
                        posProductOption = session.load(posProductOptionId)
                        wasMatchedAfterLastMadeAvailable = true
                    },
                )
            }
        }
    }

    private fun getWasMatchedAfterLastMadeAvailable(posProductOptionId: Id<DbPosProductOption>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posProductOptionIds = listOf(posProductOptionId),
            ).getValue(posProductOptionId).wasMatchedAfterLastMadeAvailable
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

    private fun getSingleMatchedFaireProductTokenForPosProduct(posProductId: Id<DbPosProduct>): Token<PRODUCT> {
        return transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
                posProductId = posProductId,
            ).single()
        }
    }

    private fun getPosProductIdForExternalId(externalId: String): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, externalId).id
        }
    }

    private fun getFirstPosOptionExternalId(posProductId: Id<DbPosProduct>): String {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbPosProductOptionTable) { options ->
                addEq(options.product, posProductId)
                addEq(options.deleted, false)
                project(options.external_id)
            }.list().first()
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

    private fun getDistinctMatchedProductCount(posProductId: Id<DbPosProduct>): Int {
        return transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
                posProductId = posProductId,
            ).size
        }
    }

    private fun getMatchedPosOptionCountForSurvivor(
        posProductId: Id<DbPosProduct>,
        survivorToken: Token<PRODUCT>,
    ): Int {
        return transactor.callReplicaReadOnly { session ->
            CrossMatchRemediationBackfillQueries.getMatchedPosOptionIdsForSurvivorOnPosProduct(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posProductId = posProductId,
                survivorProductToken = survivorToken,
            ).size
        }
    }

    private fun countIgnoredMatchesForStaleProduct(
        staleToken: Token<PRODUCT>,
        posProductId: Id<DbPosProduct>,
    ): Int {
        return transactor.callReplicaReadOnly { session ->
            CrossMatchRemediationBackfillQueries.findIgnoredStaleProductTokensOnPosProduct(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posProductId = posProductId,
                staleProductTokens = setOf(staleToken),
            ).size
        }
    }

    private fun ignoreMatchForStaleProduct(staleToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .filter { it.faire_product_option.productToken == staleToken }
                .forEach { match ->
                    match.ignoreMatch()
                    session.update(match)
                }
        }
    }

    private fun setMatchStatusToDeletedFromFaire(staleToken: Token<PRODUCT>) {
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = staleToken,
        )
        transactor.callPrimary { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(session, staleToken)
            dbFaireProduct.lifecycle_state2 = SOFT_DELETED
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .filter { it.faire_product_option.productToken == staleToken }
                .forEach { match ->
                    match.recomputeMatchStatus()
                    session.update(match)
                }
        }
    }

    private fun getMatchStatusForStaleProduct(staleToken: Token<PRODUCT>): MatchStatus {
        return transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == staleToken }
                .match_status
        }
    }

    private fun getProductLifecycleState(productToken: Token<PRODUCT>): LifecycleState {
        val product = brandFaireInternalClient.getAllProducts(
            requestedBrandToken = brandsPosTester.brandToken.id,
            includeDeleted = true,
        ).single { it.token == productToken.id }
        return product.lifecycleState!!
    }

    private fun countActiveOptionsForProduct(productToken: Token<PRODUCT>): Int {
        val product = brandFaireInternalClient.getAllProducts(
            requestedBrandToken = brandsPosTester.brandToken.id,
            includeDeleted = true,
        ).single { it.token == productToken.id }
        return product.options.count { it.lifecycleState != SOFT_DELETED }
    }

    private fun createFaireProduct(
        brandCode: String,
        variationValue: String,
        additionalOptions: List<Pair<String, String>> = listOf(),
    ): Product {
        val builder = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = variationValue)),
                brandCode = brandCode,
            ) { lifecycleState = LifecycleState.UNPUBLISHED }
        for ((extraBrandCode, extraVariationValue) in additionalOptions) {
            builder.addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = extraVariationValue)),
                brandCode = extraBrandCode,
            ) { lifecycleState = LifecycleState.UNPUBLISHED }
        }
        return builder.build(brandsPosTester.brandToken)
    }
}
