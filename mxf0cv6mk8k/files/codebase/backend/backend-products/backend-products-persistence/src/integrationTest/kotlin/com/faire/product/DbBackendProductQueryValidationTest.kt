package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.RegexQueryInterceptor
import com.faire.persistence.Transactor
import com.faire.product.test_rule.ProductQueryValidationIntegrationTestModule
import com.faire.scenario.TestScenarioRunner
import com.faire.test_scenario.BrandWithProductTestScenario
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val selectProductsTableRegex = Regex(
    pattern = "SELECT\\s+.+\\bFROM\\b\\s+products\\s+.+WHERE\\s+this_\\.token\\s*=\\s*\\?\\s*",
    options = setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
).toPattern()

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class DbBackendProductQueryValidationTest {
    @MiskTestModule
    private val module = ProductQueryValidationIntegrationTestModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    @field:Named("selectComponent")
    private lateinit var selectQueryInterceptor: RegexQueryInterceptor

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        productToken = testScenario.product.token!!.toToken()
    }

    @Test
    fun `verify querying read-only products only performs expected queries`() {
        transactor.callReplicaReadOnly { session ->
            selectQueryInterceptor.resetQueries()

            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.token).isEqualTo(productToken)

            assertThat(selectQueryInterceptor.queries).singleElement()
                .asString()
                .containsPattern(selectProductsTableRegex)
        }
    }

    @Test
    fun `verify querying mutable products only performs expected queries`() {
        transactor.callReplicaReadOnly { session ->
            selectQueryInterceptor.resetQueries()

            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.token).isEqualTo(productToken)

            assertThat(selectQueryInterceptor.queries).singleElement()
                .asString()
                .containsPattern(selectProductsTableRegex)
        }
    }
}
