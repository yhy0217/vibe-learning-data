package com.faire.vendor.easypost.service

import com.faire.ChildUser
import com.faire.FaireEntity
import com.faire.proto.easypost.EasyPostUserType
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.easypost.api.WithHigherTimeout
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class EasyPostServiceApiSelector @Inject internal constructor(
    @FaireEntity private val easyPostServiceApi: EasyPostServiceApi,
    @WithHigherTimeout private val easyPostServiceApiWithHigherTimeout: EasyPostServiceApi,
    @ChildUser private val easyPostServiceApiForChildUser: EasyPostServiceApi,
) {
    fun getForUserType(userType: EasyPostUserType?): EasyPostServiceApi {
        return when (userType) {
            EasyPostUserType.PARENT_USER -> easyPostServiceApi
            EasyPostUserType.CHILD_USER -> easyPostServiceApiForChildUser
            EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN, null -> unsupportedUserType(userType)
        }
    }

    fun getForUserTypeWithHigherTimeout(userType: EasyPostUserType?): EasyPostServiceApi {
        return when (userType) {
            EasyPostUserType.PARENT_USER -> easyPostServiceApiWithHigherTimeout
            EasyPostUserType.CHILD_USER -> easyPostServiceApiForChildUser
            EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN, null -> unsupportedUserType(userType)
        }
    }

    private fun unsupportedUserType(userType: EasyPostUserType?): Nothing {
        throw IllegalArgumentException("Unsupported user type: $userType")
    }
}
