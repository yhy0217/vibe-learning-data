package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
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
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_SYNC
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus.DETECTED_PREORDER
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus.PRODUCTS_UNMATCHED
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class RefreshBrandPreorderStatusesJobHandlerTest {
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
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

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
    private lateinit var classifiedProductOptionFactory: DbPreorderSyncClassifiedProductOption.Factory

    @Inject
    private lateinit var handler: RefreshBrandPreorderStatusesJobHandler

    private lateinit var brandsPosTester: BrandsPosTester

    private var lastExternalId = 0L

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        jobPublisher.runJobs(false)
    }

    @Test
    fun `publishes a preorder status refresh for every matched product of the brand`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val matchedPosProductIds = List(2) { createPosProduct(matched = true) }
        createPosProduct(matched = false)

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val publishedJobs = jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()
        assertThat(publishedJobs.map { it.posProductId }).containsExactlyInAnyOrderElementsOf(matchedPosProductIds)
        assertThat(publishedJobs).allSatisfy { job ->
            assertThat(job.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(job.pushDatesForPreordersAlreadyOnFaire).isFalse()
        }
    }

    @Test
    fun `publishes a refresh for every product when a page of matched options holds fewer products than the page size`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val twoOptionProductCount = RefreshBrandPreorderStatusesJobHandler.PAGE_SIZE / 2 + 10
        val matchedPosProductIds = listOf(createPosProduct(matched = true)) +
            List(twoOptionProductCount) { createPosProduct(matched = true, optionCount = 2) }

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>().map { it.posProductId })
            .containsExactlyInAnyOrderElementsOf(matchedPosProductIds)
    }

    @Test
    fun `skips the job when the preorder sync toggle is off`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        createPosProduct(matched = true)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `skips the job when the brand syncs preorders as available to ship`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP)
        createPosProduct(matched = true)

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>()).isEmpty()
    }

    @Test
    fun `keeps the classified options of variants still matched on active products`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val classifiedOptionTokens = classifyMatchedOptions(createPosProduct(matched = true, status = null)) +
            classifyMatchedOptions(createPosProduct(matched = true, status = ShopifyProduct.Status.active.name))

        val jobRun = runJob()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(findStatusByOptionToken(classifiedOptionTokens))
            .isEqualTo(classifiedOptionTokens.associateWith { DETECTED_PREORDER })
    }

    @Test
    fun `marks unmatched the classified options of a deleted Shopify product`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val keptOptionTokens = classifyMatchedOptions(createPosProduct(matched = true))
        val posProductId = createPosProduct(matched = true, optionCount = 2)
        val deletedOptionTokens = classifyMatchedOptions(posProductId)
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            dbPosProduct.deleted = true
            session.update(dbPosProduct)
            for (dbPosOption in dbPosProduct.options) {
                deletePosOption(session, dbPosOption)
            }
        }

        runJob()

        assertThat(findStatusByOptionToken(keptOptionTokens + deletedOptionTokens)).isEqualTo(
            keptOptionTokens.associateWith { DETECTED_PREORDER } + deletedOptionTokens.associateWith { PRODUCTS_UNMATCHED },
        )
    }

    @Test
    fun `marks unmatched the classified option of a deleted Shopify variant and keeps its sibling`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val classifiedOptionTokens = classifyMatchedOptions(createPosProduct(matched = true, optionCount = 2))
        transactor.callPrimary { session ->
            val dbMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = classifiedOptionTokens.first(),
            )
            deletePosOption(session, checkNotNull(dbMatch.pos_product_option))
        }

        runJob()

        assertThat(findStatusByOptionToken(classifiedOptionTokens)).isEqualTo(
            mapOf(classifiedOptionTokens.first() to PRODUCTS_UNMATCHED, classifiedOptionTokens.last() to DETECTED_PREORDER),
        )
    }

    @Test
    fun `marks unmatched the classified options of an archived Shopify product`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val classifiedOptionTokens = classifyMatchedOptions(
            createPosProduct(matched = true, status = ShopifyProduct.Status.archived.name),
        )

        runJob()

        assertThat(findStatusByOptionToken(classifiedOptionTokens))
            .isEqualTo(classifiedOptionTokens.associateWith { PRODUCTS_UNMATCHED })
    }

    @Test
    fun `marks unmatched the classified options of a draft Shopify product`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val classifiedOptionTokens = classifyMatchedOptions(
            createPosProduct(matched = true, status = ShopifyProduct.Status.draft.name),
        )

        runJob()

        assertThat(findStatusByOptionToken(classifiedOptionTokens))
            .isEqualTo(classifiedOptionTokens.associateWith { PRODUCTS_UNMATCHED })
    }

    @Test
    fun `marks unmatched the classified option of an unmatched variant`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val classifiedOptionTokens = classifyMatchedOptions(createPosProduct(matched = true, optionCount = 2))
        matchFaireOption(faireOptionToken = classifiedOptionTokens.first(), posOptionId = null)

        runJob()

        assertThat(findStatusByOptionToken(classifiedOptionTokens)).isEqualTo(
            mapOf(classifiedOptionTokens.first() to PRODUCTS_UNMATCHED, classifiedOptionTokens.last() to DETECTED_PREORDER),
        )
    }

    @Test
    fun `keeps the classified option of a Faire option rematched to another variant for its product refresh`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val classifiedOptionTokens = classifyMatchedOptions(createPosProduct(matched = true))
        val newPosProductId = createPosProduct(matched = false)
        val newPosOptionId = transactor.callPrimaryReadOnly { session ->
            session.load(newPosProductId).options.single().id
        }
        matchFaireOption(faireOptionToken = classifiedOptionTokens.single(), posOptionId = newPosOptionId)

        runJob()

        assertThat(findStatusByOptionToken(classifiedOptionTokens))
            .isEqualTo(classifiedOptionTokens.associateWith { DETECTED_PREORDER })
        assertThat(jobPublisher.takePublishedJobs<RefreshPosProductPreorderStatusJob>().map { it.posProductId })
            .containsExactly(newPosProductId)
    }

    @Test
    fun `keeps classified options when the preorder sync toggle is off`() {
        seedSetting(PreorderProductSyncMode.SYNC_AS_PREORDER)
        val classifiedOptionTokens = classifyMatchedOptions(
            createPosProduct(matched = true, status = ShopifyProduct.Status.archived.name),
        )
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        runJob()

        assertThat(findStatusByOptionToken(classifiedOptionTokens))
            .isEqualTo(classifiedOptionTokens.associateWith { DETECTED_PREORDER })
    }

    private fun runJob(): JobRun {
        return handler.handle(RefreshBrandPreorderStatusesJob(brandLinkToken = brandsPosTester.brandLinkToken!!))
    }

    private fun seedSetting(mode: PreorderProductSyncMode) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                mode = mode,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf("preorder")),
            )
        }
    }

    private fun createPosProduct(matched: Boolean, optionCount: Int = 1, status: String? = null): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosProduct = session.save(
                DbPosProduct(session.load(brandsPosTester.posLinkId!!), nextExternalId()).apply {
                    name = "Lamp"
                    external_updated_at = clock.currentInstant()
                    transientJson = "{}"
                    this.status = status
                },
            )
            validationResultsFactory.create(
                session = session,
                dbPosProduct = dbPosProduct,
                productImageMissing = false,
                productOptionPricesMissing = false,
                productOptionsHaveNonPositivePrices = false,
                productOptionPricesMismatchBrandCurrency = false,
                productHasMoreThanThreeOptions = false,
                productHasMoreThanMaxSupportedVariants = false,
            )
            repeat(optionCount) {
                val dbPosOption = session.save(
                    posOptionFactory.createInstance(
                        dbPosLink = dbPosProduct.pos_link,
                        dbPosProduct = dbPosProduct,
                        externalId = nextExternalId(),
                        externalUpdatedAt = clock.currentInstant(),
                        transientJson = "{}",
                    ),
                )
                if (matched) {
                    matchToNewFaireOption(session, dbPosOption)
                }
            }
            dbPosProduct.id
        }
    }

    private fun matchToNewFaireOption(session: WriteSession, dbPosOption: DbPosProductOption) {
        val dbFaireProduct = faireProductFactory.create(
            session = session,
            token = Token.generate(),
            brandToken = brandsPosTester.brandToken,
            name = "Lamp",
            description = null,
            unitMultiplier = null,
            faireCreatedAt = clock.currentInstant(),
            faireUpdatedAt = clock.currentInstant(),
        )
        val dbFaireOption = faireProductOptionFactory.create(
            session = session,
            dbFaireBrandProduct = dbFaireProduct,
            token = Token.generate(),
            name = "Default",
            faireCreatedAt = clock.currentInstant(),
            faireUpdatedAt = clock.currentInstant(),
        )
        brandProductOptionMatcher.createOrUpdateMatches(
            session = session,
            dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
            dbOptionPairs = listOf(dbFaireOption to dbPosOption),
            matchSourceData = MatchSourceData.Simple(source = AUTOMATIC_BY_SYNC),
        )
    }

    private fun classifyMatchedOptions(posProductId: Id<DbPosProduct>): List<Token<PRODUCT_OPTION>> {
        return transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            BrandProductOptionMatchQueries
                .getByPosOptionIds(
                    session = session,
                    brandLinkId = dbBrandLink.id,
                    posOptionIds = session.load(posProductId).options.map { it.id },
                )
                .map { dbMatch ->
                    classifiedProductOptionFactory.create(
                        session = session,
                        dbBrandLink = dbBrandLink,
                        posProductOptionId = checkNotNull(dbMatch.pos_product_option).id,
                        faireProductToken = dbMatch.faire_product_option.productToken,
                        faireProductOptionToken = dbMatch.faireProductOptionToken,
                    ).faireProductOptionToken
                }
        }
    }

    private fun deletePosOption(session: WriteSession, dbPosOption: DbPosProductOption) {
        dbPosOption.delete()
        session.update(dbPosOption)
    }

    private fun matchFaireOption(faireOptionToken: Token<PRODUCT_OPTION>, posOptionId: Id<DbPosProductOption>?) {
        transactor.callPrimary { session ->
            val dbMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireOptionToken = faireOptionToken,
            )
            dbMatch.pos_product_option = posOptionId?.let { session.load(it) }
            dbMatch.recomputeMatchStatus()
            session.update(dbMatch)
        }
    }

    private fun findStatusByOptionToken(
        faireOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, PreorderClassificationStatus> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries
                .findByFaireProductOptionTokens(session, faireOptionTokens)
                .associate { it.faireProductOptionToken to it.status }
        }
    }

    private fun nextExternalId(): String = (++lastExternalId).toString()
}
