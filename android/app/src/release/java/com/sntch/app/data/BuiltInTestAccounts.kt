package com.sntch.app.data

/** Release counterpart intentionally contains no built-in accounts or credentials. */
object BuiltInTestAccounts {
    suspend fun install(profiles: ProfileRepository) = Unit

    fun academicIdForLogin(role: String, loginName: String): String? = null
}
