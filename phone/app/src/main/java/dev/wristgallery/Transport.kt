package dev.wristgallery

import android.app.Application
import android.content.pm.PackageManager
import com.huawei.hmf.tasks.Task
import com.huawei.wearengine.HiWear
import com.huawei.wearengine.WearEngineException
import com.huawei.wearengine.auth.AuthCallback
import com.huawei.wearengine.auth.Permission
import com.huawei.wearengine.device.Device
import com.huawei.wearengine.p2p.Message
import com.huawei.wearengine.p2p.Receiver
import com.huawei.wearengine.p2p.SendCallback
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import java.io.File

internal class TransferError(val text: Int) : Exception()

private suspend fun <T> Task<T>.resultAsync(): T {
    val result = CompletableDeferred<T>()
    addOnSuccessListener { result.complete(it) }
    addOnFailureListener { result.completeExceptionally(it) }
    return result.await()
}

internal fun healthVersion(context: Application): String? = try {
    context.packageManager.getPackageInfo("com.huawei.health", 0).versionName.orEmpty()
} catch (_: PackageManager.NameNotFoundException) {
    null
}

internal suspend fun connectedWatch(context: Application, onStage: (Int) -> Unit = {}): Device {
    if (healthVersion(context) == null) throw TransferError(R.string.no_health)
    onStage(R.string.step_permission)
    val auth = HiWear.getAuthClient(context)
    val permission = Permission.DEVICE_MANAGER
    val granted = try {
        auth.checkPermission(permission).resultAsync()
    } catch (e: WearEngineException) {
        // Check the same scope via the documented batch query only on an
        // internal SDK error. Never turn a failed check into permission.
        if (e.errorCode != 12) throw e
        onStage(R.string.step_permission_batch)
        auth.checkPermissions(arrayOf(permission)).resultAsync().singleOrNull() ?: throw e
    }
    if (!granted) {
        onStage(R.string.step_access)
        val accepted = CompletableDeferred<Boolean>()
        auth.requestPermission(object : AuthCallback {
            override fun onOk(grants: Array<Permission>) {
                accepted.complete(grants.any { it.name == permission.name })
            }
            override fun onCancel() { accepted.complete(false) }
        }, permission).addOnFailureListener { accepted.completeExceptionally(it) }
        if (!accepted.await()) throw TransferError(R.string.auth)
    }
    onStage(R.string.step_devices)
    val devices = HiWear.getDeviceClient(context).bondedDevices.resultAsync()
    onStage(R.string.step_watch)
    if (devices.isEmpty()) throw TransferError(R.string.no_paired)
    val watches = devices.filter { device ->
        listOf(device.name, device.model).any { value ->
            value.orEmpty().filter(Char::isLetterOrDigit).contains("GT7Pro", true)
        }
    }
    if (watches.isEmpty()) throw TransferError(R.string.unknown_model)
    val connected = watches.filter { it.isConnected }
    if (connected.isEmpty()) throw TransferError(R.string.disconnected)
    return connected.singleOrNull() ?: throw TransferError(R.string.no_device)
}

// The probe sends one explicitly selected pair. No background retries or bulk sync.
internal class Probe(private val app: Application, private val progress: (Int) -> Unit) {
    private val session = guid()
    private val batch = guid()
    private val inbox = Channel<JSONObject>(12)
    private val peer = HiWear.getP2pClient(app)
    private lateinit var watch: Device
    private var batchOpen = false

    private val receiver = Receiver { msg ->
        val bytes = msg.data ?: return@Receiver
        if (bytes.size !in 1..1024) return@Receiver
        val packet = runCatching { JSONObject(bytes.toString(Charsets.UTF_8)) }.getOrNull()
        if (packet?.optString("sessionId") == session && packet.optInt("protocol") == 1) inbox.trySend(packet)
    }

    private fun envelope(type: String, data: JSONObject) = JSONObject()
        .put("protocol", 1).put("sessionId", session).put("messageId", guid())
        .put("type", type).put("payload", data)

    private suspend fun send(message: Message) {
        val sent = CompletableDeferred<Int>()
        peer.send(watch, message, object : SendCallback {
            override fun onSendResult(code: Int) { sent.complete(code) }
            override fun onSendProgress(progress: Long) = Unit
        }).addOnFailureListener { sent.completeExceptionally(it) }
        if (sent.await() != 207) throw TransferError(R.string.transport)
    }

