package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.brand_page.BrandStyleColorResolver
import com.faire.layout.persistence.DbBrandStyleTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandStyleEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandStyleColorResolver: BrandStyleColorResolver

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `syncing a brand style makes the brand's own colour resolvable from layout`() {
        testSetupHelper.setBrandStyle(
            brandToken = brandToken,
            primaryColorHexCode = "#7D3E1E",
            secondaryColorHexCode = "#255BBF",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandStyle = session.createYawnCriteria(DbBrandStyleTable) { row ->
                addEq(row.token, brandToken)
            }.uniqueResult()!!

            with(dbBrandStyle) {
                assertThat(token).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(primaryColorHexCode).isEqualTo("#7D3E1E")
                assertThat(secondaryColorHexCode).isEqualTo("#255BBF")
            }
        }

        assertThat(brandStyleColorResolver.getBrandColorOrNull(brandToken)).isEqualTo("#7D3E1E")
    }

    @Test
    fun `re-inferring a colour replaces it, so layout does not keep serving the old one`() {
        testSetupHelper.setBrandStyle(brandToken = brandToken, primaryColorHexCode = "#7D3E1E")
        testSetupHelper.setBrandStyle(brandToken = brandToken, primaryColorHexCode = "#1E7D3E")

        transactor.callPrimaryReadOnly { session ->
            val dbBrandStyle = session.createYawnCriteria(DbBrandStyleTable) { row ->
                addEq(row.token, brandToken)
            }.uniqueResult()!!

            assertThat(dbBrandStyle.sourceVersion).isEqualTo(2)
        }

        assertThat(brandStyleColorResolver.getBrandColorOrNull(brandToken)).isEqualTo("#1E7D3E")
    }

    @Test
    fun `falls back to the secondary colour when the brand has no primary one`() {
        testSetupHelper.setBrandStyle(brandToken = brandToken, secondaryColorHexCode = "#255BBF")

        assertThat(brandStyleColorResolver.getBrandColorOrNull(brandToken)).isEqualTo("#255BBF")
    }

    @Test
    fun `resolves no colour once the brand drops the one it had`() {
        testSetupHelper.setBrandStyle(brandToken = brandToken, primaryColorHexCode = "#7D3E1E")
        testSetupHelper.setBrandStyle(brandToken = brandToken)

        assertThat(brandStyleColorResolver.getBrandColorOrNull(brandToken)).isNull()
    }

    @Test
    fun `resolves no colour for a brand the replica has never seen`() {
        assertThat(brandStyleColorResolver.getBrandColorOrNull(brandToken)).isNull()
    }
}
