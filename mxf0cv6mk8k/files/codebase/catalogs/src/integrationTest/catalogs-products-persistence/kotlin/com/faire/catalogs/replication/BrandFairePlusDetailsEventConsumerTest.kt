package com.faire.catalogs.replication

import com.faire.brand.createBrandFairePlusDetails
import com.faire.brand.updateBrandFairePlusDetails
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandFairePlusDetails
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandFairePlusDetailsTable
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FairePlusCoiStatus
import com.faire.proto.data.FairePlusTosStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_PLUS)
internal class BrandFairePlusDetailsEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `brand Faire+ details are replicated and updated by a later version`() {
        val brandToken: Token<BRAND> = tokenGenerator.generateToken(TokenType.BRAND)
        val created = serviceEventFixture.createBrandFairePlusDetails(
            brandToken = brandToken,
            isMarkedFairePlusInSalesforce = false,
            tosStatus = FairePlusTosStatus.TOS_NOT_ACCEPTED,
            coiStatus = FairePlusCoiStatus.COI_NOT_UPLOADED,
        )

        transactor.callPrimaryReadOnly { session ->
            with(findDetails(session, brandToken)!!) {
                assertThat(isMarkedFairePlusInSalesforce).isFalse()
                assertThat(tosStatus).isEqualTo(FairePlusTosStatus.TOS_NOT_ACCEPTED)
                assertThat(coiStatus).isEqualTo(FairePlusCoiStatus.COI_NOT_UPLOADED)
                assertThat(sourceVersion).isEqualTo(created.version)
            }
        }

        val updated = serviceEventFixture.updateBrandFairePlusDetails(brandToken) { event ->
            event.copy(
                isMarkedFairePlusInSalesforce = true,
                tosStatus = FairePlusTosStatus.TOS_ACCEPTED,
                coiStatus = FairePlusCoiStatus.COI_APPROVED,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            with(findDetails(session, brandToken)!!) {
                assertThat(isMarkedFairePlusInSalesforce).isTrue()
                assertThat(tosStatus).isEqualTo(FairePlusTosStatus.TOS_ACCEPTED)
                assertThat(coiStatus).isEqualTo(FairePlusCoiStatus.COI_APPROVED)
                assertThat(sourceVersion).isEqualTo(updated.version)
            }
        }
    }

    private fun findDetails(session: ReadSession, brandToken: Token<BRAND>): DbCatalogBrandFairePlusDetails? {
        return session.createYawnCriteria(DbCatalogBrandFairePlusDetailsTable) { details ->
            addEq(details.brandToken, brandToken)
        }.uniqueResult()
    }
}
