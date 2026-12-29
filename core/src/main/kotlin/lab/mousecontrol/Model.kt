package lab.mousecontrol

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

@Serializable
data class MotionProfile(
    val name: String,
    val x: Int,
    val y: Int,
    val intervalMs: Int,
) {
    init {
        require(name.isNotBlank())
        require(x in -50..50 && y in -50..50)
        require(intervalMs in 10..500)
    }

    fun adjustedY(delta: Int) = copy(y = (y + delta).coerceIn(-50, 50))
    fun step() = MotionDelta(x, y)

    companion object {
        val defaults = listOf(
            MotionProfile("Gentle", 0, 2, 50),
            MotionProfile("Diagonal", 2, 2, 50),
            MotionProfile("Slow", 0, 1, 100),
        )
    }
}

data class MotionDelta(val x: Int, val y: Int) {
    init { require(x in -50..50 && y in -50..50) }
}

data class MotionPoint(val x: Long = 0, val y: Long = 0) {
    fun movedBy(delta: MotionDelta) = MotionPoint(x + delta.x, y + delta.y)
}

/** A session supplies either a software-only device or a physical test bench. */
interface MotionTransport {
    suspend fun connect(): String
    suspend fun move(delta: MotionDelta)
    suspend fun disconnect()
}

class ProfileStore(private val path: Path) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun load(): List<MotionProfile> {
        if (!Files.exists(path)) return MotionProfile.defaults
        return runCatching {
            json.decodeFromString<List<MotionProfile>>(Files.readString(path))
                .also { require(it.isNotEmpty()) }
        }.getOrElse { MotionProfile.defaults }
    }

    fun save(profiles: List<MotionProfile>) {
        require(profiles.isNotEmpty())
        val parent = path.toAbsolutePath().parent
        Files.createDirectories(parent)
        val temp = Files.createTempFile(parent, "profiles-", ".json")
        try {
            Files.writeString(temp, json.encodeToString(profiles))
            Files.move(temp, path.toAbsolutePath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}

object TestRun {
    /** Finite duration, and no trigger tied to a system-wide physical mouse button. */
    fun stepCount(intervalMs: Int, durationMs: Int = 1000): Int {
        require(intervalMs in 10..500)
        require(durationMs in 1..3000)
        return (durationMs / intervalMs).coerceAtLeast(1)
    }
}
