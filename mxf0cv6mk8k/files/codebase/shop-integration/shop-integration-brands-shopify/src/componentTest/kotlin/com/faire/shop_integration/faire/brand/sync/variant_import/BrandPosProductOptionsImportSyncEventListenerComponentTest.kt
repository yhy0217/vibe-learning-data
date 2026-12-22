package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionsImportSyncEventListenerComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var listener: BrandPosProductOptionsImportSyncEventListener

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var posLinkToken: Token<TokenType.RETAILER_POS_LINK>

    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        posLinkToken = brandsPosTester.posLinkToken!!
        posProductId = createPosProduct()
        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()
    }

    @Test
    fun `should publish pos product option import job when product options are added`() {
        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = createPosProductOptionsChangeSet {
                trackAddedItem(Id.generate())
            },
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).hasSize(1)

        val job = publishedJobs.single()
        assertThat(job.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
        assertThat(job.posProductId).isEqualTo(posProductId)
    }

    @Test
    fun `should publish pos product option import job when product options are updated`() {
        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = createChangeSetWithUpdatedOptions(),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).hasSize(1)

        val job = publishedJobs.single()
        assertThat(job.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
        assertThat(job.posProductId).isEqualTo(posProductId)
    }

    @Test
    fun `should not publish pos product option import job when product options are deleted`() {
        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = createPosProductOptionsChangeSet {
                trackRemovedItem(Id.generate())
            },
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should not publish pos product option import job when product is deleted`() {
        val deletedProductChangeSet = MutableChangeSet()
        deletedProductChangeSet += PropertyChange.Scalar(
            property = DbPosProduct::deleted,
            oldValue = false,
            newValue = true,
        )
        deletedProductChangeSet += createChangeSetWithUpdatedOptions()

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = deletedProductChangeSet,
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should not publish pos product option import job when product options are not changed`() {
        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = ChangeSet.EMPTY,
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should not publish pos product option import job when pos link is not SHOPIFY_SALES_CHANNEL_BRAND`() {
        transactor.callPrimary { session ->
            val dbPosLink = session.load(posProductId).pos_link
            dbPosLink.posSource = PosIntegrationSource.FAIRE_RETAILER // Change to a different source
        }

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = createChangeSetWithUpdatedOptions(),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should not publish pos product option import job when brand link is not active`() {
        brandsPosTester.unlinkPos()

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = createChangeSetWithUpdatedOptions(),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should not publish pos product option import job when integration onboarding is incomplete`() {
        brandsPosTester.resetIntegrationOnboardingStage()

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = createChangeSetWithUpdatedOptions(),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).isEmpty()
    }

    private fun createPosProduct(): Id<DbPosProduct> {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandsPosTester.getShopifyClient().addProduct(enrich = true)
        }

        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(
                session,
                brandsPosTester.posLinkId!!,
                shopifyProduct.id.toString(),
            ).id
        }
    }

    private fun createChangeSetWithUpdatedOptions(): ChangeSet {
        return createPosProductOptionsChangeSet {
            val optionChangeSet = MutableChangeSet()
            optionChangeSet += PropertyChange.Scalar(
                property = DbPosProductOption::name,
                oldValue = "Old Option Name",
                newValue = "Updated Option Name",
            )
            trackUpdatedItem(Id.generate(), optionChangeSet)
        }
    }

    private fun createPosProductOptionsChangeSet(
        init: MutableCollectionChangeSet<Id<DbPosProductOption>>.() -> Unit,
    ): ChangeSet {
        val optionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
        optionChangeSet.init()
        return optionChangeSet.toChangeSet(property = DbPosProduct::options)
    }
}
