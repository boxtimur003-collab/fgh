package com.example.viewer3d

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var current: Uri? = null
    private var pending: Uri? = null
    private var ready = false
    private val exts = setOf("glb", "gltf", "obj", "fbx", "stl", "blend")

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::open) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .addPathHandler("/model/") {
                current?.let { WebResourceResponse("application/octet-stream", null, contentResolver.openInputStream(it)) }
            }.build()
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            addJavascriptInterface(object {
                @JavascriptInterface fun pick() = runOnUiThread { picker.launch(arrayOf("*/*")) }
                @JavascriptInterface fun models(): String = (assets.list("models") ?: emptyArray()).joinToString("|")
                @JavascriptInterface fun hasAccess(): Boolean = access()
                @JavascriptInterface fun requestAccess() = runOnUiThread { askAccess() }
                @JavascriptInterface fun select(path: String) { current = Uri.fromFile(File(path)) }
                @JavascriptInterface fun scan() {
                    Thread {
                        val json = scanFiles()
                        runOnUiThread { web.evaluateJavascript("onFiles(${JSONObject.quote(json)})", null) }
                    }.start()
                }
            }, "Android")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = loader.shouldInterceptRequest(r.url)
                override fun onPageFinished(v: WebView, url: String) { ready = true; pending?.let { open(it); pending = null } }
            }
            loadUrl("https://appassets.androidplatform.net/assets/index.html")
        }
        setContentView(web)
        intent?.data?.let { pending = it }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("onBack()") { if (it != "true") finish() }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (ready) web.evaluateJavascript("window.refresh && refresh()", null)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        web.evaluateJavascript("window.refresh && refresh()", null)
    }

    private fun access(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun askAccess() {
        if (Build.VERSION.SDK_INT >= 30)
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        else requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 1)
    }

    private fun scanFiles(): String {
        val root = Environment.getExternalStorageDirectory()
        val list = root.walkTopDown()
            .onEnter { d -> !(d.name.startsWith(".") || (d.parentFile == root && d.name == "Android")) }
            .onFail { _, _ -> }
            .filter { it.isFile && it.extension.lowercase() in exts }
            .take(5000).toList().sortedByDescending { it.lastModified() }
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("n", it.name).put("p", it.absolutePath).put("s", it.length()).put("d", it.parentFile?.name ?: ""))
        }
        return arr.toString()
    }

    private fun open(uri: Uri) {
        if (!ready) { pending = uri; return }
        current = uri
        var name = uri.lastPathSegment ?: "model"
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
        }
        web.evaluateJavascript("openModel(${JSONObject.quote(name)}, '/model/current?t=${System.nanoTime()}')", null)
    }
}
