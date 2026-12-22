package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductPrepackSettings
import com.faire.catalogs.products.updateProductPrepackSettings
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PREPACKS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductPrepackSettingsEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var sourceProductToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token!!.toToken()
        sourceProductToken = Token.generate()
        serviceEventFixture.createProduct(brandToken, productToken = sourceProductToken)
    }

    @Test
    fun `replicates product prepack settings`() {
        serviceEventFixture.createProductPrepackSettings(
            productToken = sourceProductToken,
            enableOpenSizingForUnpublishedPrePacks = true,
        )

        transactor.callReplicaReadOnly { session ->
            val dbSettings = BackendProductPrepackSettingsQueries.findByProductToken(session, sourceProductToken)!!

            with(dbSettings) {
                assertThat(productToken).isEqualTo(sourceProductToken)
                assertThat(enableOpenSizingForUnpublishedPrePacks).isTrue()
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }

    @Test
    fun `updates product prepack settings`() {
        serviceEventFixture.createProductPrepackSettings(
            productToken = sourceProductToken,
            enableOpenSizingForUnpublishedPrePacks = true,
        )

        transactor.callReplicaReadOnly { session ->
            val dbSettings = BackendProductPrepackSettingsQueries.findByProductToken(session, sourceProductToken)!!
            assertThat(dbSettings.enableOpenSizingForUnpublishedPrePacks).isTrue()
        }

        serviceEventFixture.updateProductPrepackSettings(productToken = sourceProductToken) { event ->
            event.copy(enableOpenSizingForUnpublishedPrePacks = false)
        }

        transactor.callReplicaReadOnly { session ->
            val dbSettings = BackendProductPrepackSettingsQueries.findByProductToken(session, sourceProductToken)!!
            assertThat(dbSettings.enableOpenSizingForUnpublishedPrePacks).isFalse()
            assertThat(dbSettings.sourceVersion).isEqualTo(2L)
        }
    }
}
