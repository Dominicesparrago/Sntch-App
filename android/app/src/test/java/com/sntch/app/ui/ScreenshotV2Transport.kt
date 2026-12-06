package com.sntch.app.ui

import com.sntch.app.data.V2Transport
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/**
 * Narrow test fake for the saved-classroom and classroom-details screenshots.
 * All other v2 calls fail fast so this cannot accidentally disguise a workflow
 * that needs its own fixture.
 */
internal object ScreenshotV2Transport {
    const val CLASSROOM_ID = "cls-grade-9-science"
    const val HARDWARE_ID = "SNTCH-SIM"
    private const val CLASSROOM_CODE = "SNT-9A11CE01"

    fun create(): V2Transport {
        val handler = InvocationHandler { proxy, method, arguments ->
            when (method.name) {
                "classrooms" -> classroomState()
                "openClassroom" -> {
                    require(arguments?.getOrNull(1) == CLASSROOM_ID) {
                        "Unexpected classroom in screenshot fixture."
                    }
                    JSONObject().put("ok", true)
                }
                "toString" -> "ScreenshotV2Transport"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments?.firstOrNull()
                else -> error("Unexpected v2 call in screenshot fixture: ${method.name}")
            }
        }
        return Proxy.newProxyInstance(
            V2Transport::class.java.classLoader,
            arrayOf(V2Transport::class.java),
            handler,
        ) as V2Transport
    }

    private fun classroomState() = JSONObject()
        .put("ok", true)
        .put("classroomId", CLASSROOM_ID)
        .put("classroomCode", CLASSROOM_CODE)
        .put("enrollmentOpen", true)
        .put("autoApprove", false)
        .put("participants", 1)
        .put("active", 1)
        .put("waiting", 0)
        .put("pending", 0)
        .put(
            "classrooms",
            JSONArray().put(
                JSONObject()
                    .put("classroomId", CLASSROOM_ID)
                    .put("name", "Grade 9 Science")
                    .put("classroomCode", CLASSROOM_CODE),
            ),
        )
        .put("reviews", JSONArray())
        .put(
            "members",
            JSONArray().put(
                JSONObject()
                    .put("profileId", "screenshot-student-profile")
                    .put("installationId", "screenshot-student-installation")
                    .put("studentNumber", "001")
                    .put("revoked", false),
            ),
        )
}
