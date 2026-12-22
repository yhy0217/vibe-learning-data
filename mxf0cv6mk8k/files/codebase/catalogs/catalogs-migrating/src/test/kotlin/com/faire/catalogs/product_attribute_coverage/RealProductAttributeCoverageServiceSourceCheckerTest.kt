package com.faire.catalogs.product_attribute_coverage

import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageMigratingSetting.PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202
import com.faire.catalogs.product_attribute_coverage.RealProductAttributeCoverageServiceSourceChecker.Companion.CATALOGS_APP_NAME
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_PLUS)
internal class RealProductAttributeCoverageServiceSourceCheckerTest {
    private val settings: Settings = mockk()

    @Test
    fun `is source when in catalogs service and setting is enabled`() {
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202) } returns true

        assertThat(checkerFor(CATALOGS_APP_NAME).getAndAssignIsSourceForToken(brandToken)).isTrue()
    }

    @Test
    fun `is not source when in catalogs service and setting is disabled`() {
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202) } returns false

        assertThat(checkerFor(CATALOGS_APP_NAME).getAndAssignIsSourceForToken(brandToken)).isFalse()
    }

    @Test
    fun `is not source when in backend and setting is enabled`() {
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202) } returns true

        assertThat(checkerFor("backend").getAndAssignIsSourceForToken(brandToken)).isFalse()
    }

    @Test
    fun `is source when in backend and setting is disabled`() {
        val brandToken = Token.generate<BRAND>()
        every { settings.get(brandToken, PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202) } returns false

        assertThat(checkerFor("backend").getAndAssignIsSourceForToken(brandToken)).isTrue()
    }

    private fun checkerFor(serviceName: String): RealProductAttributeCoverageServiceSourceChecker {
        val serviceNameMock = mockk<ServiceName>()
        every { serviceNameMock.serviceName } returns serviceName
        return RealProductAttributeCoverageServiceSourceChecker(serviceNameMock, settings)
    }
}
