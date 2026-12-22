package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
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
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductMetafieldQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `finds non-deleted metafields across requested products and ignores empty input`() {
        val brand = testSetupHelper.createBrand()
        val firstProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val secondProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val unrequestedProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createProductMetafield(firstProduct.token, name = "Care", value = "Hand wash")
        testSetupHelper.createProductMetafield(firstProduct.token, name = "Deleted", value = "Old", deleted = true)
        testSetupHelper.createProductMetafield(secondProduct.token, name = "Scent", value = "Lavender")
        testSetupHelper.createProductMetafield(unrequestedProduct.token, name = "Style", value = "Modern")

        val emptyResult = transactor.callReplicaReadOnly { session ->
            ProductMetafieldQueries.findByProductTokens(session, listOf())
        }
        assertThat(emptyResult).isEmpty()

        val result = transactor.callReplicaReadOnly { session ->
            ProductMetafieldQueries.findByProductTokens(
                session,
                listOf(firstProduct.token, secondProduct.token, Token.generate<PRODUCT>()),
            ).map { it.productToken to it.name }
        }
        assertThat(result).containsExactlyInAnyOrder(
            firstProduct.token to "Care",
            secondProduct.token to "Scent",
        )
    }
}
