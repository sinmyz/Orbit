package com.mobiinfer.demo.autopilot

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeJsonSpecOverrideTest {
    @Test
    fun missingFileCreatesDisabledOverride() {
        val result = RuntimeJsonSpecOverride.disable(null)
        assertTrue(result.changed)
        assertFalse(JSONObject(result.content!!).getBoolean("dspark"))
    }

    @Test
    fun existingRuntimeJsonIsPreserved() {
        val result = RuntimeJsonSpecOverride.disable("""{"max_tokens":64,"label":"bench"}""")
        assertTrue(result.changed)
        val root = JSONObject(result.content!!)
        assertEquals(64, root.getInt("max_tokens"))
        assertEquals("bench", root.getString("label"))
        assertFalse(root.getBoolean("dspark"))
    }

    @Test
    fun explicitUserOverrideIsNeverOverwritten() {
        val result = RuntimeJsonSpecOverride.disable("""{"dspark":true}""")
        assertFalse(result.changed)
        assertTrue(result.blockedByUser)
    }

    @Test
    fun invalidJsonIsReported() {
        val result = RuntimeJsonSpecOverride.disable("{broken")
        assertFalse(result.changed)
        assertTrue(result.error != null)
    }

    @Test
    fun enableRemovesAutopilotOverride() {
        val result = RuntimeJsonSpecOverride.enable("""{"max_tokens":64,"dspark":false}""", removeDspark = true)
        assertTrue(result.changed)
        val root = JSONObject(result.content!!)
        assertFalse(root.has("dspark"))
        assertEquals(64, root.getInt("max_tokens"))
    }
}
