package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandProductAutoCreationSyncEventListenerTest {
    private val session = mockk<ReadSession>(relaxed = true)
    private val transactor = mockk<Transactor>()
    private val jobPublisher = mockk<JobPublisher>()
    private val releaseHelper = mockk<ProductAutoCreationAndStatusSyncReleaseHelper>()
    private val listener = BrandProductAutoCreationSyncEventListener(
        productAutoCreationAndStatusSyncReleaseHelper = releaseHelper,
        productAutoCreationPreconditionValidator = ProductAutoCreationPreconditionValidator(
            productAutoCreationAndStatusSyncReleaseHelper = releaseHelper,
        ),
        faireProductSoftDeletionDetector = mockk(),
        jobPublisher = jobPublisher,
        transactor = transactor,
    )

    private val posLinkToken = Token.generate<RETAILER_POS_LINK>()
    private val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()
    private val posLinkId = 1.toId<DbPosLink>()
    private val brandLinkId = 2.toId<DbBrandLink>()
    private val posProductId = 3.toId<DbPosProduct>()
    private val dbBrandLink = mockk<DbBrandLink>(relaxed = true)
    private val dbPosProduct = mockk<DbPosProduct>(relaxed = true)
    private val publishedJobs = mutableListOf<MqJob>()

    @BeforeEach
    fun setUp() {
        mockkObject(BrandLinkQueries)
        mockkObject(BrandProductOptionMatchQueries)

        every { transactor.callPrimaryReadOnly<Any?>(any(), any()) } answers {
            secondArg<(ReadSession) -> Any?>()(session)
        }
        every { jobPublisher.publish(capture(publishedJobs)) } returns Unit

        every { session.load(DbPosProduct::class.java, posProductId) } returns dbPosProduct
        every { session.load(DbBrandLink::class.java, brandLinkId) } returns dbBrandLink
        every { dbPosProduct.status } returns ShopifyProduct.Status.active.name
        every { dbPosProduct.deleted } returns false
        every { dbPosProduct.pos_link_id } returns posLinkId
        every { dbPosProduct.pos_link.token } returns posLinkToken

        every { BrandLinkQueries.findActiveByPosLinkId(any(), posLinkId) } returns dbBrandLink
        every { dbBrandLink.id } returns brandLinkId
        every { dbBrandLink.token } returns brandLinkToken
        every { dbBrandLink.faire_brand.token } returns Token.generate<BRAND>()
        every { dbBrandLink.pos_link.posSource } returns SHOPIFY_SALES_CHANNEL_BRAND
        every { dbBrandLink.integrationOnboardingStage } returns PREFERENCES_SAVED
        every { releaseHelper.isReleasedForBrandLink(any(), dbBrandLink) } returns true

        every {
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(any(), any(), any())
        } returns setOf()
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandLinkQueries)
        unmockkObject(BrandProductOptionMatchQueries)
    }

    @Test
    fun `publishes the product creation job when an onboarded brand activates a product`() {
        listener.onPosProductUpdated(posLinkToken, posProductId, productActivatedChangeSet())

        assertThat(publishedJobs).containsExactly(
            CreateFaireBrandProductJob(brandLinkToken = brandLinkToken, posProductId = posProductId),
        )
    }

    @ParameterizedTest
    @EnumSource(
        value = IntegrationOnboardingStage::class,
        names = ["PREFERENCES_SAVED"],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `does not publish the product creation job when the brand has not finished onboarding`(
        onboardingStage: IntegrationOnboardingStage,
    ) {
        every { dbBrandLink.integrationOnboardingStage } returns onboardingStage

        listener.onPosProductUpdated(posLinkToken, posProductId, productActivatedChangeSet())

        assertThat(publishedJobs).isEmpty()
    }

    private fun productActivatedChangeSet(): MutableChangeSet {
        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Scalar(
            DbPosProduct::status,
            ShopifyProduct.Status.draft.name,
            ShopifyProduct.Status.active.name,
        )
        return changeSet
    }
}
