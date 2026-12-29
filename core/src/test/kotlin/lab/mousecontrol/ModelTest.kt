package lab.mousecontrol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import java.nio.file.Files

class ModelTest {
    @Test fun coordinatesAccumulate() {
        assertEquals(MotionPoint(2, 5), MotionPoint().movedBy(MotionDelta(3, 2)).movedBy(MotionDelta(-1, 3)))
    }

    @Test fun testRunIsBounded() {
        assertEquals(20, TestRun.stepCount(50))
        assertFailsWith<IllegalArgumentException> { TestRun.stepCount(1) }
        assertFailsWith<IllegalArgumentException> { TestRun.stepCount(50, 4000) }
    }

    @Test fun profilesClampIntensity() {
        assertEquals(50, MotionProfile("Test", 0, 49, 50).adjustedY(5).y)
    }

    @Test fun profilesRoundTrip() {
        val dir = Files.createTempDirectory("mouse-lab")
        try {
            val store = ProfileStore(dir.resolve("profiles.json"))
            val original = listOf(MotionProfile("Custom", -3, 4, 25))
            store.save(original)
            assertEquals(original, store.load())
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
