package com.faire.vendor.easypost.service

import com.faire.ChildUser
import com.faire.FaireEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.easypost.EasyPostUserType
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.easypost.api.WithHigherTimeout
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class EasyPostServiceApiSelectorTest {
    private val easyPostServiceApiStub = mockk<EasyPostServiceApi>()
    private val easyPostServiceApiWithHigherTimeoutStub = mockk<EasyPostServiceApi>()
    private val easyPostServiceApiForChildUserStub = mockk<EasyPostServiceApi>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<EasyPostServiceApi>().annotatedWith(FaireEntity::class.java).toInstance(easyPostServiceApiStub)
            bind<EasyPostServiceApi>().annotatedWith(WithHigherTimeout::class.java)
                .toInstance(easyPostServiceApiWithHigherTimeoutStub)
            bind<EasyPostServiceApi>().annotatedWith(ChildUser::class.java).toInstance(easyPostServiceApiForChildUserStub)
        }
    }

    @Inject
    private lateinit var easyPostServiceApiSelector: EasyPostServiceApiSelector

    @Test
    fun `getForUserType returns parent api for parent user`() {
        assertThat(easyPostServiceApiSelector.getForUserType(EasyPostUserType.PARENT_USER))
            .isSameAs(easyPostServiceApiStub)
    }

    @Test
    fun `getForUserType returns child api for child user`() {
        assertThat(easyPostServiceApiSelector.getForUserType(EasyPostUserType.CHILD_USER))
            .isSameAs(easyPostServiceApiForChildUserStub)
    }

    @Test
    fun `getForUserTypeWithHigherTimeout returns higher-timeout api for parent user`() {
        assertThat(easyPostServiceApiSelector.getForUserTypeWithHigherTimeout(EasyPostUserType.PARENT_USER))
            .isSameAs(easyPostServiceApiWithHigherTimeoutStub)
    }

    @Test
    fun `getForUserTypeWithHigherTimeout returns child api for child user`() {
        assertThat(easyPostServiceApiSelector.getForUserTypeWithHigherTimeout(EasyPostUserType.CHILD_USER))
            .isSameAs(easyPostServiceApiForChildUserStub)
    }

    @Test
    fun `getForUserType throws for unknown user type`() {
        assertThatThrownBy {
            easyPostServiceApiSelector.getForUserType(EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("Unsupported user type: ${EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN}")
    }
}
