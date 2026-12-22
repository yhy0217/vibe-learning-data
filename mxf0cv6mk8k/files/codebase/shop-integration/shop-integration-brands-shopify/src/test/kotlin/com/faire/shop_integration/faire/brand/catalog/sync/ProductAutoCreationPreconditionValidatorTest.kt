package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.toId
import com.faire.proto.data.PosIntegrationSource.FAIRE_RETAILER
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.INTEGRATION_ONBOARDING_STAGE_UNKNOWN
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.NOT_STARTED
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ProductAutoCreationPreconditionValidatorTest {
    private val session = mockk<ReadSession>(relaxed = true)
    private val releaseHelper = mockk<ProductAutoCreationAndStatusSyncReleaseHelper>(relaxed = true)
    private val validator = ProductAutoCreationPreconditionValidator(
        productAutoCreationAndStatusSyncReleaseHelper = releaseHelper,
    )

    private val brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()
    private val posLinkToken = Token.generate<RETAILER_POS_LINK>()
    private val brandLinkId = 1.toId<DbBrandLink>()
    private val posProductId = 2.toId<DbPosProduct>()
    private val dbBrandLink = mockk<DbBrandLink>(relaxed = true)
    private val dbPosProduct = mockk<DbPosProduct>(relaxed = true)

    @BeforeEach
    fun setUp() {
        mockkObject(BrandLinkQueries)
        mockkObject(BrandProductOptionMatchQueries)

        every { BrandLinkQueries.findByToken(any(), brandLinkToken) } returns dbBrandLink
        every { dbBrandLink.isActive() } returns true
        every { dbBrandLink.integrationOnboardingStage } returns PREFERENCES_SAVED
        every { dbBrandLink.pos_link.posSource } returns SHOPIFY_SALES_CHANNEL_BRAND
        every { dbBrandLink.importProductsToFaireAs } returns ProductCreationLifecycleState.PUBLISHED
        every { releaseHelper.isReleasedForBrandLink(any(), dbBrandLink) } returns true

        every { session.load(DbBrandLink::class.java, brandLinkId) } returns dbBrandLink
        every { session.load(DbPosProduct::class.java, posProductId) } returns dbPosProduct
        every { dbPosProduct.pos_link.token } returns posLinkToken
        every { dbPosProduct.deleted } returns false
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandLinkQueries)
        unmockkObject(BrandProductOptionMatchQueries)
    }

    @Test
    fun `validateBrandLink returns the brand link when every brand link check passes`() {
        assertThat(validator.validateBrandLink(session, brandLinkToken)).isSameAs(dbBrandLink)
    }

    @Test
    fun `validateBrandLink skips when the brand link is not active`() {
        every { dbBrandLink.isActive() } returns false

        assertThatThrownBy { validator.validateBrandLink(session, brandLinkToken) }
            .isInstanceOf<SkipJobException>()
            .hasMessage("Brand link $brandLinkToken is not active")
    }

    @Test
    fun `validateBrandLink skips when the brand has not finished onboarding`() {
        every { dbBrandLink.integrationOnboardingStage } returns NOT_STARTED

        assertThatThrownBy { validator.validateBrandLink(session, brandLinkToken) }
            .isInstanceOf<SkipJobException>()
            .hasMessage("Brand hasn't finished integration onboarding flow yet.")
    }

    @Test
    fun `validateBrandLink skips when the pos link is not a Shopify sales channel link`() {
        every { dbBrandLink.pos_link.posSource } returns FAIRE_RETAILER

        assertThatThrownBy { validator.validateBrandLink(session, brandLinkToken) }
            .isInstanceOf<SkipJobException>()
            .hasMessage("Not a SHOPIFY_SALES_CHANNEL_BRAND pos link")
    }

    @Test
    fun `validateBrandLink skips when product auto creation is not released for the brand`() {
        every { releaseHelper.isReleasedForBrandLink(any(), dbBrandLink) } returns false

        assertThatThrownBy { validator.validateBrandLink(session, brandLinkToken) }
            .isInstanceOf<SkipJobException>()
            .hasMessage("Product auto creation is not released for brand")
    }

    @Test
    fun `hasFinishedIntegrationOnboarding is true when the brand saved its integration preferences`() {
        assertThat(validator.hasFinishedIntegrationOnboarding(session, brandLinkId)).isTrue()
    }

    @Test
    fun `hasFinishedIntegrationOnboarding is false when the brand has not started onboarding`() {
        every { dbBrandLink.integrationOnboardingStage } returns NOT_STARTED

        assertThat(validator.hasFinishedIntegrationOnboarding(session, brandLinkId)).isFalse()
    }

    @Test
    fun `hasFinishedIntegrationOnboarding is false when the onboarding stage is unknown`() {
        every { dbBrandLink.integrationOnboardingStage } returns INTEGRATION_ONBOARDING_STAGE_UNKNOWN

        assertThat(validator.hasFinishedIntegrationOnboarding(session, brandLinkId)).isFalse()
    }

    @Test
    fun `isImportToFaireConfigured is true when the brand link imports products to Faire`() {
        assertThat(validator.isImportToFaireConfigured(session, brandLinkId)).isTrue()
    }

    @Test
    fun `isImportToFaireConfigured is false when the brand link does not import products to Faire`() {
        every { dbBrandLink.importProductsToFaireAs } returns null

        assertThat(validator.isImportToFaireConfigured(session, brandLinkId)).isFalse()
    }

    @Test
    fun `isPosProductDeleted is false when the pos product is not deleted`() {
        assertThat(validator.isPosProductDeleted(session, posProductId)).isFalse()
    }

    @Test
    fun `isPosProductDeleted is true when the pos product is deleted`() {
        every { dbPosProduct.deleted } returns true

        assertThat(validator.isPosProductDeleted(session, posProductId)).isTrue()
    }

    @Test
    fun `findMatchedFaireProductTokens returns nothing when the pos product is not matched`() {
        every {
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(any(), any(), any())
        } returns setOf()

        assertThat(validator.findMatchedFaireProductTokens(session, posProductId)).isEmpty()
    }

    @Test
    fun `findMatchedFaireProductTokens returns the Faire products matched to the pos product`() {
        val productToken = Token.generate<PRODUCT>()
        every {
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                session = session,
                posLinkToken = posLinkToken,
                posProductId = posProductId,
            )
        } returns setOf(productToken)

        assertThat(validator.findMatchedFaireProductTokens(session, posProductId)).containsExactly(productToken)
    }
}
