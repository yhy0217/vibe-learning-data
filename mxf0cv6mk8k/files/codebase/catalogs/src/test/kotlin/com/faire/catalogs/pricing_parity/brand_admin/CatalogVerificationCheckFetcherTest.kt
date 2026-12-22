package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.catalog_verification.client.FakeInternalCatalogVerificationCheckServiceApi
import com.faire.catalogs.pricing_parity.brand_admin.service.CatalogVerificationCheckFetcher
import com.faire.common.Token
import com.faire.common.TokenType.CATALOG_VERIFICATION_CHECK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.catalog_verification.CatalogVerificationCheckReviewStatus
import com.faire.proto.catalog_verification.GetInternalCatalogVerificationCheckResponse
import com.faire.proto.catalog_verification.InternalCatalogVerificationCheckItem
import com.faire.proto.catalog_verification.NoCatalogReason
import com.faire.proto.catalog_verification.NoCatalogReasonIssue
import com.faire.proto.catalog_verification.NoCatalogValidationReason
import com.faire.proto.catalog_verification_common.CatalogVerificationCheckItemIssue
import com.faire.proto.pricing_parity.admin.CatalogCheck
import com.faire.proto.pricing_parity.admin.CatalogCheckItem
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException

@TagProductArea(ProductArea.PRICING_PARITY)
internal class CatalogVerificationCheckFetcherTest {
    private lateinit var fakeApi: FakeInternalCatalogVerificationCheckServiceApi
    private lateinit var fetcher: CatalogVerificationCheckFetcher

    @BeforeEach
    fun setUp() {
        fakeApi = FakeInternalCatalogVerificationCheckServiceApi()
        fetcher = CatalogVerificationCheckFetcher(fakeApi)
    }

    @Test
    fun `maps check status, timestamps, items, and no-catalog fields`() {
        val token = Token.generate<CATALOG_VERIFICATION_CHECK>()
        fakeApi.setCheck(
            token = token.id,
            response = GetInternalCatalogVerificationCheckResponse(
                status = CatalogVerificationCheckReviewStatus.REVIEW_FAILED,
                submittedAt = 1_700_000_000_000L,
                decisionMadeAt = 1_700_100_000_000L,
                deadlineAt = 1_700_500_000_000L,
                items = listOf(
                    InternalCatalogVerificationCheckItem(
                        label = "https://wholesale.example.com",
                        type = InternalCatalogVerificationCheckItem.Type.SITE,
                        issue = CatalogVerificationCheckItemIssue.INVALID_LOGIN_CREDENTIALS,
                        adminComment = "Could not sign in",
                    ),
                    InternalCatalogVerificationCheckItem(
                        label = "pricelist.pdf",
                        type = InternalCatalogVerificationCheckItem.Type.DOCUMENT,
                        issue = CatalogVerificationCheckItemIssue.INCOMPLETE_INFORMATION,
                        adminComment = "Missing prices",
                    ),
                ),
                noCatalogReason = NoCatalogReason.ONLY_SELL_ON_FAIRE,
                noCatalogReasonIssue = NoCatalogReasonIssue.WHOLESALE_SITE_FOUND,
                noCatalogValidationReason = NoCatalogValidationReason.ONLY_ON_FAIRE_CONFIDENCE_LOW,
            ),
        )

        val result = fetcher.fetchOrNull(token)

        assertThat(result).isEqualTo(
            CatalogCheck(
                status = CatalogVerificationCheckReviewStatus.REVIEW_FAILED,
                submittedAt = 1_700_000_000_000L,
                decisionMadeAt = 1_700_100_000_000L,
                deadlineAt = 1_700_500_000_000L,
                items = listOf(
                    CatalogCheckItem(
                        label = "https://wholesale.example.com",
                        type = CatalogCheckItem.Type.SITE,
                        issue = CatalogVerificationCheckItemIssue.INVALID_LOGIN_CREDENTIALS,
                        adminComment = "Could not sign in",
                    ),
                    CatalogCheckItem(
                        label = "pricelist.pdf",
                        type = CatalogCheckItem.Type.DOCUMENT,
                        issue = CatalogVerificationCheckItemIssue.INCOMPLETE_INFORMATION,
                        adminComment = "Missing prices",
                    ),
                ),
                noCatalogReason = NoCatalogReason.ONLY_SELL_ON_FAIRE,
                noCatalogReasonIssue = NoCatalogReasonIssue.WHOLESALE_SITE_FOUND,
                noCatalogValidationReason = NoCatalogValidationReason.ONLY_ON_FAIRE_CONFIDENCE_LOW,
            ),
        )
    }

    @Test
    fun `returns null when monolith returns non-2xx status`() {
        val token = Token.generate<CATALOG_VERIFICATION_CHECK>()

        val result = fetcher.fetchOrNull(token)

        assertThat(result).isNull()
        assertThat(fakeApi.invocations).containsExactly(token.id)
    }

    @Test
    fun `returns null when monolith call throws an exception`() {
        val token = Token.generate<CATALOG_VERIFICATION_CHECK>()
        fakeApi.setFailure(token.id) { IOException("Connection reset") }

        val result = fetcher.fetchOrNull(token)

        assertThat(result).isNull()
        assertThat(fakeApi.invocations).containsExactly(token.id)
    }
}
