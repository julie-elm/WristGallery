package dev.wristgallery

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.huawei.wearengine.WearEngineException
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

class MainActivity : ComponentActivity() {
    private val probe by viewModels<GalleryModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Gallery(probe) }
    }
}

class GalleryModel(application: Application) : AndroidViewModel(application) {
    internal var pair by mutableStateOf<PairFiles?>(null)
        private set
    var status by mutableIntStateOf(R.string.start)
        private set
    var busy by mutableStateOf(false)
        private set
    private var job: Job? = null
    var health by mutableStateOf<String?>(null)
        private set
    var connection by mutableIntStateOf(0)
        private set
    var engineError by mutableStateOf<Int?>(null)
        private set
    var checkStage by mutableIntStateOf(0)
        private set
    private var checkJob: Job? = null

    fun openCheck() {
        if (busy) return
        health = healthVersion(getApplication())
        checkStage = 0
        engineError = null
        connection = if (health == null) R.string.no_health else R.string.check_intro
    }

    fun checkConnection() {
        if (busy || checkJob?.isActive == true) return
        connection = R.string.busy
        checkStage = 0
        engineError = null
        checkJob = viewModelScope.launch {
            connection = try {
                withTimeout(60_000) { connectedWatch(getApplication()) { checkStage = it } }
                R.string.connected
            } catch (_: TimeoutCancellationException) { R.string.check_timeout }
            catch (e: CancellationException) { throw e }
            catch (e: TransferError) { e.text }
            catch (e: WearEngineException) {
                engineError = e.errorCode
                when (e.errorCode) {
                    2 -> R.string.no_health
                    3 -> R.string.health_sign_in
                    4 -> R.string.no_paired
                    7 -> R.string.health_consent
                    8 -> R.string.engine_scope
                    9 -> R.string.auth
                    12 -> R.string.engine_internal
                    14 -> R.string.health_update
                    15 -> R.string.health_start
                    16 -> R.string.disconnected
                    19 -> R.string.check_timeout
                    else -> R.string.engine_unavailable
                }
            }
            catch (_: Exception) { R.string.engine_unavailable }
        }
    }

    fun closeCheck() {
        checkJob?.cancel()
        connection = 0
    }

    fun choose(uri: Uri?) {
        if (busy) return
        busy = true
        status = R.string.loading
        job = viewModelScope.launch {
            try {
                val old = pair
                val next = withContext(Dispatchers.IO) {
                    // Keep the active files until a new preview has been accepted.
                    File(getApplication<Application>().noBackupFilesDir, "pair").listFiles()?.forEach {
                        if (it != old?.display?.file && it != old?.thumbnail?.file &&
                            it.name.matches(Regex("[dt][0-9a-f]{32}\\.jpg"))) it.delete()
                    }
                    prepare(getApplication(), uri)
                }
                pair?.clear()
                pair = next
                status = R.string.ready
            } catch (e: CancellationException) {
                status = R.string.stopped
                throw e
            } catch (_: Exception) { status = R.string.invalid }
            finally { busy = false }
        }
    }

    fun send() {
        val files = pair ?: return
        if (busy) return
        busy = true
        status = R.string.busy
        job = viewModelScope.launch {
            try {
                // A manual probe watchdog, not the production Bluetooth timeout.
                withTimeout(120_000L) { Probe(getApplication()) { status = it }.run(files) }
                status = R.string.done
            } catch (_: TimeoutCancellationException) { status = R.string.timeout }
            catch (e: CancellationException) { status = R.string.stopped; throw e }
            catch (e: TransferError) { status = e.text }
            catch (_: Exception) { status = R.string.transport }
            finally { busy = false }
        }
    }

    fun stop() { job?.cancel() }
    override fun onCleared() { job?.cancel(); pair?.clear() }
}

@Composable
private fun Gallery(model: GalleryModel) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) model.choose(uri)
    }
    val mint = Color(0xff9aebcb)
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, onPrimary = Color(0xff12352f),
        background = Color(0xff101816), onBackground = Color(0xfff1f8f5))) {
        if (model.connection != 0) AlertDialog(
            onDismissRequest = model::closeCheck,
            title = { Text(stringResource(R.string.check_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${Build.MODEL}  ·  Android ${Build.VERSION.RELEASE}")
                    model.health?.let { Text("Huawei Health $it", color = mint) }
                    if (model.checkStage != 0 && model.connection != R.string.connected) {
                        Text(stringResource(model.checkStage), fontWeight = FontWeight.SemiBold)
                    }
                    Text(stringResource(model.connection))
                    model.engineError?.let { Text(stringResource(R.string.sdk_code, it)) }
                    if (model.connection == R.string.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                if (model.health != null && model.connection != R.string.busy) {
                    TextButton(onClick = model::checkConnection) { Text(stringResource(R.string.check_now)) }
                }
            },
            dismissButton = {
                TextButton(onClick = model::closeCheck) { Text(stringResource(R.string.close)) }
            }
        )
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("WristGallery", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.subtitle), color = mint)
                val data = model.pair
                BoxWithConstraints(
                    Modifier.widthIn(max = 286.dp).fillMaxWidth().aspectRatio(1f)
                        .clip(CircleShape).background(Color.Black).border(2.dp, Color(0xff3f5e54), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (data == null) {
                        Text(stringResource(R.string.local), color = Color(0xffabc8bc))
                    } else {
                        val w = data.preview.width.toFloat()
                        val h = data.preview.height.toFloat()
                        val k = min(1f, 450f / hypot(w, h))
                        Image(data.preview.asImageBitmap(), stringResource(R.string.photo),
                            Modifier.size(maxWidth * (floor(w * k) / 466), maxHeight * (floor(h * k) / 466)))
                    }
                }
                if (data != null) Text(stringResource(R.string.summary, data.display.width, data.display.height,
                    (data.size + 1023) / 1024), color = mint)
                val needsCert = BuildConfig.WATCH_SHA256.isEmpty()
                val message = if (model.status == R.string.ready && needsCert) R.string.config else model.status
                Text(stringResource(message), textAlign = TextAlign.Center)
                if (model.busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = model::stop) { Text(stringResource(R.string.stop)) }
                } else {
                    Button(modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), onClick = {
                        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    }) { Text(stringResource(R.string.pick)) }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { model.choose(null) }) {
                        Text(stringResource(R.string.test))
                    }
                    if (data != null && !needsCert) Button(modifier = Modifier.fillMaxWidth(), onClick = model::send) {
                        Text(stringResource(R.string.send))
                    }
                    TextButton(onClick = model::openCheck) { Text(stringResource(R.string.check_title)) }
                }
            }
        }
    }
}
