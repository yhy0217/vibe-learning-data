package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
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

private val selectProductOptionsTableRegex = Regex(
    pattern = "SELECT\\s+.+\\bFROM\\b\\s+product_options\\s+.+WHERE\\s+this_\\.token\\s*=\\s*\\?\\s*",
    options = setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
).toPattern()

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class DbBackendProductOptionQueryValidationTest {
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

    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        val productOption = testScenario.product.options.first()
        productOptionToken = productOption.token!!.toToken()
    }

    @Test
    fun `verify querying read-only product options only performs expected queries`() {
        transactor.callReplicaReadOnly { session ->
            selectQueryInterceptor.resetQueries()

            val dbProductOption = ProductOptionQueries.findByToken(session, productOptionToken)
            assertThat(dbProductOption.token).isEqualTo(productOptionToken)

            assertThat(selectQueryInterceptor.queries).singleElement()
                .asString()
                .containsPattern(selectProductOptionsTableRegex)
        }
    }

    @Test
    fun `verify querying mutable product options only performs expected queries`() {
        transactor.callReplicaReadOnly { session ->
            selectQueryInterceptor.resetQueries()

            val dbProductOption = ProductOptionQueries.findByToken(session, productOptionToken)
            assertThat(dbProductOption.token).isEqualTo(productOptionToken)

            assertThat(selectQueryInterceptor.queries).singleElement()
                .asString()
                .containsPattern(selectProductOptionsTableRegex)
        }
    }
}
