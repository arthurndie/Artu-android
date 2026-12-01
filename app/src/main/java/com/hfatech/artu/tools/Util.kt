package com.hfatech.artu.tools

import android.content.Context

/** A system service, or a clear error when this phone does not have it. */
inline fun <reified T : Any> Context.service(): T =
    requireNotNull(getSystemService(T::class.java)) { "${T::class.java.simpleName} is not available on this phone" }
