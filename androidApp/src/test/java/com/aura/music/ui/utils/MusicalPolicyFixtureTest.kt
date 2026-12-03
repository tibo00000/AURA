package com.aura.music.ui.utils

import com.aura.music.domain.identity.*
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicalPolicyFixtureTest {
    @Test fun allCommonMusicalDecisionsAreRespectedOnAndroid() {
        val fixtures = Json.parseToJsonElement(javaClass.getResource("/isrc.json")!!.readText()).jsonObject
        fixtures.getValue("comparison_policy").jsonArray.forEach { raw ->
            val c = raw.jsonObject
            fun text(key: String) = c[key]?.jsonPrimitive?.contentOrNull
            val decision = when (text("user_decision")) {
                "link" -> MusicalDecision.LINK
                "distinct" -> MusicalDecision.DISTINCT
                else -> MusicalDecision.NONE
            }
            val result = compareMusicalIdentity(text("left_isrc"), text("right_isrc"),
                c["same_reference"]?.jsonPrimitive?.booleanOrNull ?: false,
                c["legacy_match"]?.jsonPrimitive?.booleanOrNull ?: false, decision)
            assertEquals(text("name"), text("expected"), result.name.lowercase())
        }
    }
}
