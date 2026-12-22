package com.faire.product_based_collections

import com.faire.brand.BrandDbSeeder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductComponentTestFixture
import com.faire.proto.data.DisplayProductMetadata
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class DisplayProductIdProductCreationJobHandlerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(DbDisplayProduct::class)
        .addModules(BackendDbInfraTestModule)
        .withClassUnderTest(DisplayProductIdProductCreationJobHandler::class)
        .build()

    @Inject
    private lateinit var handler: DisplayProductIdProductCreationJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var displayProductFactory: DbDisplayProduct.Factory

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setup() {
        brandToken = brandDbSeeder.seed()
    }

    @Test
    fun `returns done and sets product_id when product is replicated`() {
        val productToken = Token.generate<PRODUCT>()

        // Display product created before the product is replicated: product_id is NULL
        val displayProductId = transactor.callPrimary { session ->
            displayProductFactory.createDisplayProduct(
                session = session,
                type = DisplayProductMetadata.Type.SELF_STANDING,
                material = null,
                freeDisplayProductToken = productToken,
                localeKey = LocaleKey.ENGLISH,
            ).id
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(session.load<DbDisplayProduct>(displayProductId).product).isNull()
        }

        // Product is replicated
        transactor.callPrimary { session ->
            ProductComponentTestFixture.create(session = session, brandToken = brandToken, token = productToken)
        }

        val result = handler.handle(DisplayProductIdProductCreationJob(listOf(productToken)))

        assertThat(result).isEqualTo(JobRun.done())
        transactor.callPrimaryReadOnly { session ->
            assertThat(session.load<DbDisplayProduct>(displayProductId).product?.token).isEqualTo(productToken)
        }
    }

    @Test
    fun `returns tryLater when product is not yet replicated`() {
        val nonReplicatedToken = Token.generate<PRODUCT>()

        val result = handler.handle(DisplayProductIdProductCreationJob(listOf(nonReplicatedToken)))

        assertThat(result.state).isEqualTo(RunState.NOT_READY)
        assertThat(result.message).contains("Missing 1 products for backfill, expected 1.")
    }
}
