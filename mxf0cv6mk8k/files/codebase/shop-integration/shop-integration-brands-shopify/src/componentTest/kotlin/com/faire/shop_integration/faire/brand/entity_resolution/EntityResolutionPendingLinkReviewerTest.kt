package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.api.isBadRequest
import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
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
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Confirm
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Deny
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Edit
import com.faire.shop_integration.faire.brand.order_match.ConvertMatchedBrandOrdersJob
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.variant_import.TriggerBrandPosProductOptionImportJob
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.events.PosProductOptionPriceChangedEventJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

private const val EMPTY_TRANSIENT_JSON = "{}"
private const val PENDING_SCORE = 0.6
private const val FIRST_VARIANT_ID = 1001L
private const val SECOND_VARIANT_ID = 1002L
private const val THIRD_VARIANT_ID = 1003L
private const val FOURTH_VARIANT_ID = 1004L
private const val OTHER_SHOPIFY_STORE_ID = "other-shopify-store"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionPendingLinkReviewerTest {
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
    private lateinit var faireProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var matchFactory: DbBrandProductOptionMatch.Factory

    @Inject
    private lateinit var pendingLinkFactory: DbBrandEntityResolutionPendingLink.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var reviewer: EntityResolutionPendingLinkReviewer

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
    fun `confirm links the proposed option with the entity resolution match source and publishes the sync jobs`() {
        val posProductId = createPosProduct()
        val variantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val proposedOption = createFaireOption()
        createPendingLink(proposedOption, variantId)

        applyDecisions(Confirm(proposedOption))

        assertThat(findMatches()).containsExactly(
            LinkSnapshot(proposedOption, variantId.toString(), MatchStatus.MATCHED, BrandMatchSource.AUTOMATIC_BY_ENTITY_RESOLUTION_2),
        )
        assertThat(findPendingLinkStatuses()).containsExactly(
            proposedOption to BrandEntityResolutionPendingLinkStatus.CONFIRMED,
        )
        assertPublishedJobsAfterLinking(linkedOptions = listOf(proposedOption), posProductId = posProductId, variantIds = listOf(variantId))
    }

    @Test
    fun `confirm links an option the brand has since ignored`() {
        val variantId = createVariant(createPosProduct(), FIRST_VARIANT_ID)
        val proposedOption = createFaireOption()
        createPendingLink(proposedOption, variantId)
        ignoreFaireOption(proposedOption)

        applyDecisions(Confirm(proposedOption))

        assertThat(findMatches()).containsExactly(
            LinkSnapshot(proposedOption, variantId.toString(), MatchStatus.MATCHED, BrandMatchSource.AUTOMATIC_BY_ENTITY_RESOLUTION_2),
        )
    }

    @Test
    fun `confirm of a variant that is no longer on the Shopify store is rejected and changes nothing`() {
        val confirmedOption = createFaireOption()
        val missingVariantOption = createFaireOption()
        createPendingLink(confirmedOption, createVariant(createPosProduct(), FIRST_VARIANT_ID))
        createPendingLink(missingVariantOption, SECOND_VARIANT_ID)

        assertThatThrownBy { applyDecisions(Confirm(confirmedOption), Confirm(missingVariantOption)) }
            .isInstanceOf<EntityNotFoundException>()
        assertNothingChanged(confirmedOption, missingVariantOption)
    }

    @Test
    fun `edit links the option to the edited variant manually and leaves the proposed variant to the link's variant import`() {
        val posProductId = createPosProduct()
        val proposedVariantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val editedVariantId = createVariant(posProductId, SECOND_VARIANT_ID)
        val pendingOption = createFaireOption()
        createPendingLink(pendingOption, proposedVariantId)

        applyDecisions(Edit(pendingOption, editedVariantId))

        assertThat(findMatches()).containsExactly(
            LinkSnapshot(pendingOption, editedVariantId.toString(), MatchStatus.MATCHED, BrandMatchSource.MANUAL),
        )
        assertThat(findPendingLinkStatuses()).containsExactly(
            pendingOption to BrandEntityResolutionPendingLinkStatus.EDITED,
        )
        assertPublishedJobsAfterLinking(linkedOptions = listOf(pendingOption), posProductId = posProductId, variantIds = listOf(editedVariantId))
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
    }

    @Test
    fun `edit to a variant on another product imports the product of the proposed variant`() {
        val proposedPosProductId = createPosProduct()
        val proposedVariantId = createVariant(proposedPosProductId, FIRST_VARIANT_ID)
        val editedVariantId = createVariant(createPosProduct(), SECOND_VARIANT_ID)
        val pendingOption = createFaireOption()
        createPendingLink(pendingOption, proposedVariantId)

        applyDecisions(Edit(pendingOption, editedVariantId))

        assertThat(findMatches()).containsExactly(
            LinkSnapshot(pendingOption, editedVariantId.toString(), MatchStatus.MATCHED, BrandMatchSource.MANUAL),
        )
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).containsExactly(
            CreateFaireBrandProductJob(brandLinkToken = brandsPosTester.brandLinkToken!!, posProductId = proposedPosProductId),
        )
    }

    @Test
    fun `edit to a variant already matched to another Faire product is rejected without changing anything`() {
        val posProductId = createPosProduct()
        val proposedVariantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val editedVariantId = createVariant(posProductId, SECOND_VARIANT_ID)
        val pendingOption = createFaireOption()
        createPendingLink(pendingOption, proposedVariantId)
        val otherProductOption = createFaireOption()
        createMatch(editedVariantId, otherProductOption)
        val otherProductToken = findProductToken(otherProductOption)

        assertThatThrownBy { applyDecisions(Edit(pendingOption, editedVariantId)) }
            .isBadRequest(
                message = "Shopify variant $editedVariantId is already linked to option \"Faire option\" " +
                    "of Faire product \"Faire product\". Unlink it from that product before linking it to this one.",
                field = "pos_option_external_id",
                entityToken = otherProductToken,
            )
        assertThat(findMatches().map { it.faireOptionToken }).containsExactly(otherProductOption)
        assertThat(findPendingLinkStatuses()).containsExactly(
            pendingOption to BrandEntityResolutionPendingLinkStatus.PENDING,
        )
        assertThat(jobPublisher.publishedJobs<ConvertMatchedBrandOrdersJob>()).isEmpty()
    }

    @Test
    fun `confirm of a variant already matched to another Faire product is rejected without changing anything`() {
        val posProductId = createPosProduct()
        val proposedVariantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val pendingOption = createFaireOption()
        createPendingLink(pendingOption, proposedVariantId)
        val otherProductOption = createFaireOption()
        createMatch(proposedVariantId, otherProductOption)
        val otherProductToken = findProductToken(otherProductOption)

        assertThatThrownBy { applyDecisions(Confirm(pendingOption)) }
            .isBadRequest(
                message = "Shopify variant $proposedVariantId is already linked to option \"Faire option\" " +
                    "of Faire product \"Faire product\". Unlink it from that product before linking it to this one.",
                field = "pos_option_external_id",
                entityToken = otherProductToken,
            )
        assertThat(findMatches().map { it.faireOptionToken }).containsExactly(otherProductOption)
        assertThat(findPendingLinkStatuses()).containsExactly(
            pendingOption to BrandEntityResolutionPendingLinkStatus.PENDING,
        )
    }

    @Test
    fun `confirm of a variant released by an edit in the same request is accepted`() {
        val posProductId = createPosProduct()
        val heldVariantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val freeVariantId = createVariant(posProductId, SECOND_VARIANT_ID)
        val holdingOption = createFaireOption()
        val confirmingOption = createFaireOption()
        createPendingLink(holdingOption, createVariant(posProductId, THIRD_VARIANT_ID))
        createPendingLink(confirmingOption, heldVariantId)
        createMatch(heldVariantId, holdingOption)

        applyDecisions(Confirm(confirmingOption), Edit(holdingOption, freeVariantId))

        assertThat(findMatches().map { it.faireOptionToken to it.posOptionExternalId }).containsExactlyInAnyOrder(
            confirmingOption to heldVariantId.toString(),
            holdingOption to freeVariantId.toString(),
        )
    }

    @Test
    fun `edits that move a variant to another Faire product in one request are accepted`() {
        val posProductId = createPosProduct()
        val firstProposedVariantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val secondProposedVariantId = createVariant(posProductId, SECOND_VARIANT_ID)
        val heldVariantId = createVariant(posProductId, THIRD_VARIANT_ID)
        val freeVariantId = createVariant(posProductId, FOURTH_VARIANT_ID)
        val firstOption = createFaireOption()
        val secondOption = createFaireOption()
        createPendingLink(firstOption, firstProposedVariantId)
        createPendingLink(secondOption, secondProposedVariantId)
        createMatch(heldVariantId, firstOption)

        applyDecisions(Edit(secondOption, heldVariantId), Edit(firstOption, freeVariantId))

        assertThat(findMatches().map { it.faireOptionToken to it.posOptionExternalId }).containsExactlyInAnyOrder(
            secondOption to heldVariantId.toString(),
            firstOption to freeVariantId.toString(),
        )
    }

    @Test
    fun `edit to the proposed variant is rejected`() {
        val proposedVariantId = createVariant(createPosProduct(), FIRST_VARIANT_ID)
        val pendingOption = createFaireOption()
        createPendingLink(pendingOption, proposedVariantId)

        assertThatThrownBy { applyDecisions(Edit(pendingOption, proposedVariantId)) }
            .isBadRequest("EDIT must pick a Shopify variant other than the proposed one; use CONFIRM [token=$pendingOption]")
        assertNothingChanged(pendingOption)
    }

    @Test
    fun `deny on a product that already has a link triggers a variant import`() {
        val posProductId = createPosProduct()
        val linkedVariantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val deniedVariantId = createVariant(posProductId, SECOND_VARIANT_ID)
        createMatch(linkedVariantId, createFaireOption())
        val proposedOption = createFaireOption()
        createPendingLink(proposedOption, deniedVariantId)
        jobPublisher.clearJobs(TriggerBrandPosProductOptionImportJob::class.java)

        applyDecisions(Deny(proposedOption))

        assertThat(findPendingLinkStatuses()).containsExactly(proposedOption to BrandEntityResolutionPendingLinkStatus.DENIED)
        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).containsExactly(
            TriggerBrandPosProductOptionImportJob(posProductId = posProductId, brandLinkToken = brandsPosTester.brandLinkToken!!),
        )
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ConvertMatchedBrandOrdersJob>()).isEmpty()
    }

    @Test
    fun `deny on a product with no link and no pending links creates the product`() {
        val posProductId = createPosProduct()
        val deniedVariantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val proposedOption = createFaireOption()
        createPendingLink(proposedOption, deniedVariantId)

        applyDecisions(Deny(proposedOption))

        assertThat(findPendingLinkStatuses()).containsExactly(proposedOption to BrandEntityResolutionPendingLinkStatus.DENIED)
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).containsExactly(
            CreateFaireBrandProductJob(brandLinkToken = brandsPosTester.brandLinkToken!!, posProductId = posProductId),
        )
        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `deny on a product that still has pending links publishes no import`() {
        val posProductId = createPosProduct()
        val deniedOption = createFaireOption()
        val stillPendingOption = createFaireOption()
        createPendingLink(deniedOption, createVariant(posProductId, FIRST_VARIANT_ID))
        createPendingLink(stillPendingOption, createVariant(posProductId, SECOND_VARIANT_ID))

        applyDecisions(Deny(deniedOption))

        assertThat(findPendingLinkStatuses()).containsExactlyInAnyOrder(
            deniedOption to BrandEntityResolutionPendingLinkStatus.DENIED,
            stillPendingOption to BrandEntityResolutionPendingLinkStatus.PENDING,
        )
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `confirm, edit and deny on one product leave the released variants to the variant import the links trigger`() {
        val posProductId = createPosProduct()
        val confirmedVariantId = createVariant(posProductId, FIRST_VARIANT_ID)
        val proposedVariantForEdit = createVariant(posProductId, SECOND_VARIANT_ID)
        val deniedVariantId = createVariant(posProductId, THIRD_VARIANT_ID)
        val editedVariantId = createVariant(posProductId, FOURTH_VARIANT_ID)
        val confirmedOption = createFaireOption()
        val editedOption = createFaireOption()
        val deniedOption = createFaireOption()
        createPendingLink(confirmedOption, confirmedVariantId)
        createPendingLink(editedOption, proposedVariantForEdit)
        createPendingLink(deniedOption, deniedVariantId)

        applyDecisions(Confirm(confirmedOption), Edit(editedOption, editedVariantId), Deny(deniedOption))

        assertThat(findMatches()).containsExactlyInAnyOrder(
            LinkSnapshot(
                confirmedOption,
                confirmedVariantId.toString(),
                MatchStatus.MATCHED,
                BrandMatchSource.AUTOMATIC_BY_ENTITY_RESOLUTION_2,
            ),
            LinkSnapshot(editedOption, editedVariantId.toString(), MatchStatus.MATCHED, BrandMatchSource.MANUAL),
        )
        assertThat(findPendingLinkStatuses()).containsExactlyInAnyOrder(
            confirmedOption to BrandEntityResolutionPendingLinkStatus.CONFIRMED,
            editedOption to BrandEntityResolutionPendingLinkStatus.EDITED,
            deniedOption to BrandEntityResolutionPendingLinkStatus.DENIED,
        )
        assertPublishedJobsAfterLinking(
            linkedOptions = listOf(confirmedOption, editedOption),
            posProductId = posProductId,
            variantIds = listOf(confirmedVariantId, editedVariantId),
        )
        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).containsExactly(
            TriggerBrandPosProductOptionImportJob(posProductId = posProductId, brandLinkToken = brandsPosTester.brandLinkToken!!),
        )
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
    }

    @Test
    fun `repeating each decision on a decided pending link changes nothing`() {
        val posProductId = createPosProduct()
        val confirmedOption = createFaireOption()
        val editedOption = createFaireOption()
        val deniedOption = createFaireOption()
        createPendingLink(confirmedOption, createVariant(posProductId, FIRST_VARIANT_ID))
        createPendingLink(editedOption, createVariant(posProductId, SECOND_VARIANT_ID))
        createPendingLink(deniedOption, createVariant(posProductId, THIRD_VARIANT_ID))
        val editedVariantId = createVariant(posProductId, FOURTH_VARIANT_ID)
        val decisions = arrayOf(Confirm(confirmedOption), Edit(editedOption, editedVariantId), Deny(deniedOption))
        applyDecisions(*decisions)
        val matchesAfterFirstCall = findMatches()
        val statusesAfterFirstCall = findPendingLinkStatuses()
        jobPublisher.clearAllJobs()

        applyDecisions(*decisions)

        assertThat(findMatches()).containsExactlyInAnyOrderElementsOf(matchesAfterFirstCall)
        assertThat(findPendingLinkStatuses()).containsExactlyInAnyOrderElementsOf(statusesAfterFirstCall)
        assertThat(jobPublisher.publishedJobs<ConvertMatchedBrandOrdersJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
    }

    @Test
    fun `a different decision on a decided pending link is rejected`() {
        val proposedOption = createFaireOption()
        createPendingLink(proposedOption, createVariant(createPosProduct(), FIRST_VARIANT_ID))
        applyDecisions(Confirm(proposedOption))

        assertThatThrownBy { applyDecisions(Deny(proposedOption)) }
            .isBadRequest("The pending link for Faire option $proposedOption is already CONFIRMED")
        assertThat(findPendingLinkStatuses()).containsExactly(proposedOption to BrandEntityResolutionPendingLinkStatus.CONFIRMED)
    }

    @Test
    fun `an edit to another variant on an edited pending link is rejected`() {
        val posProductId = createPosProduct()
        val pendingOption = createFaireOption()
        createPendingLink(pendingOption, createVariant(posProductId, FIRST_VARIANT_ID))
        applyDecisions(Edit(pendingOption, createVariant(posProductId, SECOND_VARIANT_ID)))

        assertThatThrownBy { applyDecisions(Edit(pendingOption, createVariant(posProductId, THIRD_VARIANT_ID))) }
            .isBadRequest("The pending link for Faire option $pendingOption is already EDITED")
    }

    @Test
    fun `an edit to a variant of another Shopify store is rejected as missing and changes nothing`() {
        val otherBrandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(Token.generate())
            .shopifyStoreId(OTHER_SHOPIFY_STORE_ID)
            .buildBrandTester()
            .getBrandLinkId()
        val otherStoreVariantId = createVariant(createPosProduct(dbBrandLinkId = otherBrandLinkId), FOURTH_VARIANT_ID)
        val posProductId = createPosProduct()
        val confirmedOption = createFaireOption()
        val pendingOption = createFaireOption()
        createPendingLink(confirmedOption, createVariant(posProductId, FIRST_VARIANT_ID))
        createPendingLink(pendingOption, createVariant(posProductId, SECOND_VARIANT_ID))

        assertThatThrownBy { applyDecisions(Confirm(confirmedOption), Edit(pendingOption, otherStoreVariantId)) }
            .isInstanceOf<EntityNotFoundException>()
        assertNothingChanged(confirmedOption, pendingOption)
    }

    @Test
    fun `an edit to a variant with its own pending link is rejected`() {
        val posProductId = createPosProduct()
        val pendingOption = createFaireOption()
        val otherPendingOption = createFaireOption()
        val otherProposedVariantId = createVariant(posProductId, SECOND_VARIANT_ID)
        createPendingLink(pendingOption, createVariant(posProductId, FIRST_VARIANT_ID))
        createPendingLink(otherPendingOption, otherProposedVariantId)

        assertThatThrownBy { applyDecisions(Edit(pendingOption, otherProposedVariantId), Confirm(otherPendingOption)) }
            .isBadRequest(
                "Edited Shopify variants [$otherProposedVariantId] have pending links of their own; deny them in the same request",
            )
        assertNothingChanged(pendingOption, otherPendingOption)
    }

    @Test
    fun `an edit to a variant with its own pending link succeeds when the request denies that pending link`() {
        val posProductId = createPosProduct()
        val pendingOption = createFaireOption()
        val otherPendingOption = createFaireOption()
        val otherProposedVariantId = createVariant(posProductId, SECOND_VARIANT_ID)
        createPendingLink(pendingOption, createVariant(posProductId, FIRST_VARIANT_ID))
        createPendingLink(otherPendingOption, otherProposedVariantId)

        applyDecisions(Edit(pendingOption, otherProposedVariantId), Deny(otherPendingOption))

        assertThat(findMatches()).containsExactly(
            LinkSnapshot(pendingOption, otherProposedVariantId.toString(), MatchStatus.MATCHED, BrandMatchSource.MANUAL),
        )
        assertThat(findPendingLinkStatuses()).containsExactlyInAnyOrder(
            pendingOption to BrandEntityResolutionPendingLinkStatus.EDITED,
            otherPendingOption to BrandEntityResolutionPendingLinkStatus.DENIED,
        )
    }

    @Test
    fun `a pending link on another brand link is rejected as missing and changes nothing`() {
        val otherBrandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(Token.generate())
            .shopifyStoreId(OTHER_SHOPIFY_STORE_ID)
            .buildBrandTester()
            .getBrandLinkId()
        val confirmedOption = createFaireOption()
        val otherBrandLinkOption = createFaireOption()
        createPendingLink(confirmedOption, createVariant(createPosProduct(), FIRST_VARIANT_ID))
        createPendingLink(otherBrandLinkOption, SECOND_VARIANT_ID, dbBrandLinkId = otherBrandLinkId)

        assertThatThrownBy { applyDecisions(Confirm(confirmedOption), Confirm(otherBrandLinkOption)) }
            .isBadRequest("No pending link found for Faire options [$otherBrandLinkOption]")
        assertNothingChanged(confirmedOption)
    }

    private fun applyDecisions(vararg decisions: EntityResolutionPendingLinkDecision) {
        brandsPosTester.inBrandLinkScope { reviewer.applyDecisions(decisions.toList()) }
    }

    private fun assertPublishedJobsAfterLinking(
        linkedOptions: List<Token<PRODUCT_OPTION>>,
        posProductId: Id<DbPosProduct>,
        variantIds: List<Long>,
    ) {
        val posOptionIds = findPosOptionIds(variantIds)
        assertThat(jobPublisher.publishedJobs<ConvertMatchedBrandOrdersJob>()).containsExactly(
            ConvertMatchedBrandOrdersJob(brandsPosTester.brandLinkToken!!, linkedOptions),
        )
        assertThat(jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>().single().posProductOptionIds)
            .containsExactlyInAnyOrderElementsOf(posOptionIds)
        with(jobPublisher.publishedJobs<PosProductOptionPriceChangedEventJob>().single()) {
            assertThat(productId).isEqualTo(posProductId)
            assertThat(optionIds).containsExactlyInAnyOrderElementsOf(posOptionIds)
        }
    }

    private fun assertNothingChanged(vararg pendingOptions: Token<PRODUCT_OPTION>) {
        assertThat(findMatches()).isEmpty()
        assertThat(findPendingLinkStatuses()).containsExactlyInAnyOrderElementsOf(
            pendingOptions.map { it to BrandEntityResolutionPendingLinkStatus.PENDING },
        )
        assertThat(jobPublisher.publishedJobs<ConvertMatchedBrandOrdersJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<CreateFaireBrandProductJob>()).isEmpty()
    }

    private fun createPendingLink(
        faireOptionToken: Token<PRODUCT_OPTION>,
        shopifyVariantId: Long,
        dbBrandLinkId: Id<DbBrandLink> = brandLinkId,
    ) {
        transactor.callPrimary { session ->
            pendingLinkFactory.create(
                session = session,
                dbBrandLink = session.load(dbBrandLinkId),
                faireProductOptionToken = faireOptionToken,
                requestToken = Token.generate(),
                shopifyVariantId = shopifyVariantId,
                confidenceScore = PENDING_SCORE,
            )
        }
    }

    private fun createMatch(shopifyVariantId: Long, faireOptionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            matchFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                dbFaireBrandProductOption = FaireBrandProductOptionQueries.findByToken(session, faireOptionToken),
                dbPosProductOption = PosProductOptionQueries.singleByExternalId(
                    session,
                    dbBrandLink.pos_link.id,
                    shopifyVariantId.toString(),
                ),
                matchSourceData = MatchSourceData.Simple(BrandMatchSource.MANUAL),
            )
        }
    }

    private fun findProductToken(faireOptionToken: Token<PRODUCT_OPTION>): Token<PRODUCT> {
        return transactor.callPrimaryReadOnly { session ->
            FaireBrandProductOptionQueries.findByToken(session, faireOptionToken).productToken
        }
    }

    private fun ignoreFaireOption(faireOptionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbMatch = matchFactory.create(
                session = session,
                brandLink = session.load(brandLinkId),
                dbFaireBrandProductOption = FaireBrandProductOptionQueries.findByToken(session, faireOptionToken),
            )
            dbMatch.ignoreMatch()
            session.update(dbMatch)
        }
    }

    private fun createFaireOption(brandToken: Token<BRAND> = brandsPosTester.brandToken): Token<PRODUCT_OPTION> {
        return transactor.callPrimary { session ->
            val dbProduct = faireProductFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = brandToken,
                name = "Faire product",
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            dbProduct.lifecycle_state2 = Product.LifecycleState.PUBLISHED
            session.update(dbProduct)
            val dbOption = faireProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = dbProduct,
                token = Token.generate(),
                name = "Faire option",
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            dbOption.lifecycle_state2 = Product.LifecycleState.PUBLISHED
            session.update(dbOption)
            dbOption.token
        }
    }

    private fun createPosProduct(dbBrandLinkId: Id<DbBrandLink> = brandLinkId): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosProduct = DbPosProduct(session.load(dbBrandLinkId).pos_link, "product-${UUID.randomUUID()}")
            dbPosProduct.external_updated_at = clock.currentInstant()
            dbPosProduct.transientJson = EMPTY_TRANSIENT_JSON
            session.save(dbPosProduct)
            dbPosProduct.id
        }
    }

    private fun createVariant(posProductId: Id<DbPosProduct>, variantId: Long): Long {
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            session.save(
                posProductOptionFactory.createInstance(
                    dbPosLink = dbPosProduct.pos_link,
                    dbPosProduct = dbPosProduct,
                    externalId = variantId.toString(),
                    externalUpdatedAt = clock.currentInstant(),
                    transientJson = EMPTY_TRANSIENT_JSON,
                ),
            )
        }
        return variantId
    }

    private fun findPosOptionIds(variantIds: List<Long>): List<Id<DbPosProductOption>> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductOptionQueries
                .findByExternalIds(session, session.load(brandLinkId).pos_link.id, variantIds.map { it.toString() })
                .values
                .map { it.id }
        }
    }

    private fun findMatches(): List<LinkSnapshot> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
                addEq(matches.brand_link, brandLinkId)
                addEq(matches.match_status, MatchStatus.MATCHED)
            }.list().map { dbMatch ->
                LinkSnapshot(
                    faireOptionToken = dbMatch.faireProductOptionToken,
                    posOptionExternalId = dbMatch.pos_product_option?.external_id,
                    matchStatus = dbMatch.match_status,
                    matchSource = dbMatch.match_source,
                )
            }
        }
    }

    private fun findPendingLinkStatuses(): List<Pair<Token<PRODUCT_OPTION>, BrandEntityResolutionPendingLinkStatus>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandEntityResolutionPendingLinkTable) { pendingLinks ->
                addEq(pendingLinks.brandLink, brandLinkId)
            }.list().map { it.faireProductOptionToken to it.status }
        }
    }
}

private data class LinkSnapshot(
    val faireOptionToken: Token<PRODUCT_OPTION>,
    val posOptionExternalId: String?,
    val matchStatus: MatchStatus,
    val matchSource: BrandMatchSource?,
)