    private suspend fun request(type: String, data: JSONObject, expected: String? = null): JSONObject {
        val packet = envelope(type, data)
        val bytes = packet.toString().toByteArray()
        require(bytes.size <= 1024)
        send(Message.Builder().setPayload(bytes).build())
        if (expected == null) return JSONObject()
        while (true) {
            val reply = inbox.receive()
            val body = reply.optJSONObject("payload") ?: continue
            if (reply.optString("type") == "CANCEL_BATCH") throw TransferError(R.string.stopped)
            if (reply.optString("type") == "ERROR") throw TransferError(when (body.optString("code")) {
                "FILE_MISMATCH" -> R.string.mismatch
                "STORAGE_FULL" -> R.string.storage
                "UNSUPPORTED_VERSION", "UNSUPPORTED_MESSAGE" -> R.string.incompatible
                else -> R.string.transport
            })
            if (body.optString("replyTo") != packet.getString("messageId")) continue
            if (reply.optString("type") != expected) throw TransferError(R.string.incompatible)
            return body
        }
    }

    suspend fun run(files: PairFiles) {
        if (BuildConfig.WATCH_SHA256.isEmpty()) throw TransferError(R.string.config)
        watch = connectedWatch(app)
        peer.setPeerPkgName(BuildConfig.APPLICATION_ID + ".watch")
        peer.setPeerFingerPrint(BuildConfig.WATCH_SHA256)
        val attempt = guid().replace("-", "")
        val staged = mutableListOf<File>()
        fun batchData() = JSONObject().put("batchId", batch)
        fun photoData() = batchData().put("photoId", files.photoId).put("transferId", attempt)
        try {
            peer.registerReceiver(watch, receiver).resultAsync()
            val caps = request("HELLO", JSONObject().put("appVersion", BuildConfig.VERSION_NAME)
                .put("minProtocol", 1).put("maxProtocol", 1), "HELLO_ACK")
            if (!caps.optBoolean("ready") || caps.optInt("protocol") != 1) throw TransferError(R.string.incompatible)
            if (files.display.file.length() > caps.getLong("maxDisplayBytes") ||
                files.thumbnail.file.length() > caps.getLong("maxThumbnailBytes")) throw TransferError(R.string.limit)
            val state = request("STATE_QUERY", JSONObject().put("cursor", JSONObject.NULL).put("limit", 1), "STATE_REPLY")
            require(state.has("nextCursor") && state.isNull("nextCursor"))
            val prior = state.getJSONArray("entries").optJSONObject(0)
            if (prior != null && prior.optString("photoId") == files.photoId &&
                prior.optString("sha256") == files.display.digest && prior.optLong("totalBytes") == files.size) return
            val begin = request("BATCH_BEGIN", batchData().put("count", 1).put("totalBytes", files.size), "BATCH_BEGIN_ACK")
            require(begin.optBoolean("ready") && begin.optString("batchId") == batch)
            batchOpen = true
            request("PHOTO_BEGIN", photoData().put("position", 0)
                .put("display", files.display.json()).put("thumbnail", files.thumbnail.json()))
            for ((part, jpeg) in listOf("d" to files.display, "t" to files.thumbnail)) {
                progress(if (part == "d") R.string.display else R.string.thumbnail)
                val target = File(jpeg.file.parentFile, "$part$attempt.jpg")
                staged.add(target)
                withContext(Dispatchers.IO) { jpeg.file.copyTo(target) }
                send(Message.Builder().setPayload(target).build())
            }
            progress(R.string.checking)
            val ack = request("PHOTO_COMMIT", photoData(), "PHOTO_ACK")
            require(ack.getString("batchId") == batch && ack.getString("photoId") == files.photoId &&
                ack.getString("transferId") == attempt && ack.getString("status") in setOf("STORED","ALREADY_PRESENT","REPLACED"))
            val end = request("BATCH_END", batchData(), "BATCH_END_ACK")
            require(end.optString("batchId") == batch &&
                end.getInt("stored") + end.getInt("replaced") + end.getInt("alreadyPresent") == 1)
            batchOpen = false
        } finally {
            if (batchOpen) withContext(NonCancellable) {
                withTimeoutOrNull(2500) { runCatching { request("CANCEL_BATCH", batchData()) } }
            }
            runCatching { peer.unregisterReceiver(receiver) }
            inbox.close()
            staged.forEach { it.delete() }
        }
    }
}
