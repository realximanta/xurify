package com.xurify.music.drive

import android.accounts.Account
import android.accounts.AccountManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.AccountPicker
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

internal sealed interface GoogleGrant {
    class Ready(val token: DriveToken) : GoogleGrant
    class Consent(val pendingIntent: PendingIntent) : GoogleGrant
}

internal class GoogleDriveAuthorization(context: Context) {
    private val client = Identity.getAuthorizationClient(context.applicationContext)
    private val scopes = listOf(Scope(DRIVE_SCOPE))

    fun accountPicker(): Intent = AccountPicker.newChooseAccountIntent(
        AccountPicker.AccountChooserOptions.Builder()
            .setAllowableAccountsTypes(listOf(GOOGLE_ACCOUNT_TYPE))
            .setAlwaysShowAccountPicker(true)
            .build(),
    )

    fun selectedEmail(result: Intent?): String? {
        if (result?.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE) != GOOGLE_ACCOUNT_TYPE) return null
        return result.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.takeIf(String::isNotBlank)
    }

    suspend fun request(email: String): GoogleGrant {
        val request = AuthorizationRequest.builder()
            .setAccount(Account(email, GOOGLE_ACCOUNT_TYPE))
            .setRequestedScopes(scopes)
            .setOptOutIncludingGrantedScopes(true)
            .build()
        val result = client.authorize(request).await()
        return if (result.hasResolution()) {
            GoogleGrant.Consent(result.pendingIntent ?: throw DriveFailure(DriveIssue.Authorization))
        } else GoogleGrant.Ready(readToken(result))
    }

    fun consentResult(data: Intent): DriveToken = readToken(client.getAuthorizationResultFromIntent(data))

    suspend fun clear(token: DriveToken) {
        client.clearToken(ClearTokenRequest.builder().setToken(token.value).build()).await()
    }

    suspend fun revoke(email: String) {
        client.revokeAccess(
            RevokeAccessRequest.builder().setAccount(Account(email, GOOGLE_ACCOUNT_TYPE)).setScopes(scopes).build(),
        ).await()
    }

    private fun readToken(result: AuthorizationResult): DriveToken {
        if (DRIVE_SCOPE !in result.grantedScopes) throw DriveFailure(DriveIssue.Authorization)
        val raw = result.accessToken?.takeIf(String::isNotBlank) ?: throw DriveFailure(DriveIssue.Authorization)
        return DriveToken(raw)
    }
}

private const val GOOGLE_ACCOUNT_TYPE = "com.google"
