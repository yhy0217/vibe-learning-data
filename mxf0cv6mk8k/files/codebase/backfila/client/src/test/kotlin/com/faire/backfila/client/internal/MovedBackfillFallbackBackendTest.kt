package com.faire.backfila.client.internal

import app.cash.backfila.client.spi.BackfillBackend
import app.cash.backfila.client.spi.BackfillRegistration
import com.faire.backfila.client.MovedFrom
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Provider
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import app.cash.backfila.client.spi.BackfillOperator as SpiBackfillOperator

@TagProductArea(ProductArea.BACKFILA)
internal class MovedBackfillFallbackBackendTest {
    private val hibernateOperator = mockk<SpiBackfillOperator>()
    private val s3Operator = mockk<SpiBackfillOperator>()

    private val hibernateBackend = FakeBackend(
        mapOf(MovedHibernateBackfill::class.java.name to hibernateOperator),
    )
    private val s3Backend = FakeBackend(
        mapOf(
            MovedS3Backfill::class.java.name to s3Operator,
            UnmovedBackfill::class.java.name to mockk<SpiBackfillOperator>(),
        ),
    )
    private val fallbackBackend: MovedBackfillFallbackBackend by lazy {
        MovedBackfillFallbackBackend(Provider { setOf(hibernateBackend, s3Backend, fallbackBackend) })
    }

    @Test
    fun `registers nothing`() {
        assertThat(fallbackBackend.backfills()).isEmpty()
    }

    @Test
    fun `resolves a declared previous name from the backend that owns the backfill`() {
        assertThat(fallbackBackend.create("com.faire.old_package.HibernateBackfill")).isSameAs(hibernateOperator)
        assertThat(fallbackBackend.create("com.faire.older_package.HibernateBackfill")).isSameAs(hibernateOperator)
        assertThat(fallbackBackend.create("com.faire.old_package.S3Backfill")).isSameAs(s3Operator)
    }

    @Test
    fun `leaves registered names to their own backend`() {
        assertThat(fallbackBackend.create(MovedHibernateBackfill::class.java.name)).isNull()
    }

    @Test
    fun `resolves nothing for an undeclared name with the same simple name`() {
        assertThat(fallbackBackend.create("com.faire.undeclared_package.UnmovedBackfill")).isNull()
        assertThat(fallbackBackend.create("com.faire.undeclared_package.HibernateBackfill")).isNull()
    }

    @Test
    fun `resolves nothing for an unknown backfill`() {
        assertThat(fallbackBackend.create("com.faire.old_package.UnknownBackfill")).isNull()
    }

    @Test
    fun `ignores registrations whose class cannot be loaded`() {
        val unloadable = FakeBackend(mapOf("com.faire.missing.MissingBackfill" to mockk<SpiBackfillOperator>()))
        val backend = MovedBackfillFallbackBackend(Provider { setOf(hibernateBackend, unloadable) })

        assertThat(backend.create("com.faire.old_package.HibernateBackfill")).isSameAs(hibernateOperator)
    }

    @MovedFrom("com.faire.old_package.HibernateBackfill", "com.faire.older_package.HibernateBackfill")
    private class MovedHibernateBackfill

    @MovedFrom("com.faire.old_package.S3Backfill")
    private class MovedS3Backfill

    private class UnmovedBackfill

    private class FakeBackend(
        private val operatorsByName: Map<String, SpiBackfillOperator>,
    ) : BackfillBackend {
        override fun create(backfillName: String): SpiBackfillOperator? = operatorsByName[backfillName]

        override fun backfills(): Set<BackfillRegistration> = operatorsByName.keys.mapToSet { name ->
            BackfillRegistration(
                name = name,
                description = null,
                parametersClass = Any::class,
                deleteBy = null,
            )
        }
    }
}
