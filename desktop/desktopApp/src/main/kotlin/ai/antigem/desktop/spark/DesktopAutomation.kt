package ai.antigem.desktop.spark

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.awt.Desktop
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.io.File
import java.net.URI
import javax.imageio.ImageIO

/**
 * Safe, opt-in Desktop Automation MCP engine (`desktop_automation_mcp`) for Windows, macOS & Linux.
 *
 * Security invariants:
 * - DISABLED by default — user must explicitly toggle Desktop Automation ON in Settings → Spark Hub.
 * - Rate-limited to 60 actions/minute with an instant emergency stop switch.
 * - `desktop_open_url` allows strictly `http://` and `https://` URLs.
 * - Screenshots saved under app-private `~/.spark/captures/` with bounded retention.
 */
object DesktopAutomation {
    const val SERVER_NAME = "desktop_automation_mcp"
    private const val MAX_ACTIONS_PER_MIN = 60

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val actionTimestamps = ArrayDeque<Long>()
    private val capturesDir: File get() = File(System.getProperty("user.home"), ".spark/captures").apply { mkdirs() }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
    }

    @Synchronized
    private fun allowAction(): Boolean {
        val now = System.currentTimeMillis()
        while (actionTimestamps.isNotEmpty() && now - actionTimestamps.first() > 60_000L) {
            actionTimestamps.removeFirst()
        }
        if (actionTimestamps.size >= MAX_ACTIONS_PER_MIN) return false
        actionTimestamps.addLast(now)
        return true
    }

    private fun requireRobot(): Robot {
        check(!GraphicsEnvironment.isHeadless()) { "No graphical display available for desktop automation." }
        return Robot().apply { autoDelay = 12 }
    }

    private fun toolDef(name: String, desc: String, required: List<String>, props: Map<String, Pair<String, String>>) =
        buildJsonObject {
            put("name", name)
            put("description", desc)
            put("inputSchema", buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    props.forEach { (k, v) ->
                        put(k, buildJsonObject {
                            put("type", v.first)
                            put("description", v.second)
                        })
                    }
                })
                if (required.isNotEmpty()) put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
            })
        }

    fun tools(): JsonArray = buildJsonArray {
        add(toolDef("desktop_screen_info", "Get primary screen dimensions and current mouse coordinates.", emptyList(), emptyMap()))
        add(toolDef("desktop_screenshot", "Capture the desktop screen to a PNG file in ~/.spark/captures/.", emptyList(), emptyMap()))
        add(toolDef("desktop_move", "Move the mouse cursor to (x, y).", listOf("x", "y"), mapOf("x" to ("integer" to "X pixel"), "y" to ("integer" to "Y pixel"))))
        add(toolDef("desktop_click", "Click at (x, y) with button ('left', 'right', 'middle') and optional double_click.", listOf("x", "y"), mapOf("x" to ("integer" to "X pixel"), "y" to ("integer" to "Y pixel"), "button" to ("string" to "left|right|middle"), "double_click" to ("boolean" to "Double click"))))
        add(toolDef("desktop_type", "Paste Unicode text into the focused field via clipboard.", listOf("text"), mapOf("text" to ("string" to "Text to type (max 4000 chars)"))))
        add(toolDef("desktop_hotkey", "Press a key combo like 'ctrl+c', 'ctrl+v', 'alt+tab', 'enter', or 'escape'.", listOf("combo"), mapOf("combo" to ("string" to "Key combination separated by +"))))
        add(toolDef("desktop_scroll", "Scroll vertically (positive = down, negative = up).", listOf("ticks"), mapOf("ticks" to ("integer" to "Scroll wheel notches"))))
        add(toolDef("desktop_open_url", "Open an http:// or https:// URL in the default browser.", listOf("url"), mapOf("url" to ("string" to "HTTP/HTTPS URL"))))
        add(toolDef("desktop_clipboard_get", "Read text from the system clipboard.", emptyList(), emptyMap()))
        add(toolDef("desktop_clipboard_set", "Write text to the system clipboard.", listOf("text"), mapOf("text" to ("string" to "Clipboard text"))))
    }

    private fun ok(obj: JsonObject) = buildJsonObject {
        put("content", buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", obj.toString()) }) })
    }

    private fun err(msg: String) = buildJsonObject {
        put("isError", true)
        put("content", buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", msg) }) })
    }

    fun call(name: String, args: JsonObject): JsonObject {
        if (!_enabled.value) {
            return err("Desktop Automation is OFF. Enable it in Spark Desktop → Settings → Spark Hub & Automation.")
        }
        if (!allowAction()) {
            return err("Rate limit exceeded: max $MAX_ACTIONS_PER_MIN desktop actions per minute.")
        }
        return try {
            when (name) {
                "desktop_screen_info" -> {
                    check(!GraphicsEnvironment.isHeadless()) { "Headless environment" }
                    val size = Toolkit.getDefaultToolkit().screenSize
                    val ptr = MouseInfo.getPointerInfo()?.location
                    ok(buildJsonObject {
                        put("width", size.width)
                        put("height", size.height)
                        put("mouse_x", ptr?.x ?: 0)
                        put("mouse_y", ptr?.y ?: 0)
                    })
                }
                "desktop_screenshot" -> {
                    val robot = requireRobot()
                    val size = Toolkit.getDefaultToolkit().screenSize
                    val img = robot.createScreenCapture(Rectangle(size))
                    val out = File(capturesDir, "screen_${System.currentTimeMillis()}.png")
                    ImageIO.write(img, "png", out)
                    // Keep only last 10 captures to stay tidy
                    capturesDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(10)?.forEach { it.delete() }
                    ok(buildJsonObject {
                        put("ok", true)
                        put("path", out.absolutePath)
                        put("width", img.width)
                        put("height", img.height)
                    })
                }
                "desktop_move" -> {
                    val robot = requireRobot()
                    val x = args["x"]?.jsonPrimitive?.intOrNull ?: error("x required")
                    val y = args["y"]?.jsonPrimitive?.intOrNull ?: error("y required")
                    robot.mouseMove(x.coerceAtLeast(0), y.coerceAtLeast(0))
                    ok(buildJsonObject { put("ok", true); put("x", x); put("y", y) })
                }
                "desktop_click" -> {
                    val robot = requireRobot()
                    val x = args["x"]?.jsonPrimitive?.intOrNull ?: error("x required")
                    val y = args["y"]?.jsonPrimitive?.intOrNull ?: error("y required")
                    val mask = when (args["button"]?.jsonPrimitive?.contentOrNull?.lowercase()) {
                        "right" -> InputEvent.BUTTON3_DOWN_MASK
                        "middle" -> InputEvent.BUTTON2_DOWN_MASK
                        else -> InputEvent.BUTTON1_DOWN_MASK
                    }
                    val dbl = args["double_click"]?.jsonPrimitive?.contentOrNull == "true"
                    robot.mouseMove(x.coerceAtLeast(0), y.coerceAtLeast(0))
                    repeat(if (dbl) 2 else 1) {
                        robot.mousePress(mask)
                        robot.mouseRelease(mask)
                    }
                    ok(buildJsonObject { put("ok", true); put("x", x); put("y", y) })
                }
                "desktop_type" -> {
                    val text = args["text"]?.jsonPrimitive?.contentOrNull.orEmpty().take(4000)
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
                    val robot = requireRobot()
                    val isMac = System.getProperty("os.name").lowercase().contains("mac")
                    val mod = if (isMac) KeyEvent.VK_META else KeyEvent.VK_CONTROL
                    robot.keyPress(mod)
                    robot.keyPress(KeyEvent.VK_V)
                    robot.keyRelease(KeyEvent.VK_V)
                    robot.keyRelease(mod)
                    ok(buildJsonObject { put("ok", true); put("length", text.length) })
                }
                "desktop_hotkey" -> {
                    val combo = args["combo"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val keys = combo.split('+').map { it.trim().lowercase() }.filter { it.isNotBlank() }.map(::keyCode)
                    require(keys.isNotEmpty() && keys.size <= 4) { "Invalid hotkey combo" }
                    val robot = requireRobot()
                    keys.forEach { robot.keyPress(it) }
                    keys.reversed().forEach { robot.keyRelease(it) }
                    ok(buildJsonObject { put("ok", true); put("combo", combo) })
                }
                "desktop_scroll" -> {
                    val robot = requireRobot()
                    val ticks = (args["ticks"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(-30, 30)
                    robot.mouseWheel(ticks)
                    ok(buildJsonObject { put("ok", true); put("ticks", ticks) })
                }
                "desktop_open_url" -> {
                    val raw = args["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val uri = URI.create(raw)
                    require(uri.scheme in setOf("http", "https")) { "Only http:// and https:// URLs are permitted" }
                    Desktop.getDesktop().browse(uri)
                    ok(buildJsonObject { put("ok", true); put("url", raw) })
                }
                "desktop_clipboard_get" -> {
                    val cb = Toolkit.getDefaultToolkit().systemClipboard
                    val text = if (cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) cb.getData(DataFlavor.stringFlavor) as? String ?: "" else ""
                    ok(buildJsonObject { put("text", text.take(8000)) })
                }
                "desktop_clipboard_set" -> {
                    val text = args["text"]?.jsonPrimitive?.contentOrNull.orEmpty().take(8000)
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
                    ok(buildJsonObject { put("ok", true); put("length", text.length) })
                }
                else -> err("Unknown desktop_automation_mcp tool: $name")
            }
        } catch (e: Exception) {
            err(e.message ?: "Desktop automation failed")
        }
    }

    private fun keyCode(token: String): Int = when (token) {
        "ctrl", "control" -> KeyEvent.VK_CONTROL
        "shift" -> KeyEvent.VK_SHIFT
        "alt", "option" -> KeyEvent.VK_ALT
        "meta", "cmd", "command", "win", "super" -> KeyEvent.VK_META
        "enter", "return" -> KeyEvent.VK_ENTER
        "esc", "escape" -> KeyEvent.VK_ESCAPE
        "tab" -> KeyEvent.VK_TAB
        "space" -> KeyEvent.VK_SPACE
        "backspace" -> KeyEvent.VK_BACK_SPACE
        "delete", "del" -> KeyEvent.VK_DELETE
        "up" -> KeyEvent.VK_UP
        "down" -> KeyEvent.VK_DOWN
        "left" -> KeyEvent.VK_LEFT
        "right" -> KeyEvent.VK_RIGHT
        else -> {
            require(token.length == 1) { "Unsupported key: $token" }
            KeyEvent.getExtendedKeyCodeForChar(token[0].code).takeIf { it != KeyEvent.VK_UNDEFINED }
                ?: error("Unsupported key: $token")
        }
    }
}
