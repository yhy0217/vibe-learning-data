package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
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
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.time.Duration.Companion.minutes

private const val EMPTY_TRANSIENT_JSON = "{}"
private const val FIRST_VARIANT_ID = 1001L
private const val SECOND_VARIANT_ID = 1002L
private const val NON_NUMERIC_VARIANT_ID = "not-a-number"
private const val EXISTING_REQUEST_OPTION_COUNT = 7

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class CreateEntityResolutionRequestJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var faireProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var matchFactory: DbBrandProductOptionMatch.Factory

    @Inject
    private lateinit var requestFactory: DbBrandEntityResolutionRequest.Factory

    @Inject
    private lateinit var requestStateFactory: DbBrandEntityResolutionRequestState.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    @Inject
    private lateinit var handler: CreateEntityResolutionRequestJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
        jobPublisher.runJobs(false)
    }

    @Test
    fun `creates a pending request with one option per variant`() {
        createFaireOption()
        createFaireOption()
        createFaireOption(optionLifecycleState = Product.LifecycleState.DRAFT)
        createFaireOption(optionLifecycleState = Product.LifecycleState.SOFT_DELETED)
        createFaireOption(productLifecycleState = Product.LifecycleState.DRAFT)
        createFaireOption(productLifecycleState = Product.LifecycleState.SOFT_DELETED)
        val posProductId = createPosProduct()
        createPosOption(posProductId, FIRST_VARIANT_ID.toString())
        createPosOption(posProductId, SECOND_VARIANT_ID.toString())

        val jobRun = handle()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message)
            .isEqualTo("Created entity resolution request with 2 options (skipped 0 with a non-numeric external ID).")
        with(findRequest()!!) {
            assertThat(shopifyOptionCount).isEqualTo(2)
            assertThat(faireOptionCount).isEqualTo(2)
            assertThat(scheduledAt.millis).isEqualTo(clock.currentDateTime().plus(Duration.standardMinutes(30)).millis)
            assertThat(status).isEqualTo(BrandEntityResolutionRequestStatus.PENDING)
            assertThat(shopifyVariantIds).containsExactlyInAnyOrder(FIRST_VARIANT_ID, SECOND_VARIANT_ID)
        }
    }

    @Test
    fun `includes variants that are already matched to a Faire option`() {
        val faireOptionToken = createFaireOption()
        val posProductId = createPosProduct()
        val matchedPosOptionId = createPosOption(posProductId, FIRST_VARIANT_ID.toString())
        createPosOption(posProductId, SECOND_VARIANT_ID.toString())
        createMatch(matchedPosOptionId, faireOptionToken)

        handle()

        with(findRequest()!!) {
            assertThat(shopifyOptionCount).isEqualTo(2)
            assertThat(shopifyVariantIds).containsExactlyInAnyOrder(FIRST_VARIANT_ID, SECOND_VARIANT_ID)
        }
    }

    @Test
    fun `excludes deleted variants`() {
        createFaireOption()
        val posProductId = createPosProduct()
        createPosOption(posProductId, FIRST_VARIANT_ID.toString(), deleted = true)
        createPosOption(posProductId, SECOND_VARIANT_ID.toString())

        handle()

        assertThat(findRequest()!!.shopifyVariantIds).containsExactly(SECOND_VARIANT_ID)
    }

    @Test
    fun `excludes variants of deleted products`() {
        createFaireOption()
        createPosOption(createPosProduct(deleted = true), FIRST_VARIANT_ID.toString())
        createPosOption(createPosProduct(), SECOND_VARIANT_ID.toString())

        handle()

        assertThat(findRequest()!!.shopifyVariantIds).containsExactly(SECOND_VARIANT_ID)
    }

    @Test
    fun `skips variants whose external id is not numeric and counts only the written options`() {
        createFaireOption()
        val posProductId = createPosProduct()
        createPosOption(posProductId, NON_NUMERIC_VARIANT_ID)
        createPosOption(posProductId, FIRST_VARIANT_ID.toString())

        val jobRun = handle()

        assertThat(jobRun.message)
            .isEqualTo("Created entity resolution request with 1 options (skipped 1 with a non-numeric external ID).")
        with(findRequest()!!) {
            assertThat(shopifyOptionCount).isEqualTo(1)
            assertThat(shopifyVariantIds).containsExactly(FIRST_VARIANT_ID)
        }
    }

    @Test
    fun `skips when the toggle is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117, false)
        createFaireOption()
        createPosOption(createPosProduct(), FIRST_VARIANT_ID.toString())

        assertSkipped("ENABLE_SHOPIFY_ENTITY_RESOLUTION_REQUEST_CREATION_261117 is off for this brand.")
    }

    @Test
    fun `skips when the brand link already has a request`() {
        createFaireOption()
        createPosOption(createPosProduct(), FIRST_VARIANT_ID.toString())
        transactor.callPrimary { session ->
            val dbRequest = requestFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                scheduledAt = clock.currentDateTime(),
                shopifyOptionCount = EXISTING_REQUEST_OPTION_COUNT,
                faireOptionCount = EXISTING_REQUEST_OPTION_COUNT,
            )
            requestStateFactory.create(session, dbRequest)
        }

        val jobRun = handle()

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand link already has an entity resolution request.")
        with(findRequest()!!) {
            assertThat(shopifyOptionCount).isEqualTo(EXISTING_REQUEST_OPTION_COUNT)
            assertThat(shopifyVariantIds).isEmpty()
        }
    }

    @Test
    fun `skips when the brand has no non-draft non-deleted Faire options`() {
        createFaireOption(optionLifecycleState = Product.LifecycleState.DRAFT)
        createFaireOption(productLifecycleState = Product.LifecycleState.SOFT_DELETED)
        createPosOption(createPosProduct(), FIRST_VARIANT_ID.toString())

        assertSkipped("Brand has no Faire product options.")
    }

    @Test
    fun `skips when the brand link has no Shopify variants`() {
        createFaireOption()
        createPosOption(createPosProduct(), FIRST_VARIANT_ID.toString(), deleted = true)

        assertSkipped("Brand link has no Shopify variants (skipped 0 with a non-numeric external ID).")
    }

    @Test
    fun `skips while another copy of the job holds the brand link lock`() {
        createFaireOption()
        createPosOption(createPosProduct(), FIRST_VARIANT_ID.toString())

        val acquisition = refreshableGlobalLock.tryAcquire(
            lockName = CreateEntityResolutionRequestJobHandler.lockNameFor(brandsPosTester.brandLinkToken!!),
            lockDuration = 5.minutes,
        ) {
            val jobRun = handle()
            assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        }

        assertThat(acquisition).isInstanceOf(LockAcquisitionResult.Held::class.java)
        assertThat(findRequest()).isNull()
    }

    private fun handle(): JobRun {
        return handler.handle(CreateEntityResolutionRequestJob(brandsPosTester.brandLinkToken!!))
    }

    private fun assertSkipped(expectedMessage: String) {
        val jobRun = handle()

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(expectedMessage)
        assertThat(findRequest()).isNull()
    }

    private fun createFaireOption(
        productLifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        optionLifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ): Token<PRODUCT_OPTION> {
        return transactor.callPrimary { session ->
            val dbProduct = faireProductFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = brandsPosTester.brandToken,
                name = "Faire product",
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            dbProduct.lifecycle_state2 = productLifecycleState
            session.update(dbProduct)
            val dbOption = faireProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = dbProduct,
                token = Token.generate(),
                name = "Faire option",
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            dbOption.lifecycle_state2 = optionLifecycleState
            session.update(dbOption)
            dbOption.token
        }
    }

    private fun createPosProduct(deleted: Boolean = false): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            val dbPosProduct = DbPosProduct(dbBrandLink.pos_link, "product-${UUID.randomUUID()}")
            dbPosProduct.external_updated_at = clock.currentInstant()
            dbPosProduct.transientJson = EMPTY_TRANSIENT_JSON
            dbPosProduct.deleted = deleted
            session.save(dbPosProduct)
            dbPosProduct.id
        }
    }

    private fun createPosOption(
        posProductId: Id<DbPosProduct>,
        externalId: String,
        deleted: Boolean = false,
    ): Id<DbPosProductOption> {
        return transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosProduct.pos_link,
                dbPosProduct = dbPosProduct,
                externalId = externalId,
                externalUpdatedAt = clock.currentInstant(),
                transientJson = EMPTY_TRANSIENT_JSON,
            )
            if (deleted) dbPosProductOption.delete()
            session.save(dbPosProductOption)
            dbPosProductOption.id
        }
    }

    private fun createMatch(posOptionId: Id<DbPosProductOption>, faireOptionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            matchFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                dbFaireBrandProductOption = FaireBrandProductOptionQueries.findByToken(session, faireOptionToken),
                dbPosProductOption = session.load(posOptionId),
                matchSourceData = MatchSourceData.Simple(BrandMatchSource.MANUAL),
            )
        }
    }

    private fun findRequest(): RequestSnapshot? {
        return transactor.callPrimaryReadOnly { session ->
            val dbRequest = session.createYawnCriteria(DbBrandEntityResolutionRequestTable) { requests ->
                addEq(requests.brandLink, brandLinkId)
            }.uniqueResult() ?: return@callPrimaryReadOnly null
            val dbState = BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, dbRequest.token)!!
            val shopifyVariantIds = session.createYawnCriteria(DbBrandEntityResolutionRequestOptionTable) { options ->
                addEq(options.requestToken, dbRequest.token)
            }.list().map { dbOption -> dbOption.shopifyVariantId }
            RequestSnapshot(
                shopifyOptionCount = dbRequest.shopifyOptionCount,
                faireOptionCount = dbRequest.faireOptionCount,
                scheduledAt = dbRequest.scheduledAt,
                status = dbState.status,
                shopifyVariantIds = shopifyVariantIds,
            )
        }
    }
}

private data class RequestSnapshot(
    val shopifyOptionCount: Int,
    val faireOptionCount: Int,
    val scheduledAt: DateTime,
    val status: BrandEntityResolutionRequestStatus,
    val shopifyVariantIds: List<Long>,
)
