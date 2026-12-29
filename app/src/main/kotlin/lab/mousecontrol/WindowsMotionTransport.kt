package lab.mousecontrol

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.platform.win32.BaseTSD.ULONG_PTR
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.DWORD
import com.sun.jna.platform.win32.WinDef.LONG
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinUser.INPUT
import com.sun.jna.platform.win32.WinUser.MOUSEINPUT

class WindowsMotionTransport : MotionTransport {
    private var user32: User32? = null

    override suspend fun connect(): String {
        check(isSupported) { "Software mode requires Windows" }
        user32 = try {
            User32.INSTANCE
        } catch (e: LinkageError) {
            throw IllegalStateException("Could not load Windows User32", e)
        }
        return "Windows SendInput ready"
    }

    override suspend fun move(delta: MotionDelta) {
        val api = checkNotNull(user32) { "Software transport disconnected" }
        val input = INPUT().apply {
            type = DWORD(INPUT.INPUT_MOUSE.toLong())
            this.input.setType(MOUSEINPUT::class.java)
            this.input.mi = MOUSEINPUT().apply {
                dx = LONG(delta.x.toLong())
                dy = LONG(delta.y.toLong())
                mouseData = DWORD(0)
                dwFlags = DWORD(MOUSEEVENTF_MOVE)
                time = DWORD(0)
                dwExtraInfo = ULONG_PTR(0)
            }
        }
        Native.setLastError(0)
        val sent = api.SendInput(DWORD(1), arrayOf(input), input.size())
        val lastError = Native.getLastError()
        check(sent.toInt() == 1) { "Windows SendInput rejected the movement (Win32 error $lastError)" }
    }

    override suspend fun disconnect() {
        user32 = null
    }

    fun cursorPosition(): MotionPoint {
        val api = checkNotNull(user32) { "Software transport disconnected" }
        val point = POINT()
        check(api.GetCursorPos(point)) { "Could not read the Windows cursor position" }
        return MotionPoint(point.x.toLong(), point.y.toLong())
    }

    companion object {
        val isSupported: Boolean get() = Platform.isWindows()
        private const val MOUSEEVENTF_MOVE = 0x0001L
    }
}
