package com.faire.product.taxonomy

import com.faire.brand.BrandDbSeeder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.FakeProductFeedbackRecorder
import com.faire.product.FakeProductFeedbackRecorder.PredictedTaxonomyTypeReview
import com.faire.product.FakeProductFeedbackRecorder.SuggestedTaxonomyTypeReview
import com.faire.product.ProductComponentTestFixture
import com.faire.product.ProductFeedbackRecorder
import com.faire.proto.data.ProductFeedbackData.Source.LLAVA_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.LLM_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.NO_TAXONOMY
import com.faire.proto.data.ProductFeedbackData.Source.OFFLINE_PREDICTION
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.DbTaxonomyType
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
@MiskTest(startService = true)
internal class TaxonomyPredictionReviewJobHandlerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(DbTaxonomyType::class)
        .addModules(BackendDbInfraTestModule)
        .addModules(object : KAbstractModule() {
            override fun configure() {
                bind<ProductFeedbackRecorder>().to<FakeProductFeedbackRecorder>()
            }
        })
        .withClassUnderTest(TaxonomyPredictionReviewJobHandler::class)
        .buildMiskTestModule(TaxonomyPredictionReviewJobHandlerTest::class)

    @Inject
    private lateinit var handler: TaxonomyPredictionReviewJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var taxonomyTypeFactory: DbTaxonomyType.Factory

    @Inject
    private lateinit var productFeedbackRecorder: FakeProductFeedbackRecorder

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var differentTaxonomyTypeToken: Token<TAXONOMY_TYPE>

    @BeforeEach
    fun setup() {
        val brandToken = brandDbSeeder.seed()

        val dbTaxonomyType = transactor.callPrimary { session ->
            taxonomyTypeFactory.create(
                session = session,
                name = "Coffee Beans",
                groupName = "Beverages",
                cleanName = "coffee_beans",
                targetCustomer = TaxonomyType.TargetCustomer.ALL_CUSTOMERS,
                localeKey = LocaleKey.ENGLISH,
            )
        }
        taxonomyTypeToken = dbTaxonomyType.token

        productToken = transactor.callPrimary { session ->
            ProductComponentTestFixture.create(
                session = session,
                brandToken = brandToken,
                taxonomyType = dbTaxonomyType,
            )
        }.token

        differentTaxonomyTypeToken = "taxonomy_type_different".toToken()
    }

    @Test
    fun `handles taxonomy type token mismatch with tryLater`() {
        val job = TaxonomyPredictionReviewJob(
            productToken = productToken,
            taxonomyTypeToken = differentTaxonomyTypeToken,
            source = LLAVA_PREDICTION,
        )

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.NOT_READY)
        assertThat(result.message).contains("taxonomy type is not in sync with job")
        assertThat(result.message).contains(productToken.toString())
        assertThat(result.message).contains(differentTaxonomyTypeToken.toString())
    }

    @Test
    fun `handles product not yet replicated with tryLater`() {
        val nonExistentProductToken = "product_nonexistent".toToken<PRODUCT>()
        val job = TaxonomyPredictionReviewJob(
            productToken = nonExistentProductToken,
            taxonomyTypeToken = taxonomyTypeToken,
            source = LLAVA_PREDICTION,
        )

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.NOT_READY)
        assertThat(result.message).contains("Product not yet replicated")
        assertThat(result.message).contains(nonExistentProductToken.toString())
    }

    @Test
    fun `successfully creates review when tokens match for LLAVA_PREDICTION`() {
        val job = TaxonomyPredictionReviewJob(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            source = LLAVA_PREDICTION,
        )

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(productFeedbackRecorder.predictedTaxonomyTypeReviews)
            .containsExactly(PredictedTaxonomyTypeReview(productToken, LLAVA_PREDICTION))
    }

    @Test
    fun `successfully creates review when tokens match for LLM_PREDICTION`() {
        val job = TaxonomyPredictionReviewJob(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            source = LLM_PREDICTION,
        )

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(productFeedbackRecorder.predictedTaxonomyTypeReviews)
            .containsExactly(PredictedTaxonomyTypeReview(productToken, LLM_PREDICTION))
    }

    @Test
    fun `successfully creates review when tokens match for OFFLINE_PREDICTION`() {
        val job = TaxonomyPredictionReviewJob(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            source = OFFLINE_PREDICTION,
        )

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(productFeedbackRecorder.offlinePredictionReviewProductTokens).containsExactly(productToken)
    }

    @Test
    fun `handles null taxonomy type token in job`() {
        val job = TaxonomyPredictionReviewJob(
            productToken = productToken,
            taxonomyTypeToken = null,
            source = LLAVA_PREDICTION,
        )

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.NOT_READY)
        assertThat(result.message).contains("taxonomy type is not in sync with job")
    }

    @Test
    fun `creates a suggested review once the product taxonomy type is in sync`() {
        val job = TaxonomyPredictionReviewJob(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            source = LLM_PREDICTION,
            suggestedTaxonomyTypeToken = differentTaxonomyTypeToken,
        )

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(productFeedbackRecorder.suggestedTaxonomyTypeReviews)
            .containsExactly(SuggestedTaxonomyTypeReview(productToken, differentTaxonomyTypeToken, LLM_PREDICTION))
        assertThat(productFeedbackRecorder.predictedTaxonomyTypeReviews).isEmpty()
    }

    @Test
    fun `waits for the product taxonomy type to sync before creating a suggested review`() {
        val job = TaxonomyPredictionReviewJob(
            productToken = productToken,
            taxonomyTypeToken = null,
            source = NO_TAXONOMY,
            suggestedTaxonomyTypeToken = differentTaxonomyTypeToken,
        )

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.NOT_READY)
        assertThat(result.message).contains("taxonomy type is not in sync with job")
    }
}
