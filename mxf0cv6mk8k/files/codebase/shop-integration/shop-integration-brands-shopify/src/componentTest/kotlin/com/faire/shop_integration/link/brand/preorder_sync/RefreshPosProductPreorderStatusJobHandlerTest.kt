package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_SYNC
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus.DETECTED_PREORDER
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus.NOT_DETECTED_PREORDER
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariation
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSellingPlanSeeder
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PREORDER_KEYWORD = "preorder"
private const val PREORDER_OPTION_VALUE = "Pre-order Red"
private const val IN_STOCK_OPTION_VALUE = "Blue"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class RefreshPosProductPreorderStatusJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var posOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var faireProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var brandProductOptionMatcher: BrandProductOptionMatcher

    @Inject
    private lateinit var validationResultsFactory: DbShopifyPosProductValidationResults.Factory

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var handler: RefreshPosProductPreorderStatusJobHandler

    @Inject
    private lateinit var preorderSellingPlanSeeder: PreorderSellingPlanSeeder

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var posProductId: Id<DbPosProduct>

    private lateinit var optionTokensByValue: Map<String, Token<PRODUCT_OPTION>>

    private val posOptionIdsByValue = mutableMapOf<String, Id<DbPosProductOption>>()

    private lateinit var faireProductToken: Token<PRODUCT>

    private var lastExternalId = 0L

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        jobPublisher.runJobs(false)
        optionTokensByValue = transactor.callPrimary { session ->
            val dbPosProduct = session.save(
                DbPosProduct(session.load(brandsPosTester.posLinkId!!), nextExternalId()).apply {
                    name = "Lamp"
                    external_updated_at = clock.currentInstant()
                    transientJson = "{}"
                },
            )
            posProductId = dbPosProduct.id
            validationResultsFactory.create(
                session = session,
                dbPosProduct = session.load(posProductId),
                productImageMissing = false,
                productOptionPricesMissing = false,
                productOptionsHaveNonPositivePrices = false,
                productOptionPricesMismatchBrandCurrency = false,
                productHasMoreThanThreeOptions = false,
                productHasMoreThanMaxSupportedVariants = false,
            )
            val dbFaireProduct = createFaireProduct(session)
            faireProductToken = dbFaireProduct.token
            listOf(PREORDER_OPTION_VALUE, IN_STOCK_OPTION_VALUE).associateWith { optionValue ->
                matchNewOption(session, dbFaireProduct, optionValue).token
            }
        }
    }

    @Test
    fun `inserts a row only for the options classified as preorders`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(findStatusByOptionToken()).isEqualTo(mapOf(optionTokensByValue.getValue(PREORDER_OPTION_VALUE) to DETECTED_PREORDER))
    }

    @Test
    fun `publishes a push of the preorder fields for the options that became preorders`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)

        runJob()

        with(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>().single()) {
            assertThat(brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(faireProductToken).isEqualTo(this@RefreshPosProductPreorderStatusJobHandlerTest.faireProductToken)
            assertThat(preorderOptionTokensToPush).containsExactly(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))
            assertThat(becamePreorderOptionTokens).isEqualTo(preorderOptionTokensToPush)
        }
    }

    @Test
    fun `does not publish a push when the preorder options already have their preorder fields`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        runJob()
        jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()
        recordApplied(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))

        runJob()

        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()).isEmpty()
    }

    @Test
    fun `publishes a push again for a preorder option whose fields were never applied`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        runJob()
        jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()

        runJob()

        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>().single().preorderOptionTokensToPush)
            .containsExactly(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))
    }

    @Test
    fun `records a selling-plan-only preorder without pushing it when the brand reviews those matches`() {
        seedSellingPlanSetting(SellingPlanMatchHandling.FLAG_FOR_REVIEW)
        attachPreorderSellingPlan(IN_STOCK_OPTION_VALUE)

        runJob()

        assertThat(findStatusByOptionToken()).isEqualTo(
            mapOf(
                optionTokensByValue.getValue(PREORDER_OPTION_VALUE) to DETECTED_PREORDER,
                optionTokensByValue.getValue(IN_STOCK_OPTION_VALUE) to DETECTED_PREORDER,
            ),
        )
        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>().single().preorderOptionTokensToPush)
            .containsExactly(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))
    }

    @Test
    fun `pushes a selling-plan-only preorder when the brand always makes those matches preorders`() {
        seedSellingPlanSetting(SellingPlanMatchHandling.CONVERT_TO_PREORDER)
        attachPreorderSellingPlan(IN_STOCK_OPTION_VALUE)

        runJob()

        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>().single().preorderOptionTokensToPush)
            .containsExactlyInAnyOrderElementsOf(optionTokensByValue.values)
    }

    @Test
    fun `pushes a flagged selling-plan-only preorder once the brand switches to always preorder`() {
        seedSellingPlanSetting(SellingPlanMatchHandling.FLAG_FOR_REVIEW)
        attachPreorderSellingPlan(IN_STOCK_OPTION_VALUE)
        runJob()
        recordApplied(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))
        jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()
        changeSellingPlanMatchHandling(SellingPlanMatchHandling.CONVERT_TO_PREORDER)

        runJob()

        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>().single().preorderOptionTokensToPush)
            .containsExactly(optionTokensByValue.getValue(IN_STOCK_OPTION_VALUE))
    }

    @Test
    fun `publishes a push for a preorder already on Faire when the refresh pushes dates for those preorders`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        runJob()
        jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()
        recordApplied(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))

        runJob(pushDatesForPreordersAlreadyOnFaire = true)

        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>().single().preorderOptionTokensToPush)
            .containsExactly(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))
    }

    @Test
    fun `leaves out a review-only preorder never applied when the refresh pushes dates for preorders already on Faire`() {
        seedSellingPlanSetting(SellingPlanMatchHandling.FLAG_FOR_REVIEW)
        attachPreorderSellingPlan(IN_STOCK_OPTION_VALUE)
        runJob()
        recordApplied(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))
        jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()

        runJob(pushDatesForPreordersAlreadyOnFaire = true)

        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>().single().preorderOptionTokensToPush)
            .containsExactly(optionTokensByValue.getValue(PREORDER_OPTION_VALUE))
    }

    @Test
    fun `keeps an applied selling-plan-only preorder after the brand switches to review`() {
        seedSellingPlanSetting(SellingPlanMatchHandling.CONVERT_TO_PREORDER)
        attachPreorderSellingPlan(IN_STOCK_OPTION_VALUE)
        runJob()
        optionTokensByValue.values.forEach { recordApplied(it) }
        jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()
        changeSellingPlanMatchHandling(SellingPlanMatchHandling.FLAG_FOR_REVIEW)

        runJob()

        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()).isEmpty()
        assertThat(findStatusByOptionToken().values).containsOnly(DETECTED_PREORDER)
    }

    @Test
    fun `keeps an existing row when the option is still a preorder`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        runJob()
        val versionsBefore = findVersionByOptionToken()

        runJob()

        assertThat(findVersionByOptionToken()).isEqualTo(versionsBefore)
        assertThat(findStatusByOptionToken()).isEqualTo(mapOf(optionTokensByValue.getValue(PREORDER_OPTION_VALUE) to DETECTED_PREORDER))
    }

    @Test
    fun `marks the row of an option that no longer matches not detected and detects it again when it matches again`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val preorderOptionToken = optionTokensByValue.getValue(PREORDER_OPTION_VALUE)
        val inStockOptionToken = optionTokensByValue.getValue(IN_STOCK_OPTION_VALUE)
        renameProduct("Preorder Lamp")
        runJob()

        renameProduct("Lamp")
        runJob()
        val statusAfterKeywordRemoved = findStatusByOptionToken()
        renameProduct("Preorder Lamp")
        runJob()

        assertThat(statusAfterKeywordRemoved).isEqualTo(
            mapOf(preorderOptionToken to DETECTED_PREORDER, inStockOptionToken to NOT_DETECTED_PREORDER),
        )
        assertThat(findStatusByOptionToken()).isEqualTo(
            mapOf(preorderOptionToken to DETECTED_PREORDER, inStockOptionToken to DETECTED_PREORDER),
        )
    }

    @Test
    fun `skips the job and leaves recorded rows unchanged when the preorder sync toggle is off`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        runJob()
        val statusBefore = findStatusByOptionToken()
        val versionsBefore = findVersionByOptionToken()
        renameProduct("Preorder Lamp")
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(statusBefore).isEqualTo(mapOf(optionTokensByValue.getValue(PREORDER_OPTION_VALUE) to DETECTED_PREORDER))
        assertThat(findStatusByOptionToken()).isEqualTo(statusBefore)
        assertThat(findVersionByOptionToken()).isEqualTo(versionsBefore)
    }

    @Test
    fun `skips the job when the brand syncs preorders as available to ship`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP)

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(findStatusByOptionToken()).isEmpty()
    }

    @Test
    fun `skips the job when the product is matched to more than one Faire product`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        transactor.callPrimary { session -> matchNewOption(session, createFaireProduct(session), PREORDER_OPTION_VALUE) }

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(findStatusByOptionToken()).isEmpty()
    }

    private fun runJob(pushDatesForPreordersAlreadyOnFaire: Boolean = false): JobRun {
        return handler.handle(
            RefreshPosProductPreorderStatusJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                pushDatesForPreordersAlreadyOnFaire = pushDatesForPreordersAlreadyOnFaire,
            ),
        )
    }

    private fun seedSetting(mode: PreorderProductSyncMode) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                mode = mode,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf(PREORDER_KEYWORD)),
            )
        }
    }

    private fun seedSellingPlanSetting(sellingPlanMatchHandling: SellingPlanMatchHandling) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(
                    PreorderSignalSource.TITLE to listOf(PREORDER_KEYWORD),
                    PreorderSignalSource.PREORDER_APP to listOf(),
                ),
                sellingPlanMatchHandling = sellingPlanMatchHandling,
            )
        }
    }

    private fun changeSellingPlanMatchHandling(sellingPlanMatchHandling: SellingPlanMatchHandling) {
        transactor.callPrimary { session ->
            val dbSetting = checkNotNull(
                BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, brandsPosTester.getBrandLinkId()),
            )
            dbSetting.sellingPlanMatchHandling = sellingPlanMatchHandling
            session.update(dbSetting)
        }
    }

    private fun attachPreorderSellingPlan(optionValue: String) {
        transactor.callPrimary { session ->
            val dbPosOption = session.load(posOptionIdsByValue.getValue(optionValue))
            preorderSellingPlanSeeder.seed(session, dbPosOption.pos_link, listOf(dbPosOption))
        }
    }

    private fun recordApplied(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbRow = PreorderSyncClassifiedProductOptionQueries
                .findByFaireProductOptionTokens(session, listOf(optionToken))
                .single()
            dbRow.recordApplied(clock.currentInstant())
            session.update(dbRow)
        }
    }

    private fun renameProduct(name: String) {
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            dbPosProduct.name = name
            session.update(dbPosProduct)
        }
    }

    private fun findStatusByOptionToken(): Map<Token<PRODUCT_OPTION>, PreorderClassificationStatus> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries
                .findByFaireProductOptionTokens(session, optionTokensByValue.values)
                .associate { dbRow -> dbRow.faireProductOptionToken to dbRow.status }
        }
    }

    private fun findVersionByOptionToken(): Map<Token<PRODUCT_OPTION>, Long> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries
                .findByFaireProductOptionTokens(session, optionTokensByValue.values)
                .associate { dbRow -> dbRow.faireProductOptionToken to dbRow.version }
        }
    }

    private fun nextExternalId(): String = (++lastExternalId).toString()

    private fun createFaireProduct(session: WriteSession): DbFaireBrandProduct {
        return faireProductFactory.create(
            session = session,
            token = Token.generate(),
            brandToken = brandsPosTester.brandToken,
            name = "Lamp",
            description = null,
            unitMultiplier = null,
            faireCreatedAt = clock.currentInstant(),
            faireUpdatedAt = clock.currentInstant(),
        )
    }

    private fun matchNewOption(
        session: WriteSession,
        dbFaireProduct: DbFaireBrandProduct,
        optionValue: String,
    ): DbFaireBrandProductOption {
        val dbPosProduct = session.load(posProductId)
        val dbPosOption = session.save(
            posOptionFactory.createInstance(
                dbPosLink = dbPosProduct.pos_link,
                dbPosProduct = dbPosProduct,
                externalId = nextExternalId(),
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            ),
        )
        session.save(DbPosVariation(name = "Color", value = optionValue, posProductOption = dbPosOption, index = 0))
        posOptionIdsByValue[optionValue] = dbPosOption.id
        val dbFaireOption = faireProductOptionFactory.create(
            session = session,
            dbFaireBrandProduct = dbFaireProduct,
            token = Token.generate(),
            name = optionValue,
            faireCreatedAt = clock.currentInstant(),
            faireUpdatedAt = clock.currentInstant(),
        )
        brandProductOptionMatcher.createOrUpdateMatches(
            session = session,
            dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
            dbOptionPairs = listOf(dbFaireOption to dbPosOption),
            matchSourceData = MatchSourceData.Simple(source = AUTOMATIC_BY_SYNC),
        )
        return dbFaireOption
    }
}
