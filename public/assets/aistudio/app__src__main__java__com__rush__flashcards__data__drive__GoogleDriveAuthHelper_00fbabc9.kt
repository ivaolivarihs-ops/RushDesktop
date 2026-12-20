package com.rush.flashcards.data.drive

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

sealed class TokenResult {
    data class Success(val token: String, val accountName: String) : TokenResult()
    data class NeedsUserConsent(val intent: Intent, val accountName: String) : TokenResult()
    data class Error(
        val message: String,
        val needsAccountSelection: Boolean = false,
        val isUnregisteredApiConsole: Boolean = false
    ) : TokenResult()
}

class GoogleDriveAuthHelper(private val context: Context) {

    companion object {
        const val DRIVE_AUTH_TOKEN_TYPE = "oauth2:https://www.googleapis.com/auth/drive"
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }

    fun getPackageName(): String = context.packageName

    fun getSigningSha1(): String? {
        return runCatching {
            val pm = context.packageManager
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signers = info.signingInfo?.apkContentsSigners
                signers?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            }
            certBytes?.let { bytes ->
                val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
                digest.joinToString(":") { "%02X".format(it) }
            }
        }.getOrNull()
    }

    fun createChooseAccountIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf(GOOGLE_ACCOUNT_TYPE),
                null,
                null,
                null,
                null
            )
        } else {
            @Suppress("DEPRECATION")
            AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf(GOOGLE_ACCOUNT_TYPE),
                false,
                null,
                null,
                null,
                null
            )
        }
    }

    fun acquireToken(preferredAccountName: String?): TokenResult {
        val am = AccountManager.get(context)
        val accounts = runCatching { am.getAccountsByType(GOOGLE_ACCOUNT_TYPE) }.getOrNull().orEmpty()
        val account: Account? = when {
            preferredAccountName != null -> accounts.firstOrNull { it.name.equals(preferredAccountName, ignoreCase = true) }
                ?: Account(preferredAccountName, GOOGLE_ACCOUNT_TYPE)
            accounts.size == 1 -> accounts.first()
            else -> null
        }

        if (account == null) {
            return TokenResult.Error(
                message = "Select a Google account to connect Google Drive.",
                needsAccountSelection = true
            )
        }

        return try {
            @Suppress("DEPRECATION")
            val future = am.getAuthToken(account, DRIVE_AUTH_TOKEN_TYPE, null, false, null, null)
            val bundle = future.result
            val consentIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bundle.getParcelable(AccountManager.KEY_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                bundle.getParcelable(AccountManager.KEY_INTENT)
            }
            if (consentIntent != null) {
                TokenResult.NeedsUserConsent(consentIntent, account.name)
            } else {
                val token = bundle.getString(AccountManager.KEY_AUTHTOKEN)
                if (!token.isNullOrBlank()) {
                    TokenResult.Success(token, account.name)
                } else {
                    TokenResult.Error("Unable to obtain Google Drive access token.", needsAccountSelection = true)
                }
            }
        } catch (e: Exception) {
            val raw = e.localizedMessage.orEmpty()
            val isUnregistered = raw.contains("unregistered", ignoreCase = true) ||
                raw.contains("APIconsole", ignoreCase = true) ||
                raw.contains("API_CONSOLE", ignoreCase = true)
            val friendly = if (isUnregistered) {
                "Google Cloud OAuth setup required for this APK (UNREGISTERED_ON_API_CONSOLE). See setup details below."
            } else {
                raw.ifBlank { "Google account authentication failed." }
            }
            TokenResult.Error(
                message = friendly,
                needsAccountSelection = false,
                isUnregisteredApiConsole = isUnregistered
            )
        }
    }

    fun invalidateToken(token: String) {
        runCatching {
            AccountManager.get(context).invalidateAuthToken(GOOGLE_ACCOUNT_TYPE, token)
        }
    }
}
