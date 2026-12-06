package com.sntch.app.data

/** The local app-admin gate is unavailable in release builds. */
object BuiltInAdminAccount {
    val isEnabled: Boolean = false

    fun authenticate(username: String, password: CharArray): Boolean {
        password.fill('\u0000')
        return false
    }
}
