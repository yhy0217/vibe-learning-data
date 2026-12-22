package com.faire.catalogs.prepack

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.prepack.backfill.CatalogsPublishPrepacksS3Backfill
import com.faire.catalogs.prepack.metrics.PublishPrepacksS3BackfillMetric
import com.faire.catalogs.prepack.metrics.PublishPrepacksS3BackfillMetric.Labels
import com.faire.catalogs.prepack.metrics.PublishPrepacksS3BackfillMetric.Result
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.deletePrepackCollection
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsPrepackTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private object CatalogsPublishPrepacksS3BackfillTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
@ExtendWith(TestMetricsExtension::class)
internal class CatalogsPublishPrepacksS3BackfillTest {
    @MiskTestModule
    private val module = CatalogsPublishPrepacksS3BackfillTestModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsPrepackTestScenario.Factory

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var prepack: ProductCollection
    private lateinit var prepackToken: Token<PREPACK>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        product = testScenario.prepackProduct
        prepack = testScenario.prepackCollection
        prepackToken = prepack.token!!.toToken()
        productToken = product.token!!.toToken()
    }

    @Test
    fun `publishes a draft prepack and recomputes product and option sale state`() {
        setPrepackState(prepack, State.DRAFT)
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(dbProduct.getNonDeletedOptions()).allMatch {
                it.states.state == Product.State.SALES_PAUSED && !it.orderability.soldInPrePacks
            }
        }
        uploadToS3(prepackToken.id)

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThat(prepackState(prepackToken)).isEqualTo(State.PUBLISHED)
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.FOR_SALE)
            assertThat(dbProduct.getNonDeletedOptions()).allMatch {
                it.states.state == Product.State.FOR_SALE && it.orderability.soldInPrePacks
            }
        }
        assertThatResult(Result.PUBLISHED).hasCountOf(1)
    }

    @Test
    fun `publishes an archived prepack`() {
        setPrepackState(prepack, State.ARCHIVED)
        uploadToS3(prepackToken.id)

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThat(prepackState(prepackToken)).isEqualTo(State.PUBLISHED)
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.FOR_SALE)
            assertThat(dbProduct.getNonDeletedOptions()).allMatch { it.orderability.soldInPrePacks }
        }
        assertThatResult(Result.PUBLISHED).hasCountOf(1)
    }

    @Test
    fun `leaves an already published prepack untouched`() {
        val versionBefore = prepackVersion(prepackToken)
        uploadToS3(prepackToken.id)

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThat(prepackState(prepackToken)).isEqualTo(State.PUBLISHED)
        assertThat(prepackVersion(prepackToken)).isEqualTo(versionBefore)
        assertThatResult(Result.ALREADY_PUBLISHED).hasCountOf(1)
    }

    @Test
    fun `does not resurrect a deleted prepack`() {
        brandUser.deletePrepackCollection(prepackToken.id)
        uploadToS3(prepackToken.id)

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThat(prepackState(prepackToken)).isEqualTo(State.DELETED)
        assertThatResult(Result.SKIPPED_DELETED).hasCountOf(1)
    }

    @Test
    fun `skips an unknown prepack token`() {
        uploadToS3(Token.generate<PREPACK>().id)

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThatResult(Result.NOT_FOUND).hasCountOf(1)
    }

    @Test
    fun `skips malformed and blank lines and still publishes valid ones`() {
        setPrepackState(prepack, State.DRAFT)
        uploadToS3("not_a_prepack_token\n   \n  ${prepackToken.id}  ")

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThat(prepackState(prepackToken)).isEqualTo(State.PUBLISHED)
        assertThatResult(Result.INVALID_TOKEN).hasCountOf(1)
        assertThatResult(Result.BLANK_LINE).hasCountOf(1)
        assertThatResult(Result.PUBLISHED).hasCountOf(1)
    }

    @Test
    fun `dry run does not change the prepack`() {
        setPrepackState(prepack, State.DRAFT)
        val versionBefore = prepackVersion(prepackToken)
        uploadToS3(prepackToken.id)

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>(dryRun = true)

        assertThat(prepackState(prepackToken)).isEqualTo(State.DRAFT)
        assertThat(prepackVersion(prepackToken)).isEqualTo(versionBefore)
        assertThatMetric(PublishPrepacksS3BackfillMetric)
            .withLabels(Labels.RESULT withValue Result.PUBLISHED, Labels.DRY_RUN withValue true)
            .hasCountOf(1)
    }

    @Test
    fun `skips a prepack that fails validation and publishes the rest`() {
        setPrepackState(prepack, State.DRAFT)
        val (otherProduct, otherPrepack) = buildOtherPrepack()
        setPrepackState(otherPrepack, State.DRAFT)
        setFirstOptionLifecycleState(otherProduct, Product.LifecycleState.UNPUBLISHED)
        val otherPrepackToken = otherPrepack.token!!.toToken<PREPACK>()
        uploadToS3("${otherPrepackToken.id}\n${prepackToken.id}")

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThat(prepackState(prepackToken)).isEqualTo(State.PUBLISHED)
        assertThat(prepackState(otherPrepackToken)).isEqualTo(State.DRAFT)
        assertThatResult(Result.PUBLISHED).hasCountOf(1)
        assertThatResult(Result.VALIDATION_FAILED).hasCountOf(1)
    }

    @Test
    fun `skips a prepack with a deleted option instead of publishing it without that item`() {
        setPrepackState(prepack, State.DRAFT)
        setFirstOptionLifecycleState(product, Product.LifecycleState.SOFT_DELETED)
        uploadToS3(prepackToken.id)

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThat(prepackState(prepackToken)).isEqualTo(State.DRAFT)
        assertThatResult(Result.VALIDATION_FAILED).hasCountOf(1)
    }

    @Test
    fun `re-running the same file is a no-op for prepacks it already published`() {
        setPrepackState(prepack, State.DRAFT)
        uploadToS3(prepackToken.id)

        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()
        val versionAfterFirstRun = prepackVersion(prepackToken)
        backfila.runBackfill<CatalogsPublishPrepacksS3Backfill>()

        assertThat(prepackState(prepackToken)).isEqualTo(State.PUBLISHED)
        assertThat(prepackVersion(prepackToken)).isEqualTo(versionAfterFirstRun)
        assertThatResult(Result.PUBLISHED).hasCountOf(1)
        assertThatResult(Result.ALREADY_PUBLISHED).hasCountOf(1)
    }

    private fun buildOtherPrepack(): Pair<Product, ProductCollection> {
        return prePackProductBuilderProvider.get()
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
    }

    private fun setPrepackState(collection: ProductCollection, state: State) {
        brandUser.createOrUpdatePrepack(collection.copy(state = state))
        assertThat(prepackState(collection.token!!.toToken())).isEqualTo(state)
    }

    private fun setFirstOptionLifecycleState(product: Product, lifecycleState: Product.LifecycleState) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(
                session,
                product.options.first().token!!.toToken<PRODUCT_OPTION>(),
            )
            dbOption.states.lifecycleState = lifecycleState
            session.update(dbOption)
        }
    }

    private fun prepackState(token: Token<PREPACK>): State {
        return transactor.callPrimaryReadOnly { session -> ProductCollectionQueries.findByToken(session, token).state }
    }

    private fun prepackVersion(token: Token<PREPACK>): Long {
        return transactor.callPrimaryReadOnly { session -> ProductCollectionQueries.findByToken(session, token).version }
    }

    private fun assertThatResult(result: Result) = assertThatMetric(PublishPrepacksS3BackfillMetric)
        .withLabels(Labels.RESULT withValue result, Labels.DRY_RUN withValue false)

    private fun uploadToS3(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = CatalogsPublishPrepacksS3Backfill.FILE_NAME,
            content = content,
        )
    }
}
