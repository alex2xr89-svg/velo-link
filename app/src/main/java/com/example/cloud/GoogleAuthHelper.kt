package com.example.cloud

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Unwraps ContextWrapper chains (e.g., Compose AlertDialog / ModalBottomSheet ContextThemeWrapper)
 * to locate the host Activity required by Jetpack CredentialManager.
 */
tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

object GoogleAuthHelper {

    private const val TAG = "VeloAuth"

    fun currentUser(): FirebaseUser? = try {
        Firebase.auth.currentUser
    } catch (_: Exception) {
        null
    }

    /**
     * Silent auto sign-in using GetGoogleIdOption (one credential option per request).
     */
    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onAuthSuccess: (FirebaseUser) -> Unit,
        onUnauthenticated: () -> Unit
    ) {
        val existing = currentUser()
        if (existing != null) {
            onAuthSuccess(existing)
            return
        }
        val activity = context.findActivity() ?: run {
            onUnauthenticated()
            return
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onUnauthenticated()
            return
        }
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    val result = Firebase.auth
                        .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                        .await()
                    val user = result.user
                    if (user != null) onAuthSuccess(user) else onUnauthenticated()
                } else {
                    onUnauthenticated()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    /**
     * Interactive Google Sign-In using GetSignInWithGoogleOption exclusively (one option per request).
     */
    fun signInWithGoogle(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onAuthSuccess: (FirebaseUser) -> Unit,
        onAuthError: (String) -> Unit,
        onAuthCancelled: () -> Unit = {}
    ) {
        val activity = context.findActivity() ?: run {
            onAuthError("No se encontró una Activity para iniciar sesión con Google.")
            return
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id).trim()
        } catch (_: Exception) {
            onAuthError("Falta configuración de Google Sign-In (default_web_client_id).")
            return
        }
        if (clientId.isBlank()) {
            onAuthError("El ID de cliente web de Google (default_web_client_id) está vacío.")
            return
        }
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    val result = Firebase.auth
                        .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                        .await()
                    val user = result.user
                    if (user != null) {
                        onAuthSuccess(user)
                    } else {
                        onAuthError("No se obtuvo el usuario de Firebase tras autenticar.")
                    }
                } else {
                    onAuthError("Tipo de credencial inesperado: ${cred.type}")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
                val raw = e.message.orEmpty()
                val looksLikeConfigError = raw.contains("28444") ||
                    raw.contains("DEVELOPER_ERROR", ignoreCase = true) ||
                    raw.contains("developer", ignoreCase = true) ||
                    raw.contains("reauth", ignoreCase = true) ||
                    raw.contains("sha", ignoreCase = true) ||
                    raw.contains("10:")
                if (looksLikeConfigError) {
                    val sha1 = getAppSigningSha1(context)
                    val shaHint = if (sha1 != null) "\nSHA-1 de este APK: $sha1" else ""
                    onAuthError("Google rechazó la firma/configuración del APK ($raw).$shaHint\nVerifica que este SHA-1 coincida con el registrado en Firebase.")
                } else {
                    onAuthCancelled()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: androidx.credentials.exceptions.NoCredentialException) {
                Log.w(TAG, "No Google credential available: ${e.message}", e)
                val sha1 = getAppSigningSha1(context)
                val shaHint = if (sha1 != null) "\nSHA-1 de este APK: $sha1" else ""
                onAuthError("No hay cuentas de Google disponibles o Play Services rechazó la app (${e.localizedMessage ?: "NoCredential"}).$shaHint")
            } catch (e: androidx.credentials.exceptions.GetCredentialException) {
                Log.e(TAG, "CredentialManager error (${e.type}): ${e.message}", e)
                onAuthError("Error de Google Sign-In [${e.type}]: ${e.localizedMessage ?: e.message ?: "sin detalle"}")
            } catch (e: com.google.firebase.auth.FirebaseAuthException) {
                Log.e(TAG, "FirebaseAuth error (${e.errorCode}): ${e.message}", e)
                onAuthError("Error de Firebase Auth [${e.errorCode}]: ${e.localizedMessage ?: "sin detalle"}")
            } catch (e: Exception) {
                Log.e(TAG, "Google Sign-In failed", e)
                onAuthError("Error al iniciar sesión: ${e.javaClass.simpleName} · ${e.localizedMessage ?: "sin detalle"}")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getAppSigningSha1(context: Context): String? {
        return try {
            val pm = context.packageManager
            val certBytes = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
                )
                info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                val info = pm.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.GET_SIGNATURES
                )
                info.signatures?.firstOrNull()?.toByteArray()
            } ?: return null
            val digest = java.security.MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Clears Credential Manager state and signs out of Firebase Auth inside NonCancellable.
     */
    fun signOut(
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        beforeSignOut: suspend () -> Unit = {},
        onComplete: () -> Unit = {}
    ) {
        scope.launch {
            withContext(NonCancellable) {
                try {
                    beforeSignOut()
                } catch (e: Exception) {
                    Log.w(TAG, "Cleanup before sign-out failed: ${e.message}")
                }
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to clear credential state: ${e.message}")
                } finally {
                    try {
                        Firebase.auth.signOut()
                    } catch (_: Exception) {
                    }
                    onComplete()
                }
            }
        }
    }
}
