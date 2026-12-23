package dev.femquests

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Classloading-isolation and pure-logic tests for Geyser, Floodgate, Cumulus, and ViaVersion support. */
class CrossplaySupportTest {

    @Test
    fun `Bedrock entry point loads cleanly without Geyser or Floodgate classes on runtime classpath`() {
        for (method in Bedrock::class.java.declaredMethods) {
            assertFalse(method.returnType.name.startsWith("org.geysermc."), "Unexpected Geyser/Floodgate return type on ${method.name}")
            for (param in method.parameterTypes) {
                assertFalse(param.name.startsWith("org.geysermc."), "Unexpected Geyser/Floodgate param type on ${method.name}")
            }
        }
    }

    @Test
    fun `ViaSupport entry point loads cleanly without ViaVersion classes on runtime classpath`() {
        for (method in ViaSupport::class.java.declaredMethods) {
            assertFalse(method.returnType.name.startsWith("com.viaversion."), "Unexpected ViaVersion return type on ${method.name}")
            for (param in method.parameterTypes) {
                assertFalse(param.name.startsWith("com.viaversion."), "Unexpected ViaVersion param type on ${method.name}")
            }
        }
    }

    @Test
    fun `protocol capability checks handle pre-1_16, 1_21_4, 1_21_6, and unknown protocols`() {
        // Unknown / native protocol assumes full server capabilities.
        assertTrue(ViaSupport.supportsHexColors(-1))
        assertTrue(ViaSupport.supportsItemModel(-1))
        assertTrue(ViaSupport.supportsDialogs(-1))

        // 1.15.2 (578) predates hex colors, item_model, and dialogs.
        assertFalse(ViaSupport.supportsHexColors(578))
        assertFalse(ViaSupport.supportsItemModel(578))
        assertFalse(ViaSupport.supportsDialogs(578))

        // 1.21.4 (769) and 1.21.5 (770) support hex + item_model, not 1.21.6+ Dialogs (771).
        assertTrue(ViaSupport.supportsHexColors(769))
        assertTrue(ViaSupport.supportsItemModel(769))
        assertFalse(ViaSupport.supportsDialogs(769))
        assertFalse(ViaSupport.supportsDialogs(770))

        // 1.21.6 (771) and 26.x (775+) support Dialogs.
        assertTrue(ViaSupport.supportsDialogs(771))
        assertTrue(ViaSupport.supportsDialogs(775))
    }

    @Test
    fun `backend summaries and client descriptions format cleanly`() {
        assertEquals("Floodgate + Geyser", formatBedrockBackends(floodgate = true, geyser = true))
        assertEquals("Floodgate", formatBedrockBackends(floodgate = true, geyser = false))
        assertEquals("Geyser", formatBedrockBackends(floodgate = false, geyser = true))
        assertEquals("none", formatBedrockBackends(floodgate = false, geyser = false))

        assertEquals("Java", formatBedrockClientDescription(null, "ANDROID", "TOUCH"))
        assertEquals("Bedrock (Floodgate, GOOGLE, TOUCH)", formatBedrockClientDescription(Bedrock.Backend.FLOODGATE, "GOOGLE", "TOUCH"))
        assertEquals("Bedrock (Geyser, WIN32)", formatBedrockClientDescription(Bedrock.Backend.GEYSER, "WIN32", "UNKNOWN"))

        assertEquals("none", formatViaSummary(installed = false, version = "5.13.2"))
        assertEquals("ViaVersion 5.13.2", formatViaSummary(installed = true, version = "5.13.2"))
        assertEquals("Java", formatJavaClientDescription(-1, null))
        assertEquals("Java (1.21.4 / protocol 769)", formatJavaClientDescription(769, "1.21.4"))
        assertEquals("Java (protocol 767)", formatJavaClientDescription(767, null))
    }
}
