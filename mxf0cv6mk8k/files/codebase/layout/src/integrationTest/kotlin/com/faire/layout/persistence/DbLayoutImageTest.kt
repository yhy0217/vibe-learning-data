package com.faire.layout.persistence
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbLayoutImageTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `create image`() {
        val image = Image(
            token = "i_123",
            url = "https://example.com/image.jpg",
            optimizedUrl = "https://example.com/image.jpg?format=jpg",
            width = 100,
            height = 200,
            tags = listOf("tag1", "tag2"),
        )
        val savedImage = transactor.callPrimary { session ->
            val dbLayoutImage = DbLayoutImage.Factory.create(session, image)
            dbLayoutImage.toWire()
        }
        assertThat(savedImage).isEqualTo(image)
    }
}
