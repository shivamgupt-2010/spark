package ai.antigem.desktop.spark

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors

/**
 * Loopback-only (`127.0.0.1`) MCP JSON-RPC 2.0 server exposing:
 * - `POST /spark_hub`          -> `spark_hub_mcp` (11 tools)
 * - `POST /desktop_automation` -> `desktop_automation_mcp` (10 tools)
 *
 * Protected by a 256-bit CSPRNG bearer token stored chmod-600 in `~/.spark/mcp_token`.
 */
object DesktopMcpServer {
    private const val DEFAULT_PORT = 8870
    private val json = Json { ignoreUnknownKeys = true }
    private var server: HttpServer? = null

    private val _runningPort = MutableStateFlow<Int?>(null)
    val runningPort: StateFlow<Int?> = _runningPort.asStateFlow()

    private val tokenFile: File
        get() = File(System.getProperty("user.home"), ".spark").apply { mkdirs() }.let { File(it, "mcp_token") }

    fun getOrCreateToken(): String {
        if (tokenFile.exists()) {
            val t = tokenFile.readText().trim()
            if (t.length >= 32) return t
        }
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        tokenFile.writeText(token)
        runCatching {
            tokenFile.setReadable(false, false); tokenFile.setReadable(true, true)
            tokenFile.setWritable(false, false); tokenFile.setWritable(true, true)
        }
        return token
    }

    @Synchronized
    fun start(): Int? {
        if (server != null) return _runningPort.value
        val expectedToken = getOrCreateToken()
        for (port in DEFAULT_PORT..(DEFAULT_PORT + 5)) {
            val created = runCatching {
                HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
            }.getOrNull() ?: continue
            created.executor = Executors.newFixedThreadPool(4)
            created.createContext("/spark_hub") { ex -> handle(ex, expectedToken, isAutomation = false) }
            created.createContext("/desktop_automation") { ex -> handle(ex, expectedToken, isAutomation = true) }
            created.start()
            server = created
            _runningPort.value = port
            return port
        }
        return null
    }

    @Synchronized
    fun stop() {
        runCatching { server?.stop(0) }
        server = null
        _runningPort.value = null
    }

    private fun handle(ex: HttpExchange, expectedToken: String, isAutomation: Boolean) {
        try {
            if (ex.requestMethod != "POST") {
                sendJson(ex, 405, """{"error":"method_not_allowed"}""")
                return
            }
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            val supplied = if (auth.startsWith("Bearer ")) auth.removePrefix("Bearer ").trim() else ""
            if (!MessageDigest.isEqual(expectedToken.toByteArray(), supplied.toByteArray())) {
                sendJson(ex, 401, """{"error":"unauthorized"}""")
                return
            }
            val raw = ex.requestBody.readNBytes(256 * 1024).toString(Charsets.UTF_8)
            val req = json.parseToJsonElement(raw).jsonObject
            val id = req["id"] ?: JsonNull
            val method = req["method"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val params = req["params"]?.jsonObject ?: buildJsonObject {}

            val result = when (method) {
                "initialize" -> buildJsonObject {
                    put("protocolVersion", "2024-11-05")
                    put("serverInfo", buildJsonObject {
                        put("name", if (isAutomation) DesktopAutomation.SERVER_NAME else DesktopSparkHub.SERVER_NAME)
                        put("version", "1.5.0")
                    })
                    put("capabilities", buildJsonObject { put("tools", buildJsonObject {}) })
                }
                "tools/list" -> buildJsonObject {
                    put("tools", if (isAutomation) DesktopAutomation.tools() else DesktopSparkHub.tools())
                }
                "tools/call" -> {
                    val toolName = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val toolArgs = params["arguments"]?.jsonObject ?: buildJsonObject {}
                    if (isAutomation) DesktopAutomation.call(toolName, toolArgs)
                    else DesktopSparkHub.call(toolName, toolArgs)
                }
                else -> {
                    val errResp = buildJsonObject {
                        put("jsonrpc", "2.0")
                        put("id", id)
                        put("error", buildJsonObject { put("code", -32601); put("message", "Method not found: $method") })
                    }
                    sendJson(ex, 200, errResp.toString())
                    return
                }
            }
            val resp = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", id)
                put("result", result)
            }
            sendJson(ex, 200, resp.toString())
        } catch (e: Exception) {
            sendJson(ex, 400, """{"error":"bad_request"}""")
        }
    }

    private fun sendJson(ex: HttpExchange, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.set("Content-Type", "application/json")
        ex.responseHeaders.set("X-Content-Type-Options", "nosniff")
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}
