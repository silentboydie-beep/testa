package com.example.remotecam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    // Change this to the LAN IP of your computer/server.
    private val SERVER_BASE = "http://192.168.1.20:3000"
    private val deviceId by lazy {
        getPreferences(MODE_PRIVATE).getString("device_id", null)
            ?: UUID.randomUUID().toString().take(8).also {
                getPreferences(MODE_PRIVATE).edit().putString("device_id", it).apply()
            }
    }
    private lateinit var previewView: PreviewView
    private lateinit var status: TextView
    private lateinit var recordButton: Button
    private val client = OkHttpClient()
    private var socket: WebSocket? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var useFront = false

    private val permissions = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.CAMERA] == true) startCamera() else status.text = "Camera permission is required."
        connectSocket()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        if (permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            startCamera(); connectSocket()
        } else permissionLauncher.launch(permissions)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(20, 24, 20, 20)
            setBackgroundColor(android.graphics.Color.rgb(16,19,27))
        }
        root.addView(TextView(this).apply { text = "RemoteCam · Camera studio"; textSize = 21f; setTextColor(-1) })
        status = TextView(this).apply { text = "Waiting for permissions…"; textSize = 14f; setTextColor(0xFFD6A84F.toInt()); setPadding(0,12,0,12) }
        previewView = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        root.addView(status)
        root.addView(previewView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin=8; bottomMargin=12 })
        val controls = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
        controls.addView(Button(this).apply { text="Switch camera"; setOnClickListener { useFront=!useFront; startCamera() } }, LinearLayout.LayoutParams(0,-2,1f))
        recordButton = Button(this).apply { text="Start recording"; setOnClickListener { if(recording==null) startRecording() else stopRecording() } }
        controls.addView(recordButton, LinearLayout.LayoutParams(0,-2,1f)); root.addView(controls)
        root.addView(TextView(this).apply {
            text="Keep this screen open for remote control. Recording is visible and requires camera permission."
            textSize=12f; setTextColor(0xFFADB7C7.toInt()); setPadding(0,12,0,0)
        })
        setContentView(root)
    }

    private fun startCamera() {
        val future=ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider=future.get()
            val preview=androidx.camera.core.Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val selector=if(useFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val recorder=Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()
            videoCapture=VideoCapture.withOutput(recorder)
            try { provider.unbindAll(); provider.bindToLifecycle(this,selector,preview,videoCapture); status.text="Camera ready · ID: $deviceId" }
            catch(e:Exception){ status.text="Camera error: ${e.localizedMessage}" }
        },ContextCompat.getMainExecutor(this))
    }

    private fun connectSocket() {
        val wsUrl=SERVER_BASE.replaceFirst("http","ws")
        socket=client.newWebSocket(Request.Builder().url(wsUrl).build(),object:WebSocketListener(){
            override fun onOpen(webSocket:WebSocket,response:Response){ webSocket.send("{\"type\":\"register-device\",\"deviceId\":\"$deviceId\"}"); runOnUiThread{status.text="Connected · ID: $deviceId"} }
            override fun onMessage(webSocket:WebSocket,text:String){
                if(!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
                when {
                    text.contains("\"command\":\"start\"") -> runOnUiThread{ if(recording==null) startRecording() }
                    text.contains("\"command\":\"stop\"") -> runOnUiThread{ if(recording!=null) stopRecording() }
                }
            }
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){runOnUiThread{status.text="Server disconnected: ${t.localizedMessage}"}}
        })
    }

    private fun startRecording() {
        val capture=videoCapture ?: run { status.text="Camera is not ready."; return }
        val file=File(getExternalFilesDir(null),"RemoteCam-${System.currentTimeMillis()}.mp4")
        var pending=capture.output.prepareRecording(this,FileOutputOptions.Builder(file).build())
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) pending=pending.withAudioEnabled()
        recording=pending.start(ContextCompat.getMainExecutor(this)){ event ->
            when(event){
                is VideoRecordEvent.Start -> { recordButton.text="Stop recording"; status.text="● Recording · $deviceId" }
                is VideoRecordEvent.Finalize -> {
                    recording=null; recordButton.text="Start recording"
                    if(event.hasError()) status.text="Recording failed: ${event.error}"
                    else { status.text="Saved · uploading…"; uploadFile(file) }
                }
            }
        }
    }
    private fun stopRecording(){ recording?.stop(); status.text="Stopping recording…" }

    private fun uploadFile(file:File) {
        val body=MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("video",file.name,file.asRequestBody("video/mp4".toMediaType())).build()
        val req=Request.Builder().url("$SERVER_BASE/upload").post(body).build()
        client.newCall(req).enqueue(object:Callback{
            override fun onFailure(call:Call,e:java.io.IOException){runOnUiThread{status.text="Saved locally; upload failed."}}
            override fun onResponse(call:Call,response:Response){response.close();runOnUiThread{status.text=if(response.isSuccessful)"Upload complete." else "Upload failed; video remains on phone."}}
        })
    }
    override fun onDestroy(){ socket?.close(1000,"Activity closed"); super.onDestroy() }
}
