package com.faire.layout.replication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.ExclusivityZoneInformationQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ExclusivityZoneInformationConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `publish create and update events`() {
        val expectedH3Index = "8a2a1072b59ffff"
        testSetupHelper.createExclusivityZoneInformation(
            resolution = 9L,
            layers = 2L,
            h3Index = expectedH3Index,
        )

        transactor.callReplicaReadOnly { session ->
            val dbExclusivityZoneInformation = ExclusivityZoneInformationQueries.findExclusivityZoneInformationByH3IndexOrNull(
                session = session,
                h3Index = expectedH3Index,
            )
            with(dbExclusivityZoneInformation!!) {
                assertThat(resolution).isEqualTo(9L)
                assertThat(layers).isEqualTo(2L)
                assertThat(h3Index).isEqualTo(expectedH3Index)
                assertThat(exclusivityZoneVersion).isEqualTo(1)
            }
        }

        testSetupHelper.updateExclusivityZoneInformation(expectedH3Index) { oldEvent ->
            oldEvent.copy(
                resolution = 10L,
                layers = 3L,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbExclusivityZoneInformation = ExclusivityZoneInformationQueries.findExclusivityZoneInformationByH3IndexOrNull(
                session = session,
                h3Index = expectedH3Index,
            )
            with(dbExclusivityZoneInformation!!) {
                assertThat(resolution).isEqualTo(10L)
                assertThat(layers).isEqualTo(3L)
                assertThat(h3Index).isEqualTo(expectedH3Index)
            }
        }
    }
}
