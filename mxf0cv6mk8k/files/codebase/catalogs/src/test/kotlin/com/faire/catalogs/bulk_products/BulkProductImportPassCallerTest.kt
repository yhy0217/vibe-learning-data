package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.AGENT
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.BRAND
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.ONBOARDING
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.WORKATO
import com.faire.catalogs.bulk_products.service.BulkProductImportPassCaller
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImportPassCallerTest {
    private val robotUserToken = Token.generate<USER>()
    private val otherUserToken = Token.generate<USER>()

    @Test
    fun `validation only import is onboarding`() {
        assertThat(
            BulkProductImportPassCaller.resolve(
                importType = VALIDATION_ONLY,
                userToken = robotUserToken,
                robotUserToken = robotUserToken,
                isEmployee = true,
            ),
        ).isEqualTo(ONBOARDING)
    }

    @Test
    fun `robot user on bulk uploader is workato`() {
        assertThat(
            BulkProductImportPassCaller.resolve(
                importType = BULK_UPLOADER,
                userToken = robotUserToken,
                robotUserToken = robotUserToken,
                isEmployee = true,
            ),
        ).isEqualTo(WORKATO)
    }

    @Test
    fun `employee user is agent`() {
        assertThat(
            BulkProductImportPassCaller.resolve(
                importType = BULK_UPLOADER,
                userToken = otherUserToken,
                robotUserToken = robotUserToken,
                isEmployee = true,
            ),
        ).isEqualTo(AGENT)
    }

    @Test
    fun `brand user is brand`() {
        assertThat(
            BulkProductImportPassCaller.resolve(
                importType = BULK_UPLOADER,
                userToken = otherUserToken,
                robotUserToken = robotUserToken,
                isEmployee = false,
            ),
        ).isEqualTo(BRAND)
    }

    @Test
    fun `missing user token is agent`() {
        assertThat(
            BulkProductImportPassCaller.resolve(
                importType = BULK_UPLOADER,
                userToken = null,
                robotUserToken = robotUserToken,
                isEmployee = null,
            ),
        ).isEqualTo(AGENT)
    }

    @Test
    fun `unknown user token is agent`() {
        assertThat(
            BulkProductImportPassCaller.resolve(
                importType = BULK_UPLOADER,
                userToken = otherUserToken,
                robotUserToken = robotUserToken,
                isEmployee = null,
            ),
        ).isEqualTo(AGENT)
    }
}
