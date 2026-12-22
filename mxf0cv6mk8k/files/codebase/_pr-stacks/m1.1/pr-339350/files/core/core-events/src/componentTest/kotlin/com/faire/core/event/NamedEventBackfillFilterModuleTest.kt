package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.ReadSession
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.google.inject.Guice
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.EVENTS)
internal class NamedEventBackfillFilterModuleTest {
    @Test
    fun `injects empty filter map into @Inject constructor when no filters are registered`() {
        val injector = Guice.createInjector(NamedEventBackfillFilterModule)

        val consumer = injector.getInstance(FilterRegistryConsumer::class.java)

        assertThat(consumer.filters).isEmpty()
    }

    @Test
    fun `injects populated filter map into @Inject constructor when service registers filters`() {
        val injector = Guice.createInjector(
            NamedEventBackfillFilterModule,
            object : KAbstractModule() {
                override fun configure() {
                    NamedEventBackfillFilterModule.bindFilter<SampleNamedFilter>(
                        binder = binder(),
                        filterName = SampleNamedFilter.FILTER_NAME,
                    )
                }
            },
        )

        val consumer = injector.getInstance(FilterRegistryConsumer::class.java)

        assertThat(consumer.filters).containsOnlyKeys(SampleNamedFilter.FILTER_NAME)
        assertThat(consumer.filters[SampleNamedFilter.FILTER_NAME]).isInstanceOf(SampleNamedFilter::class.java)
    }

    private class FilterRegistryConsumer @Inject constructor(
        val filters: Map<String, NamedEventBackfillFilter<*, *, *>>,
    )

    private class SampleNamedFilter :
        NamedEventBackfillFilter<DbTestPublishableEntity, Token<TEST_TYPE>, TestEventProtoPayload> {
        override val name: String = FILTER_NAME
        override val entityClass: KClass<DbTestPublishableEntity> = DbTestPublishableEntity::class
        override val parametersClass: KClass<TestEventProtoPayload> = TestEventProtoPayload::class

        override fun buildCriteria(
            session: ReadSession,
            params: TestEventProtoPayload,
        ): EntityYawnQueryBuilder<DbTestPublishableEntity, *> {
            throw NotImplementedError()
        }

        companion object {
            const val FILTER_NAME = "SAMPLE_FILTER"
        }
    }
}
