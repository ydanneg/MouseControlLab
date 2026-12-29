package lab.mousecontrol

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.win32.StdCallLibrary
import java.util.concurrent.atomic.AtomicBoolean

enum class HotkeyAction(val key: Int) {
    TOGGLE(0x77), DOWN(0x78), UP(0x79), NEXT(0x7A), STOP(0x7B)
}

internal interface User32Hotkeys : StdCallLibrary {
    fun RegisterHotKey(window: Pointer?, id: Int, modifiers: Int, key: Int): Boolean
    fun UnregisterHotKey(window: Pointer?, id: Int): Boolean
    fun GetMessageW(message: WinUser.MSG, window: Pointer?, min: Int, max: Int): Int
    fun PeekMessageW(message: WinUser.MSG, window: Pointer?, min: Int, max: Int, remove: Int): Boolean
    fun PostThreadMessageW(thread: Int, message: Int, wParam: WinDef.WPARAM, lParam: WinDef.LPARAM): Boolean
}

internal interface Kernel32Thread : StdCallLibrary {
    fun GetCurrentThreadId(): Int
}

/** Owns its own Win32 message queue and releases every registered hotkey on shutdown. */
class GlobalHotkeys(
    private val onAction: (HotkeyAction) -> Unit,
    private val onStatus: (String) -> Unit,
) : AutoCloseable {
    private val running = AtomicBoolean(false)
    @Volatile private var threadId = 0
    @Volatile private var api: User32Hotkeys? = null
    private var worker: Thread? = null

    fun start() {
        if (!Platform.isWindows()) {
            onStatus("Global hotkeys require Windows; use the app controls.")
            return
        }
        if (!running.compareAndSet(false, true)) return
        worker = Thread({
            val registered = mutableMapOf<Int, HotkeyAction>()
            try {
                val user = Native.load("user32", User32Hotkeys::class.java)
                val kernel = Native.load("kernel32", Kernel32Thread::class.java)
                api = user
                val msg = WinUser.MSG()
                user.PeekMessageW(msg, null, 0, 0, 0)
                threadId = kernel.GetCurrentThreadId()
                if (!running.get()) return@Thread
                HotkeyAction.entries.forEachIndexed { index, action ->
                    val id = index + 100
                    if (user.RegisterHotKey(null, id, 0x4000 or 0x0002 or 0x0001, action.key)) {
                        registered[id] = action
                    }
                }
                onStatus("Global hotkeys: ${registered.size}/${HotkeyAction.entries.size} registered")
                while (running.get() && user.GetMessageW(msg, null, 0, 0) > 0) {
                    if (msg.message == 0x0312) registered[msg.wParam.toInt()]?.let(onAction)
                }
            } catch (e: Exception) {
                onStatus("Hotkeys unavailable: ${e.message}")
            } finally {
                val user = api
                registered.keys.forEach { user?.UnregisterHotKey(null, it) }
                threadId = 0
                running.set(false)
            }
        }, "windows-hotkeys").apply { isDaemon = true; start() }
    }

    override fun close() {
        running.set(false)
        val id = threadId
        if (id != 0) api?.PostThreadMessageW(id, 0x0012, WinDef.WPARAM(0), WinDef.LPARAM(0))
    }
}
