package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries.BrandAuditTokenAndState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries
import com.faire.catalogs.pricing_parity.mispricing.service.ProductOptionRetailPriceFetcher
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewTestFixtures.FAIRE_PRICE
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewTestFixtures.MSRP_TEN
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewTestFixtures.MSRP_TWELVE
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewPriceAuditAssigner
import com.faire.catalogs.pricing_parity.msrp_review.service.ProductOptionPriceGroupingKey
import com.faire.catalogs.pricing_parity.msrp_review.service.ReviewItemAssignment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewPriceAuditAssignerTest {
    private val session = mockk<ReadSession>()
    private val retailPriceFetcher = mockk<ProductOptionRetailPriceFetcher>()
    private val assigner = MsrpReviewPriceAuditAssigner(retailPriceFetcher)

    @BeforeEach
    fun setUp() {
        mockkObject(MsrpReviewAuditQueries)
        mockkObject(MsrpReviewItemProductOptionQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpReviewAuditQueries)
        unmockkObject(MsrpReviewItemProductOptionQueries)
    }

    @Test
    fun `returns empty list when there are no prices to review`() {
        val assignments = assigner.assignProductUniversePricesToAuditAndReview(
            session = session,
            pricesToReview = listOf(),
        )

        assertThat(assignments).isEmpty()
    }

    @Test
    fun `IN_INITIAL_REVIEW — price for an option already on a review re-points that review`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val activeAudit = Token.generate<MSRP_REVIEW_AUDIT>()
        val existingReviewToken = Token.generate<MSRP_REVIEW_ITEM>()
        val price = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, option)

        MsrpReviewTestFixtures.stubBrandHasSingleActiveAudit(session, brand, activeAudit, MsrpReviewAuditState.IN_INITIAL_REVIEW)
        MsrpReviewTestFixtures.stubReviewOptionsForActiveAudit(
            session = session,
            audit = activeAudit,
            products = setOf(product),
            rows = listOf(
                MsrpReviewTestFixtures.buildReviewItemProductOptionWithProductUniversePrice(
                    brand,
                    activeAudit,
                    existingReviewToken,
                    option,
                    product,
                    MSRP_TEN,
                ),
            ),
        )
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(retailPriceFetcher, session, setOf(option), mapOf(option to FAIRE_PRICE))

        val assignment = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(price)).single()

        assertThat(assignment.candidate).isEqualTo(price)
        assertThat(assignment.reviewItem)
            .isEqualTo(ReviewItemAssignment.ReplacePriceInExistingReviewOption(existingReviewToken))
    }

    @Test
    fun `IN_INITIAL_REVIEW — re-point shifts grouping so a later same-run price at the new grouping attaches to the same review`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val optionOnReview = Token.generate<PRODUCT_OPTION>()
        val otherOption = Token.generate<PRODUCT_OPTION>()
        val activeAudit = Token.generate<MSRP_REVIEW_AUDIT>()
        val reviewToken = Token.generate<MSRP_REVIEW_ITEM>()
        // First captured: the option-on-review gets a fresher price with a different MSRP.
        val rePoint = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, optionOnReview, MSRP_TWELVE, DateTime(1L))
        // Second captured: a different option on the same product with the new MSRP.
        val followUp = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, otherOption, MSRP_TWELVE, DateTime(2L))

        MsrpReviewTestFixtures.stubBrandHasSingleActiveAudit(session, brand, activeAudit, MsrpReviewAuditState.IN_INITIAL_REVIEW)
        MsrpReviewTestFixtures.stubReviewOptionsForActiveAudit(
            session = session,
            audit = activeAudit,
            products = setOf(product),
            rows = listOf(
                MsrpReviewTestFixtures.buildReviewItemProductOptionWithProductUniversePrice(
                    brand,
                    activeAudit,
                    reviewToken,
                    optionOnReview,
                    product,
                    MSRP_TEN,
                ),
            ),
        )
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(
            retailPriceFetcher = retailPriceFetcher,
            session = session,
            options = setOf(optionOnReview, otherOption),
            prices = mapOf(optionOnReview to FAIRE_PRICE, otherOption to FAIRE_PRICE),
        )

        val assignments = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(rePoint, followUp))

        assertThat(assignments[0].reviewItem)
            .isEqualTo(ReviewItemAssignment.ReplacePriceInExistingReviewOption(reviewToken))
        assertThat(assignments[1].reviewItem)
            .isEqualTo(ReviewItemAssignment.AttachPriceAsNewOptionToExistingReview(reviewToken))
    }

    @Test
    fun `IN_INITIAL_REVIEW — price matching an existing review's grouping attaches to it`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val newOption = Token.generate<PRODUCT_OPTION>()
        val optionOnReview = Token.generate<PRODUCT_OPTION>()
        val activeAudit = Token.generate<MSRP_REVIEW_AUDIT>()
        val existingReviewToken = Token.generate<MSRP_REVIEW_ITEM>()
        val price = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, newOption, MSRP_TEN)

        MsrpReviewTestFixtures.stubBrandHasSingleActiveAudit(session, brand, activeAudit, MsrpReviewAuditState.IN_INITIAL_REVIEW)
        MsrpReviewTestFixtures.stubReviewOptionsForActiveAudit(
            session = session,
            audit = activeAudit,
            products = setOf(product),
            rows = listOf(
                MsrpReviewTestFixtures.buildReviewItemProductOptionWithProductUniversePrice(
                    brand,
                    activeAudit,
                    existingReviewToken,
                    optionOnReview,
                    product,
                    MSRP_TEN,
                ),
            ),
        )
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(
            retailPriceFetcher = retailPriceFetcher,
            session = session,
            options = setOf(newOption, optionOnReview),
            prices = mapOf(newOption to FAIRE_PRICE, optionOnReview to FAIRE_PRICE),
        )

        val assignment = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(price)).single()

        assertThat(assignment.reviewItem)
            .isEqualTo(ReviewItemAssignment.AttachPriceAsNewOptionToExistingReview(existingReviewToken))
    }

    @Test
    fun `IN_INITIAL_REVIEW — price with no matching review opens a new review on the active audit`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val activeAudit = Token.generate<MSRP_REVIEW_AUDIT>()
        val price = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, option, MSRP_TEN)

        MsrpReviewTestFixtures.stubBrandHasSingleActiveAudit(session, brand, activeAudit, MsrpReviewAuditState.IN_INITIAL_REVIEW)
        MsrpReviewTestFixtures.stubReviewOptionsForActiveAudit(
            session = session,
            audit = activeAudit,
            products = setOf(product),
            rows = listOf(),
        )
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(retailPriceFetcher, session, setOf(option), mapOf(option to FAIRE_PRICE))

        val assignment = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(price)).single()

        val newReview = assignment.reviewItem as ReviewItemAssignment.NewReviewInExistingAudit
        assertThat(newReview.auditToken).isEqualTo(activeAudit)
        assertThat(newReview.productOptionGroupingKey).isEqualTo(
            ProductOptionPriceGroupingKey(
                productToken = product,
                faireRetailPrice = FAIRE_PRICE,
                referenceMsrp = MSRP_TEN,
            ),
        )
    }

    @Test
    fun `IN_INITIAL_REVIEW — two prices sharing a grouping produce value-equal NewReviewInExistingAudit assignments`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()
        val activeAudit = Token.generate<MSRP_REVIEW_AUDIT>()
        val priceA = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, optionA, MSRP_TEN, DateTime(1L))
        val priceB = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, optionB, MSRP_TEN, DateTime(2L))

        MsrpReviewTestFixtures.stubBrandHasSingleActiveAudit(session, brand, activeAudit, MsrpReviewAuditState.IN_INITIAL_REVIEW)
        MsrpReviewTestFixtures.stubReviewOptionsForActiveAudit(
            session = session,
            audit = activeAudit,
            products = setOf(product),
            rows = listOf(),
        )
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(
            retailPriceFetcher = retailPriceFetcher,
            session = session,
            options = setOf(optionA, optionB),
            prices = mapOf(optionA to FAIRE_PRICE, optionB to FAIRE_PRICE),
        )

        val assignments = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(priceA, priceB))

        val newA = assignments[0].reviewItem as ReviewItemAssignment.NewReviewInExistingAudit
        val newB = assignments[1].reviewItem as ReviewItemAssignment.NewReviewInExistingAudit
        assertThat(newB).isEqualTo(newA)
    }

    @Test
    fun `IN_SECONDARY_REVIEW — price for an option already on a review re-points that review`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val activeAudit = Token.generate<MSRP_REVIEW_AUDIT>()
        val existingReviewToken = Token.generate<MSRP_REVIEW_ITEM>()
        val price = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, option)

        MsrpReviewTestFixtures.stubBrandHasSingleActiveAudit(session, brand, activeAudit, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        MsrpReviewTestFixtures.stubReviewOptionsForActiveAudit(
            session = session,
            audit = activeAudit,
            products = setOf(product),
            rows = listOf(
                MsrpReviewTestFixtures.buildReviewItemProductOptionWithProductUniversePrice(
                    brand,
                    activeAudit,
                    existingReviewToken,
                    option,
                    product,
                    MSRP_TEN,
                ),
            ),
        )
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(retailPriceFetcher, session, setOf(option), mapOf(option to FAIRE_PRICE))

        val assignment = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(price)).single()

        assertThat(assignment.reviewItem)
            .isEqualTo(ReviewItemAssignment.ReplacePriceInExistingReviewOption(existingReviewToken))
    }

    @Test
    fun `IN_SECONDARY_REVIEW — price whose option is not on a review is left unassigned`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val activeAudit = Token.generate<MSRP_REVIEW_AUDIT>()
        val price = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, option)

        MsrpReviewTestFixtures.stubBrandHasSingleActiveAudit(session, brand, activeAudit, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        MsrpReviewTestFixtures.stubReviewOptionsForActiveAudit(
            session = session,
            audit = activeAudit,
            products = setOf(product),
            rows = listOf(),
        )
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(retailPriceFetcher, session, setOf(option), mapOf(option to FAIRE_PRICE))

        val assignment = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(price)).single()

        assertThat(assignment.reviewItem)
            .isEqualTo(ReviewItemAssignment.None)
    }

    @Test
    fun `REVIEWS_COMPLETED — every price is left unassigned`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val activeAudit = Token.generate<MSRP_REVIEW_AUDIT>()
        val price = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, option)

        MsrpReviewTestFixtures.stubBrandHasSingleActiveAudit(session, brand, activeAudit, MsrpReviewAuditState.REVIEWS_COMPLETED)
        // REVIEWS_COMPLETED audits are filtered out of the review-options query, so it runs
        // with an empty audit set and is expected to return nothing.
        MsrpReviewTestFixtures.stubNoReviewOptionsWhenNoReviewableAudit(session, setOf(product))
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(retailPriceFetcher, session, setOf(option), mapOf(option to FAIRE_PRICE))

        val assignment = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(price)).single()

        assertThat(assignment.reviewItem)
            .isEqualTo(ReviewItemAssignment.None)
    }

    @Test
    fun `no active audit — opens a new audit for the brand and a new review on it`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val price = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, option, MSRP_TEN)

        MsrpReviewTestFixtures.stubBrandHasNoActiveAudit(session, brand)
        MsrpReviewTestFixtures.stubNoReviewOptionsWhenNoReviewableAudit(session, setOf(product))
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(retailPriceFetcher, session, setOf(option), mapOf(option to FAIRE_PRICE))

        val assignment = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(price)).single()

        val newReview = assignment.reviewItem as ReviewItemAssignment.NewReviewInNewAudit
        assertThat(newReview.brandToken).isEqualTo(brand)
        assertThat(newReview.productOptionGroupingKey).isEqualTo(
            ProductOptionPriceGroupingKey(
                productToken = product,
                faireRetailPrice = FAIRE_PRICE,
                referenceMsrp = MSRP_TEN,
            ),
        )
    }

    @Test
    fun `no active audit — same-brand prices with the same grouping produce value-equal NewReviewInNewAudit assignments`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()
        val priceA = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, optionA, MSRP_TEN, DateTime(1L))
        val priceB = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, optionB, MSRP_TEN, DateTime(2L))

        MsrpReviewTestFixtures.stubBrandHasNoActiveAudit(session, brand)
        MsrpReviewTestFixtures.stubNoReviewOptionsWhenNoReviewableAudit(session, setOf(product))
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(
            retailPriceFetcher = retailPriceFetcher,
            session = session,
            options = setOf(optionA, optionB),
            prices = mapOf(optionA to FAIRE_PRICE, optionB to FAIRE_PRICE),
        )

        val assignments = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(priceA, priceB))

        val newA = assignments[0].reviewItem as ReviewItemAssignment.NewReviewInNewAudit
        val newB = assignments[1].reviewItem as ReviewItemAssignment.NewReviewInNewAudit
        assertThat(newB).isEqualTo(newA)
    }

    @Test
    fun `brand with more than one active audit is skipped from the run`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val price = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(brand, product, option)
        val audit1 = Token.generate<MSRP_REVIEW_AUDIT>()
        val audit2 = Token.generate<MSRP_REVIEW_AUDIT>()

        every {
            MsrpReviewAuditQueries.findAuditTokensByBrandsAndStates(
                session = session,
                brandTokens = setOf(brand),
                states = MsrpReviewAuditState.ACTIVE_STATES,
            )
        } returns mapOf(
            brand to listOf(
                BrandAuditTokenAndState(brand, audit1, MsrpReviewAuditState.IN_INITIAL_REVIEW),
                BrandAuditTokenAndState(brand, audit2, MsrpReviewAuditState.IN_SECONDARY_REVIEW),
            ),
        )

        val assignments = assigner.assignProductUniversePricesToAuditAndReview(session, listOf(price))

        assertThat(assignments).isEmpty()
    }

    @Test
    fun `brand with more than one active audit is skipped but other brands still produce assignments`() {
        val skippedBrand = Token.generate<BRAND>()
        val skippedProduct = Token.generate<PRODUCT>()
        val skippedOption = Token.generate<PRODUCT_OPTION>()
        val skippedPrice = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(skippedBrand, skippedProduct, skippedOption)
        val audit1 = Token.generate<MSRP_REVIEW_AUDIT>()
        val audit2 = Token.generate<MSRP_REVIEW_AUDIT>()

        val healthyBrand = Token.generate<BRAND>()
        val healthyProduct = Token.generate<PRODUCT>()
        val healthyOption = Token.generate<PRODUCT_OPTION>()
        val healthyPrice = MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(healthyBrand, healthyProduct, healthyOption, MSRP_TEN)

        every {
            MsrpReviewAuditQueries.findAuditTokensByBrandsAndStates(
                session = session,
                brandTokens = setOf(skippedBrand, healthyBrand),
                states = MsrpReviewAuditState.ACTIVE_STATES,
            )
        } returns mapOf(
            skippedBrand to listOf(
                BrandAuditTokenAndState(skippedBrand, audit1, MsrpReviewAuditState.IN_INITIAL_REVIEW),
                BrandAuditTokenAndState(skippedBrand, audit2, MsrpReviewAuditState.IN_SECONDARY_REVIEW),
            ),
        )
        // After skipping the violating brand, only the healthy brand's product token reaches the
        // review-options lookups, and only its option needs a Faire retail price.
        MsrpReviewTestFixtures.stubNoReviewOptionsWhenNoReviewableAudit(session, setOf(healthyProduct))
        MsrpReviewTestFixtures.stubFaireRetailPricesForOptions(
            retailPriceFetcher,
            session,
            setOf(healthyOption),
            mapOf(healthyOption to FAIRE_PRICE),
        )

        val assignments = assigner
            .assignProductUniversePricesToAuditAndReview(session, listOf(skippedPrice, healthyPrice))

        assertThat(assignments).hasSize(1)
        assertThat(assignments.single().candidate).isEqualTo(healthyPrice)
        val newReview = assignments.single().reviewItem as ReviewItemAssignment.NewReviewInNewAudit
        assertThat(newReview.brandToken).isEqualTo(healthyBrand)
    }
}
