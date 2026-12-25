package com.aroet.aroscan.core.fax

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.aroet.aroscan.core.pdf.PdfEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

class FaxClient(private val context: Context) {
    private val preferences = context.getSharedPreferences("fax_gateway", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey("aro_fax_gateway", null) as? SecretKey
        if (existing != null) return existing
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("aro_fax_gateway", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun server(): String = preferences.getString("server", "").orEmpty()
    private fun validate(server: String): URL {
        val url = URL(server)
        require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null && url.query == null && url.ref == null) { "Enter your gateway's HTTPS URL." }
        return url
    }
    fun configure(server: String, token: String) {
        validate(server)
        require(token.length >= 32) { "Use the access token issued by your gateway administrator." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        preferences.edit().putString("server", server.trimEnd('/')).putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("token", Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
    }
    fun configured(): Boolean = server().isNotBlank() && preferences.contains("token")
    private fun token(): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(preferences.getString("iv", ""), Base64.NO_WRAP)))
        }
        return cipher.doFinal(Base64.decode(preferences.getString("token", ""), Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }
    fun forget() { preferences.edit().clear().apply() }

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val base = validate(server()).toString().trimEnd('/')
        val connection = URL(base + path).openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20000; connection.readTimeout = 70000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", "Bearer " + token())
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                val bytes = body.toString().toByteArray()
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { source ->
                val bytes = source.readBytesLimited(1024 * 1024)
                JSONObject(bytes.toString(Charsets.UTF_8))
            } ?: JSONObject()
            check(status in 200..299) { response.optString("error", "The fax gateway returned HTTP " + status) }
            return response
        } finally { connection.disconnect() }
    }

    suspend fun send(uri: Uri, recipient: String, requestId: String): JSONObject = withContext(Dispatchers.IO) {
        require(Regex("\\+[1-9][0-9]{7,14}").matches(recipient)) { "Use an international fax number starting with + and the country code." }
        PdfEngine.read(context, uri) { require(it.numberOfPages in 1..200) { "Send a PDF containing 1 to 200 pages." } }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytesLimited(20 * 1024 * 1024) } ?: error("Could not read the PDF.")
        request("POST", "/v1/faxes", JSONObject().put("to", recipient).put("request_id", requestId).put("pdf_base64", Base64.encodeToString(bytes, Base64.NO_WRAP)))
    }
    suspend fun history(): List<JSONObject> = withContext(Dispatchers.IO) {
        val jobs = request("GET", "/v1/faxes").getJSONArray("jobs")
        (0 until jobs.length()).map { jobs.getJSONObject(it) }
    }
    suspend fun status(id: String): JSONObject = withContext(Dispatchers.IO) {
        require(runCatching { java.util.UUID.fromString(id).toString() == id }.getOrDefault(false))
        request("GET", "/v1/faxes/" + id)
    }
    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val result = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32768)
        var size = read(buffer)
        while (size >= 0) {
            require(result.size() + size <= limit) { "This file exceeds the upload limit." }
            result.write(buffer, 0, size); size = read(buffer)
        }
        return result.toByteArray()
    }
}
