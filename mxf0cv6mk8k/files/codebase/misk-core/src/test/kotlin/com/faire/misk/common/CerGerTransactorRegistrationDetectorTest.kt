package com.faire.misk.common

import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.event.GerCerVersionedEntityEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class CerGerTransactorRegistrationDetectorTest {
    @Test
    fun `cerGerEntities keeps only CerGer entities`() {
        val cerGerEntities = CerGerTransactorRegistrationDetector.cerGerEntities(
            setOf(CerGerEntity::class.java, PlainEntity::class.java),
        )

        assertThat(cerGerEntities).containsExactly(CerGerEntity::class.java)
    }

    @Test
    fun `no failures when every CerGer entity is registered on every transactor`() {
        val failures = CerGerTransactorRegistrationDetector.detectMissingRegistrations(
            mapOf(
                DatabaseType.MYSQL to setOf(CerGerEntity::class.java),
                DatabaseType.CRDB to setOf(CerGerEntity::class.java),
            ),
        )

        assertThat(failures).isEmpty()
    }

    @Test
    fun `reports a CerGer entity missing from one transactor`() {
        val failures = CerGerTransactorRegistrationDetector.detectMissingRegistrations(
            mapOf(
                DatabaseType.MYSQL to setOf(CerGerEntity::class.java),
                DatabaseType.CRDB to setOf(),
            ),
        )

        assertThat(failures).containsExactly(
            "${CerGerEntity::class.java.name} is registered on [MYSQL] but not on [CRDB]",
        )
    }

    @Test
    fun `no failures with a single transactor`() {
        val failures = CerGerTransactorRegistrationDetector.detectMissingRegistrations(
            mapOf(DatabaseType.CRDB to setOf(CerGerEntity::class.java)),
        )

        assertThat(failures).isEmpty()
    }

    private interface CerGerEntity : DbEntity, CerGerPublishableEntity<GerCerVersionedEntityEvent>

    private interface PlainEntity : DbEntity
}
