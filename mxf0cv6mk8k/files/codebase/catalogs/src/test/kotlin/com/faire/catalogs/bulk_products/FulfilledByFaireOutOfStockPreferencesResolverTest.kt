package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.FulfilledByFaireOutOfStockPreferencesResolver
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.FulfilledByFaireStatusType
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class FulfilledByFaireOutOfStockPreferencesResolverTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val brandToken = "b_test".toToken<BRAND>()

    private val resolver = FulfilledByFaireOutOfStockPreferencesResolver(
        transactor = transactor,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(BrandQueries)
        every { faireFulfillmentEligibilityChecker.isFbfBrandStatusType(any()) } answers {
            FaireFulfillmentEligibilityChecker.isFbfBrandStatusType(firstArg())
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandQueries)
    }

    @Test
    fun `identifies fulfilled by faire brands`() {
        givenBrandStatus(FulfilledByFaireStatusType.ENROLLED_WITHOUT_BENEFITS_US)

        assertThat(resolver.isFulfilledByFaireBrand(brandToken)).isTrue()
    }

    @Test
    fun `does not identify brands not enrolled in fulfilled by faire`() {
        givenBrandStatus(FulfilledByFaireStatusType.NOT_ENROLLED)

        assertThat(resolver.isFulfilledByFaireBrand(brandToken)).isFalse()
    }

    private fun givenBrandStatus(status: FulfilledByFaireStatusType) {
        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any?>>()) } answers {
            firstArg<KReadOnlySessionCall<Any?>>().invoke(session)
        }
        every { BrandQueries.findByToken(session, brandToken) } returns mockk<DbCatalogBrand> {
            every { fulfilledByFaireStatus } returns status
        }
    }
}
