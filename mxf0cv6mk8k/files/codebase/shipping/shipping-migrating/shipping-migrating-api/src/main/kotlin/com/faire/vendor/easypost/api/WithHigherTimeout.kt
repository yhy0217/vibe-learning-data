package com.faire.vendor.easypost.api

import jakarta.inject.Qualifier

/** Qualifier for [EasyPostServiceApi] provided with a higher timeout configuration. */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class WithHigherTimeout
