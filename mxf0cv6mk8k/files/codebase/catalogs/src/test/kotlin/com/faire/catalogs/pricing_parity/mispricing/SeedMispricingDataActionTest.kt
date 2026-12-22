package com.faire.catalogs.pricing_parity.mispricing
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.mispricing.endpoint.SeedMispricingDataAction
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingSeedDistribution
import com.faire.catalogs.pricing_parity.mispricing.service.SeedMispricingDataService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.data.product.pricing.MispricingIssue.MispricingIssueStatus
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.data.product.pricing.SeedMispricingDataRequest
import com.faire.proto.data.product.pricing.SeedMispricingDataResponse
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class SeedMispricingDataActionTest {
    private val seedService = mockk<SeedMispricingDataService>()
    private val sessionDataProvider = mockk<SessionDataProvider> { every { get() } returns null }

    @Test
    fun `POST throws not found in production without calling seed service`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()

        env.of(Env.PRODUCTION) {
            assertThatThrownBy {
                action.seedMispricingData(
                    SeedMispricingDataRequest(brandToken = brandToken.id),
                )
            }.isNotFound()
        }

        verify(exactly = 0) { seedService.buildSeedPreview(brandToken, any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `POST returns success response in staging for valid brand`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        val optionTokens = listOf("po_abc", "po_def")
        stubBuildSeedPreview(
            brandToken = brandToken,
            response = SeedMispricingDataResponse(
                recordsCreated = 2,
                productOptionTokens = optionTokens,
            ),
        )

        env.of(Env.STAGING2) {
            val response = action.seedMispricingData(
                SeedMispricingDataRequest(brandToken = brandToken.id),
            )
            assertThat(response).isEqualTo(
                SeedMispricingDataResponse(
                    recordsCreated = 2,
                    productOptionTokens = optionTokens,
                ),
            )
        }
    }

    @Test
    fun `POST logs a deprecation warning with the caller and brand tokens`() {
        Logger.setInstances(
            env = null,
            clock = Clock(),
            gson = null,
            externalLoggerFactories = setOf(TestWarningAppender.getFactory()),
            logMetadataEnhancer = null,
        )
        TestWarningAppender.reset()
        val env = FakeEnv()
        val callerUserToken = Token.generate<USER>()
        val sessionData = mockk<SessionData> { every { userToken } returns callerUserToken }
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = mockk { every { get() } returns sessionData },
            slowLogger = SlowLogger(Logger.getLogger(ProductArea.PRICING_PARITY)),
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(SeedMispricingDataRequest(brandToken = brandToken.id))
        }

        val entries = TestWarningAppender.takeEntries()
        assertThat(entries.map { it.message }).containsExactly("seed_mispricing_data_deprecated")
        assertThat(entries.single().metadata)
            .containsEntry("custom_log_details.callerUserToken", callerUserToken.id)
            .containsEntry("custom_log_details.brandToken", brandToken.id)
    }

    @Test
    fun `POST throws not found for unknown brand token`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val unknownBrandToken = "b_unknown".toToken<BRAND>()
        stubBuildSeedPreviewThrows(brandToken = unknownBrandToken, throwable = notFound())

        env.of(Env.STAGING2) {
            assertThatThrownBy {
                action.seedMispricingData(
                    SeedMispricingDataRequest(brandToken = unknownBrandToken.id),
                )
            }.isNotFound()
        }
    }

    @Test
    fun `POST returns empty product_option_tokens when brand has no eligible options`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            val response = action.seedMispricingData(
                SeedMispricingDataRequest(brandToken = brandToken.id),
            )
            assertThat(response).isEqualTo(
                SeedMispricingDataResponse(
                    recordsCreated = 0,
                    productOptionTokens = listOf(),
                ),
            )
        }
    }

    @Test
    fun `POST throws bad request when brand_token is missing`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )

        env.of(Env.STAGING2) {
            assertThatThrownBy {
                action.seedMispricingData(SeedMispricingDataRequest())
            }.isBadRequest()
        }
    }

    @Test
    fun `POST defaults to PENDING when seed_status is unset`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(SeedMispricingDataRequest(brandToken = brandToken.id))
        }

        verifyBuildSeedPreview(brandToken = brandToken)
    }

    @Test
    fun `POST forwards PENDING when seed_status is PENDING`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    seedStatus = MispricingIssueStatus.PENDING,
                ),
            )
        }

        verifyBuildSeedPreview(brandToken = brandToken)
    }

    @Test
    fun `POST forwards REVIEW_REQUIRED when seed_status is REVIEW_REQUIRED`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    seedStatus = MispricingIssueStatus.REVIEW_REQUIRED,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )
    }

    @Test
    fun `POST treats MISPRICING_ISSUE_STATUS_UNKNOWN as PENDING`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    seedStatus = MispricingIssueStatus.MISPRICING_ISSUE_STATUS_UNKNOWN,
                ),
            )
        }

        verifyBuildSeedPreview(brandToken = brandToken)
    }

    @Test
    fun `POST forwards RESOLVED when seed_status is RESOLVED`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    seedStatus = MispricingIssueStatus.RESOLVED,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
        )
    }

    @Test
    fun `POST forwards REJECTED when seed_status is REJECTED`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    seedStatus = MispricingIssueStatus.REJECTED,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
        )
    }

    @Test
    fun `POST forwards APPEALED when seed_status is APPEALED`() {
        assertSeedStatusForwarded(
            protoStatus = MispricingIssueStatus.APPEALED,
            dbStatus = ProductUniverseProductOptionPriceStatus.APPEALED,
        )
    }

    @Test
    fun `POST forwards INVALID when seed_status is INVALID`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            status = ProductUniverseProductOptionPriceStatus.INVALID,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    seedStatus = MispricingIssueStatus.INVALID,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            status = ProductUniverseProductOptionPriceStatus.INVALID,
        )
    }

    @Test
    fun `POST forwards count and egregiousCount when provided`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            count = 7,
            egregiousCount = 3,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    count = 7,
                    egregiousCount = 3,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            count = 7,
            egregiousCount = 3,
        )
    }

    @Test
    fun `POST forwards readyForActionsAt when provided`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAtMillis = 1_720_000_000_000L
        stubBuildSeedPreview(
            brandToken = brandToken,
            readyForActionsAt = readyForActionsAtMillis.toDateTime(),
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    readyForActionsAt = readyForActionsAtMillis,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            readyForActionsAt = readyForActionsAtMillis.toDateTime(),
        )
    }

    @Test
    fun `POST defaults to OVERPRICED when issueType is unset`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(SeedMispricingDataRequest(brandToken = brandToken.id))
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            skipOptionsWithExistingIssues = true,
        )
    }

    @Test
    fun `POST defaults to skipping options with existing issues`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(SeedMispricingDataRequest(brandToken = brandToken.id))
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            skipOptionsWithExistingIssues = true,
        )
    }

    @Test
    fun `POST treats ISSUE_TYPE_UNKNOWN as OVERPRICED`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    issueType = IssueType.ISSUE_TYPE_UNKNOWN,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        )
    }

    @Test
    fun `POST forwards UNDERPRICED when issueType is UNDERPRICED`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    issueType = IssueType.UNDERPRICED,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )
    }

    @Test
    fun `POST forwards skip options with existing issues when explicitly enabled`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            skipOptionsWithExistingIssues = true,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    skipOptionsWithExistingIssues = true,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            skipOptionsWithExistingIssues = true,
        )
    }

    @Test
    fun `POST forwards skip false when explicitly disabled`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            skipOptionsWithExistingIssues = false,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    skipOptionsWithExistingIssues = false,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            skipOptionsWithExistingIssues = false,
        )
    }

    @Test
    fun `POST forwards existing issue status criteria when skip is enabled`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            skipOptionsWithExistingIssues = true,
            existingIssueStatusCriteria = setOf(
                ProductUniverseProductOptionPriceStatus.PENDING,
                ProductUniverseProductOptionPriceStatus.RESOLVED,
            ),
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    skipOptionsWithExistingIssues = true,
                    existingIssueStatusCriteria = listOf(
                        MispricingIssueStatus.PENDING,
                        MispricingIssueStatus.RESOLVED,
                    ),
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            skipOptionsWithExistingIssues = true,
            existingIssueStatusCriteria = setOf(
                ProductUniverseProductOptionPriceStatus.PENDING,
                ProductUniverseProductOptionPriceStatus.RESOLVED,
            ),
        )
    }

    @Test
    fun `POST defaults to BRAND_WEBSITE when source is unset`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(SeedMispricingDataRequest(brandToken = brandToken.id))
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        )
    }

    @Test
    fun `POST forwards AMAZON when source is AMAZON`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    source = MispricingIssueSource.AMAZON,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )
    }

    @Test
    fun `POST forwards SHOPIFY_INTEGRATION when source is SHOPIFY_INTEGRATION`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(
            brandToken = brandToken,
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
        )

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    source = MispricingIssueSource.SHOPIFY_INTEGRATION,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
        )
    }

    @Test
    fun `POST treats MISPRICING_ISSUE_SOURCE_UNKNOWN as BRAND_WEBSITE`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken)

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    source = MispricingIssueSource.MISPRICING_ISSUE_SOURCE_UNKNOWN,
                ),
            )
        }

        verifyBuildSeedPreview(
            brandToken = brandToken,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        )
    }

    @Test
    fun `POST rejects unknown existing issue status criteria`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()

        env.of(Env.STAGING2) {
            assertThatThrownBy {
                action.seedMispricingData(
                    SeedMispricingDataRequest(
                        brandToken = brandToken.id,
                        skipOptionsWithExistingIssues = true,
                        existingIssueStatusCriteria = listOf(
                            MispricingIssueStatus.MISPRICING_ISSUE_STATUS_UNKNOWN,
                        ),
                    ),
                )
            }.isBadRequest()
        }

        verify(exactly = 0) { seedService.buildSeedPreview(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `POST throws bad request when count is not positive`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()

        env.of(Env.STAGING2) {
            assertThatThrownBy {
                action.seedMispricingData(
                    SeedMispricingDataRequest(
                        brandToken = brandToken.id,
                        count = 0,
                    ),
                )
            }.isBadRequest()
        }

        verify(exactly = 0) { seedService.buildSeedPreview(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `POST throws bad request when egregiousCount is negative`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()

        env.of(Env.STAGING2) {
            assertThatThrownBy {
                action.seedMispricingData(
                    SeedMispricingDataRequest(
                        brandToken = brandToken.id,
                        egregiousCount = -1,
                    ),
                )
            }.isBadRequest()
        }

        verify(exactly = 0) { seedService.buildSeedPreview(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `POST throws bad request when egregiousCount exceeds count`() {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()

        env.of(Env.STAGING2) {
            assertThatThrownBy {
                action.seedMispricingData(
                    SeedMispricingDataRequest(
                        brandToken = brandToken.id,
                        count = 2,
                        egregiousCount = 3,
                    ),
                )
            }.isBadRequest()
        }

        verify(exactly = 0) { seedService.buildSeedPreview(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    private fun assertSeedStatusForwarded(
        protoStatus: MispricingIssueStatus,
        dbStatus: ProductUniverseProductOptionPriceStatus,
    ) {
        val env = FakeEnv()
        val action = SeedMispricingDataAction(
            env = env,
            seedMispricingDataService = seedService,
            sessionDataProvider = sessionDataProvider,
        )
        val brandToken = Token.generate<BRAND>()
        stubBuildSeedPreview(brandToken = brandToken, status = dbStatus)

        env.of(Env.STAGING2) {
            action.seedMispricingData(
                SeedMispricingDataRequest(
                    brandToken = brandToken.id,
                    seedStatus = protoStatus,
                ),
            )
        }

        verifyBuildSeedPreview(brandToken = brandToken, status = dbStatus)
    }

    private fun stubBuildSeedPreview(
        brandToken: Token<BRAND>,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        count: Int = MispricingSeedDistribution.MAX_OPTIONS,
        egregiousCount: Int = 0,
        readyForActionsAt: DateTime? = null,
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        skipOptionsWithExistingIssues: Boolean = true,
        existingIssueStatusCriteria: Set<ProductUniverseProductOptionPriceStatus> = setOf(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        response: SeedMispricingDataResponse = SeedMispricingDataResponse(
            recordsCreated = 0,
            productOptionTokens = listOf(),
        ),
    ) {
        every {
            seedService.buildSeedPreview(
                brandToken = brandToken,
                status = status,
                count = count,
                egregiousCount = egregiousCount,
                readyForActionsAt = readyForActionsAt,
                issueType = issueType,
                skipOptionsWithExistingIssues = skipOptionsWithExistingIssues,
                existingIssueStatusCriteria = existingIssueStatusCriteria,
                source = source,
            )
        } returns response
    }

    private fun stubBuildSeedPreviewThrows(
        brandToken: Token<BRAND>,
        throwable: Throwable,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        count: Int = MispricingSeedDistribution.MAX_OPTIONS,
        egregiousCount: Int = 0,
        readyForActionsAt: DateTime? = null,
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        skipOptionsWithExistingIssues: Boolean = true,
        existingIssueStatusCriteria: Set<ProductUniverseProductOptionPriceStatus> = setOf(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ) {
        every {
            seedService.buildSeedPreview(
                brandToken = brandToken,
                status = status,
                count = count,
                egregiousCount = egregiousCount,
                readyForActionsAt = readyForActionsAt,
                issueType = issueType,
                skipOptionsWithExistingIssues = skipOptionsWithExistingIssues,
                existingIssueStatusCriteria = existingIssueStatusCriteria,
                source = source,
            )
        } throws throwable
    }

    private fun verifyBuildSeedPreview(
        brandToken: Token<BRAND>,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        count: Int = MispricingSeedDistribution.MAX_OPTIONS,
        egregiousCount: Int = 0,
        readyForActionsAt: DateTime? = null,
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        skipOptionsWithExistingIssues: Boolean = true,
        existingIssueStatusCriteria: Set<ProductUniverseProductOptionPriceStatus> = setOf(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ) {
        verify(exactly = 1) {
            seedService.buildSeedPreview(
                brandToken = brandToken,
                status = status,
                count = count,
                egregiousCount = egregiousCount,
                readyForActionsAt = readyForActionsAt,
                issueType = issueType,
                skipOptionsWithExistingIssues = skipOptionsWithExistingIssues,
                existingIssueStatusCriteria = existingIssueStatusCriteria,
                source = source,
            )
        }
    }
}
