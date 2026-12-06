package com.sntch.app.ui

import com.sntch.app.data.BuiltInTestAccounts
import com.sntch.app.data.ProfileRepository

internal data class LocalProfileLoginIdentity(
    val role: String,
    val academicId: String,
)

/** Demo usernames identify their profile role even when entered from the other role's login form. */
internal fun resolveLocalProfileLoginIdentity(selectedRole: String, loginName: String): LocalProfileLoginIdentity {
    val normalized = loginName.trim()
    for (role in listOf(ProfileRepository.ROLE_TEACHER, ProfileRepository.ROLE_STUDENT)) {
        BuiltInTestAccounts.academicIdForLogin(role, normalized)?.let { academicId ->
            return LocalProfileLoginIdentity(role, academicId)
        }
    }
    return LocalProfileLoginIdentity(selectedRole, normalized)
}

internal fun localDashboardRoute(role: String): String = when (role) {
    ProfileRepository.ROLE_TEACHER -> "teacher"
    ProfileRepository.ROLE_STUDENT -> "student"
    else -> error("Unsupported local profile role.")
}
