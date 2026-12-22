package com.faire.misk.web.marshall

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestMiskCoreModule
import com.faire.webserver.ExtraMediaTypes
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.marshal.Unmarshaller
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.full.createType

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class CsvUnmarshallerTest {
    @MiskTestModule
    private val module = Modules.combine(
        CsvUnmarshallerModule,
        TestMiskCoreModule(),
    )

    @Inject
    private lateinit var unmarshallers: Set<Unmarshaller.Factory>

    @Inject
    private lateinit var actionScope: ActionScope

    private val headers = Headers.Builder().build()

    @Test
    fun `csv unmarshals properly`() {
        val csv = listOf(
            listOf("test1", "test2"),
            listOf("value1", "value2"),
        )
        val csvString = csv.joinToString("\n") { it.joinToString(",") }
        val unmarshalledCsv = unmarshalCsv(csvString)

        assertThat((unmarshalledCsv as Buffer).readUtf8()).isEqualTo(csvString)
    }

    private fun unmarshalCsv(csv: String): Any? {
        val buffer = Buffer()
        buffer.writeUtf8(csv)

        return actionScope.create(mapOf()).inScope {
            unmarshallers
                .firstNotNullOf { unmarshaller ->
                    unmarshaller.create(
                        ExtraMediaTypes.TEXT_CSV.toMediaType(),
                        Buffer::class.createType(),
                    )
                }
                .unmarshal(headers, buffer)
        }
    }
}
