package space.nbtca.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.util.Log
import android.webkit.WebView
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.domerrors.DataError
import androidx.credentials.exceptions.domerrors.SecurityError
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.publickeycredential.GetPublicKeyCredentialDomException
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import space.nbtca.app.core.auth.LogtoAuth

/** Serve only the verification challenge from the top-level Logto page. */
internal fun WebView.installLogtoCredentialRequests(scope: CoroutineScope): () -> Unit {
    val activity = generateSequence(context as Context?) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().firstOrNull() ?: return {}
    val manager = CredentialManager.create(activity)
    val rp = requireNotNull(Uri.parse(LogtoAuth.ENDPOINT).host)
    var currentId: String? = null
    var currentJob: Job? = null
    fun cancel() {
        currentId = null
        currentJob?.cancel()
        currentJob = null
    }
    fun reply(channel: JavaScriptReplyProxy, id: String, key: String, value: String) {
        channel.postMessage(JSONObject().put("id", id).put(key, value).toString())
    }
    WebViewCompat.addWebMessageListener(this, "NbtcaCredential", setOf(LogtoAuth.ENDPOINT)) {
        _, message, origin, mainFrame, channel ->
        if (!mainFrame || origin.scheme != "https" || origin.host != rp ||
            (origin.port != -1 && origin.port != 443) || message.type != WebMessageCompat.TYPE_STRING) {
            return@addWebMessageListener
        }
        val packet = runCatching { JSONObject(message.data ?: "") }.getOrNull() ?: return@addWebMessageListener
        val id = packet.optString("id")
        if (id.isEmpty() || id.length > 64) return@addWebMessageListener
        if (packet.optString("op") == "cancel") {
            if (id == currentId) cancel()
            return@addWebMessageListener
        }
        val options = packet.optJSONObject("options")
        if (packet.optString("op") != "get" || options == null || options.optString("rpId", rp) != rp) {
            reply(channel, id, "error", "SecurityError")
            return@addWebMessageListener
        }
        if (currentId != null) {
            reply(channel, id, "error", "InvalidStateError")
            return@addWebMessageListener
        }
        options.put("rpId", rp)
        currentId = id
        currentJob = scope.launch {
            try {
                val request = GetCredentialRequest(listOf(GetPublicKeyCredentialOption(options.toString())))
                Log.i("LogtoPasskey", "Requesting Android credential selector")
                val credential = manager.getCredential(activity, request).credential as? PublicKeyCredential
                if (currentId == id) {
                    if (credential == null) reply(channel, id, "error", "NotSupportedError")
                    else reply(channel, id, "response", credential.authenticationResponseJson)
                }
            } catch (error: GetCredentialException) {
                // Log only the platform exception class; messages can contain credential data.
                Log.i("LogtoPasskey", "Credential Manager: ${error.javaClass.simpleName}")
                val name = when (error) {
                    is GetCredentialCancellationException, is NoCredentialException -> "NotAllowedError"
                    is GetPublicKeyCredentialDomException -> when (error.domError) {
                        is DataError -> "DataError"
                        is SecurityError -> "SecurityError"
                        else -> "OperationError"
                    }
                    else -> "OperationError"
                }
                if (currentId == id) reply(channel, id, "error", name)
            } catch (_: IllegalArgumentException) {
                if (currentId == id) reply(channel, id, "error", "DataError")
            } finally {
                if (currentId == id) currentId = null
            }
        }
    }
    return ::cancel
}
