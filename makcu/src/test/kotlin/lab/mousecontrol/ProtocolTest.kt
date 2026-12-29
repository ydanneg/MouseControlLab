package lab.mousecontrol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class ProtocolTest {
    @Test fun commandEncoding() {
        assertEquals("km.version()\r\n", MakcuProtocol.versionRequest())
        assertEquals("km.move(-3,4)\r\n", MakcuProtocol.moveRequest(MotionDelta(-3,4)))
    }
    @Test fun responseFraming() {
        assertTrue(MakcuProtocol.responseComplete("km.MAKCU\r\n>>> "))
        assertFalse(MakcuProtocol.responseComplete("km.MAKCU\r\n>>"))
    }
}
