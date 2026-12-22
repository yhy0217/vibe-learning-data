package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.RealBulkProductsServiceSourceChecker.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.bulk_products.settings.BulkProductsMigratingSetting.BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBulkProductsServiceSourceCheckerTest {

    private val settings: Settings = mockk()
    private val settingsMutator: SettingsMutator = mockk(relaxed = true)

    @Test
    fun `isSourceForBrand returns true when in catalogs service and feature is enabled`() {
        val checker = checkerFor(serviceName = CATALOGS_APP_NAME)
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304) } returns true

        assertThat(checker.isSourceForBrand(brandToken)).isTrue()
    }

    @Test
    fun `isSourceForBrand returns false when in catalogs service and feature is disabled`() {
        val checker = checkerFor(serviceName = CATALOGS_APP_NAME)
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304) } returns false

        assertThat(checker.isSourceForBrand(brandToken)).isFalse()
    }

    @Test
    fun `isSourceForBrand returns false when in backend and feature is enabled`() {
        val checker = checkerFor(serviceName = "backend")
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304) } returns true

        assertThat(checker.isSourceForBrand(brandToken)).isFalse()
    }

    @Test
    fun `isSourceForBrand returns true when in backend and feature is disabled`() {
        val checker = checkerFor(serviceName = "backend")
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304) } returns false

        assertThat(checker.isSourceForBrand(brandToken)).isTrue()
    }

    @Test
    fun `requireSourceOfTruthForBrand throws when not source of truth`() {
        val checker = checkerFor(serviceName = "backend")
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304) } returns true

        assertThatThrownBy { checker.requireSourceOfTruthForBrand(brandToken) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `requireSourceOfTruthForBrand does not throw when is source of truth`() {
        val checker = checkerFor(serviceName = CATALOGS_APP_NAME)
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304) } returns true

        checker.requireSourceOfTruthForBrand(brandToken)
    }

    @Test
    fun `overrideSourceOfTruthForBrandToCatalogs does not throw`() {
        val checker = checkerFor(serviceName = CATALOGS_APP_NAME)
        val brandToken = Token.generate<BRAND>()

        checker.overrideSourceOfTruthForBrandToCatalogs(brandToken)
    }

    private fun checkerFor(serviceName: String): RealBulkProductsServiceSourceChecker {
        val sn = mockk<ServiceName>()
        every { sn.serviceName } returns serviceName
        return RealBulkProductsServiceSourceChecker(sn, settings, settingsMutator)
    }
}
