package com.faire.catalogs.products.fulfillment

import com.faire.brand.createBrand
import com.faire.brand.updateBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.persistence.fulfillment.jobs.ResetFbfOffboardedBrandOptionsJob
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.FulfilledByFaireStatusType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object CatalogBrandEventConsumerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class CatalogBrandEventConsumerTest {
    @MiskTestModule
    private val module = CatalogBrandEventConsumerTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `brand offboarding publishes reset options job`() {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED)
        }

        val jobs = jobPublisher.publishedJobs<ResetFbfOffboardedBrandOptionsJob>()
        assertThat(jobs).singleElement().satisfies({ job ->
            assertThat(job.brandToken).isEqualTo(brand.token)
        })
    }

    @Test
    fun `pre-enrolled brand dropping off publishes reset options job`() {
        val brand = serviceEventFixture.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.PRE_ENROLLED)

        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED)
        }

        val jobs = jobPublisher.publishedJobs<ResetFbfOffboardedBrandOptionsJob>()
        assertThat(jobs).singleElement().satisfies({ job ->
            assertThat(job.brandToken).isEqualTo(brand.token)
        })
    }

    @Test
    fun `pre-enrolled brand update without a status change does not publish reset options job`() {
        val brand = serviceEventFixture.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.PRE_ENROLLED)

        serviceEventFixture.updateBrand(brand.token) { event -> event.copy(name = "Updated brand name") }

        assertThat(jobPublisher.publishedJobs<ResetFbfOffboardedBrandOptionsJob>()).isEmpty()
    }

    @Test
    fun `pre-enrolled brand enrolling does not publish reset options job`() {
        val brand = serviceEventFixture.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.PRE_ENROLLED)

        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        }

        assertThat(jobPublisher.publishedJobs<ResetFbfOffboardedBrandOptionsJob>()).isEmpty()
    }

    @Test
    fun `enrolled brand moving back to pre-enrolled does not publish reset options job`() {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.PRE_ENROLLED)
        }

        assertThat(jobPublisher.publishedJobs<ResetFbfOffboardedBrandOptionsJob>()).isEmpty()
    }

    @Test
    fun `fbf brand update without offboarding does not publish reset options job`() {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        serviceEventFixture.updateBrand(brand.token) { event -> event.copy(name = "Updated brand name") }

        assertThat(jobPublisher.publishedJobs<ResetFbfOffboardedBrandOptionsJob>()).isEmpty()
    }

    @Test
    fun `creating a brand creates an unmapped inventory location named brand`() {
        val brand = serviceEventFixture.createBrand()

        transactor.callPrimaryReadOnly { session ->
            val location = InventoryLocationQueries.findByBrandToken(session, brand.token).single()
            with(location) {
                assertThat(this.brandToken).isEqualTo(brand.token)
                assertThat(brandShippingOriginToken).isNull()
                assertThat(displayName).isEqualTo("brand")
            }
        }
    }

    @Test
    fun `updating a brand does not create another inventory location`() {
        val brand = serviceEventFixture.createBrand()

        serviceEventFixture.updateBrand(brand.token) { event -> event.copy(name = "Updated brand name") }

        transactor.callPrimaryReadOnly { session ->
            assertThat(InventoryLocationQueries.findByBrandToken(session, brand.token)).hasSize(1)
        }
    }
}
