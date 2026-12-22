package com.faire.catalogs.prepack

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createOrUpdatePrepackBatch
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.UpdateEntityListener
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.scenario.TestScenarioRunner
import com.google.inject.AbstractModule
import com.google.inject.Provider
import com.google.inject.multibindings.Multibinder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val WHOLESALE_PRICE_CENTS = 20_00L
private const val UNIT_MULTIPLIER = 1L
private const val SIZE_VARIATION_NAME = "Size"
private const val SIZE_XS = "XS"
private const val SIZE_S = "S"
private const val SIZE_M = "M"
private const val SIZE_L = "L"
private const val SIZE_XL = "XL"
private const val PACK_NAME = "Pack A: S–XL"
private val SIZE_COUNTS = mapOf(SIZE_XS to 0, SIZE_S to 1, SIZE_M to 2, SIZE_L to 2, SIZE_XL to 1)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class PrepackBatchConcurrentProductBumpTest {

    @MiskTestModule
    private val module = object : AbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            Multibinder.newSetBinder(binder(), UpdateEntityListener::class.java)
                .addBinding()
                .to(FakeConcurrentProductBumpListener::class.java)
        }
    }

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var concurrentProductBumpListener: FakeConcurrentProductBumpListener

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        brand = testScenario.brand
    }

    @Test
    fun `batch prepack create succeeds when the product is bumped out of band while the transaction is open`() {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(WHOLESALE_PRICE_CENTS)
            .addVariations(SIZE_VARIATION_NAME, SIZE_XS, SIZE_S, SIZE_M, SIZE_L, SIZE_XL)
            .setUnitMultiplier(UNIT_MULTIPLIER)
            .build(brand)

        val (_, pack) = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setPackName(PACK_NAME)
            .setSizeVariations(SIZE_COUNTS)
            .buildProtoOnly(brandUser.getBrandToken())

        concurrentProductBumpListener.targetProductOnCurrentThread(product.token!!.toToken())

        val batchFailure = catchThrowable {
            brandUser.createOrUpdatePrepackBatch(
                BatchUpdateProductCollectionsRequest(collectionsToCreateOrUpdate = listOf(pack)),
            )
        }
        concurrentProductBumpListener.awaitBumps()

        val attempts = concurrentProductBumpListener.bumpAttempts.get()
        val commits = concurrentProductBumpListener.bumpCommits.get()
        val backOffs = concurrentProductBumpListener.bumpBackOffs.get()
        assertThat(concurrentProductBumpListener.bumpFailures).isEmpty()
        assertThat(attempts).isPositive()
        assertThat(commits).isEqualTo(0)
        assertThat(backOffs).isEqualTo(attempts)
        assertThat(batchFailure)
            .describedAs("batch failed after %d committed and %d backed-off product bumps", commits, backOffs)
            .isNull()
    }
}
