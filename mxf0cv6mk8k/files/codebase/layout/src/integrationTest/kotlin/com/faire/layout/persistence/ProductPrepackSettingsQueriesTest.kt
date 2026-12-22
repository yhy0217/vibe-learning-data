package com.faire.layout.persistence

import com.faire.catalogs.products.createProductPrepackSettings
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class ProductPrepackSettingsQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `findByProductTokens returns the settings of every requested product in one read`() {
        val productToken = createProduct()
        val otherProductToken = createProduct()
        serviceEventFixture.createProductPrepackSettings(productToken, enableOpenSizingForUnpublishedPrePacks = true)
        serviceEventFixture.createProductPrepackSettings(
            otherProductToken,
            enableOpenSizingForUnpublishedPrePacks = false,
        )

        transactor.callReplicaReadOnly { session ->
            val settingsByProductToken = ProductPrepackSettingsQueries.findByProductTokens(
                session,
                listOf(productToken, otherProductToken),
            )

            assertThat(settingsByProductToken).containsOnlyKeys(productToken, otherProductToken)
            assertThat(settingsByProductToken.getValue(productToken).enableOpenSizingForUnpublishedPrePacks).isTrue()
            assertThat(settingsByProductToken.getValue(otherProductToken).enableOpenSizingForUnpublishedPrePacks)
                .isFalse()
        }
    }

    @Test
    fun `findByProductTokens omits products that are not requested or have no settings`() {
        val productToken = createProduct()
        val unrequestedProductToken = createProduct()
        val productWithoutSettingsToken = createProduct()
        serviceEventFixture.createProductPrepackSettings(productToken, enableOpenSizingForUnpublishedPrePacks = true)
        serviceEventFixture.createProductPrepackSettings(
            unrequestedProductToken,
            enableOpenSizingForUnpublishedPrePacks = true,
        )

        transactor.callReplicaReadOnly { session ->
            val settingsByProductToken = ProductPrepackSettingsQueries.findByProductTokens(
                session,
                listOf(productToken, productWithoutSettingsToken),
            )

            assertThat(settingsByProductToken).containsOnlyKeys(productToken)
        }
    }

    @Test
    fun `findByProductTokens returns an empty map when no product tokens are requested`() {
        transactor.callReplicaReadOnly { session ->
            assertThat(ProductPrepackSettingsQueries.findByProductTokens(session, listOf())).isEmpty()
        }
    }

    private fun createProduct(): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand()
        return testSetupHelper.createProductForBrand(brandToken = brand.token).token
    }
}
