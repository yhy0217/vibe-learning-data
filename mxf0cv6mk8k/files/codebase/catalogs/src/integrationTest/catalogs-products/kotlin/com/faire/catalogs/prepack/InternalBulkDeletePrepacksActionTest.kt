package com.faire.catalogs.prepack

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalBulkDeletePrepacksRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsPrepackTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.proto.data.ProductCollection
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class InternalBulkDeletePrepacksActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsPrepackTestScenario.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUser: BrandUserTester
    private lateinit var collection: ProductCollection

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        collection = testScenario.prepackCollection
    }

    @Test
    fun `can delete prepack`() {
        val request = InternalBulkDeletePrepacksRequest(prepackTokens = listOf(collection.token!!))
        catalogsRPCServiceClient.InternalBulkDeletePrepacks().executeBlocking(request)
        assertPrepacksDeleted(setOf(collection.token!!.toToken()))
    }

    @Test
    fun `can delete multiple prepack`() {
        val (_, prepack2) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
            }
            .setPackName("Tasseled cardigan Pack B")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)

        val request = InternalBulkDeletePrepacksRequest(
            prepackTokens = listOf(
                collection.token!!,
                prepack2.token!!,
            ),
        )
        catalogsRPCServiceClient.InternalBulkDeletePrepacks().executeBlocking(request)
        assertPrepacksDeleted(setOf(collection.token!!.toToken(), prepack2.token!!.toToken()))
    }

    private fun assertPrepacksDeleted(tokens: Set<Token<PREPACK>>) {
        transactor.callPrimaryReadOnly { session ->
            val prepacks = ProductCollectionQueries.findAllByTokens(session, tokens)
            assertThat(prepacks).extracting<ProductCollection.State> { it.state }
                .containsOnly(ProductCollection.State.DELETED)
        }
    }
}
