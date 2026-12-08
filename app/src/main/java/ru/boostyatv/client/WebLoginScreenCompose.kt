package ru.boostyatv.client


import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun WebLoginScreenView(
    target: TvPairing.Sender?,
    backend: LoginBackend,
    onBack: () -> Unit,
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = BoostyTheme.palette
    var address by remember { mutableStateOf(resources.getString(R.string.login_web_title)) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<BoostyWebLogin?>(null) }

    fun finishSession(session: WebSession) {
        if (backend.busy) return
        errorText = null
        backend.finishWebLogin(
            session = session,
            pairSender = target,
            onSuccess = {
                webViewRef?.close(true)
                webViewRef = null
                if (target != null) {
                    Toast.makeText(context, resources.getString(R.string.login_pair_connected), Toast.LENGTH_SHORT).show()
                }
                onFinished()
            },
            onError = { errorText = it },
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.close(true)
            webViewRef = null
        }
    }

    BackHandler {
        if (webViewRef?.closePopup() != true) onBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        ScreenToolbar(
            title = address,
            showBack = true,
            onBack = {
                if (webViewRef?.closePopup() != true) onBack()
            },
            actions = {
                BoostyButton(
                    text = stringResource(if (target == null) R.string.login_web_finish else R.string.login_web_transfer),
                    primary = true,
                    enabled = !backend.busy,
                    onClick = {
                        errorText = null
                        webViewRef?.readSession { session -> finishSession(session) }
                    },
                )
            },
        )
        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = palette.accent,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        AndroidView(
            factory = { ctx ->
                BoostyWebLogin(
                    ctx,
                    { host -> address = host },
                    { err -> errorText = err },
                ).also { browser ->
                    browser.onAuthorized { session ->
                        if (target == null) {
                            finishSession(session)
                        } else {
                            browser.closePopup()
                            errorText = ctx.getString(R.string.login_web_read_session)
                        }
                    }
                    webViewRef = browser
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
    }
}

@Composable
internal fun PairInvitationDialog(
    signedIn: Boolean,
    invitation: TvPairing.Sender,
    backend: LoginBackend,
    onDismiss: () -> Unit,
    onStartPhonePair: (TvPairing.Sender) -> Unit,
    onStartSocialPair: (TvPairing.Sender) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var confirmTransfer by remember { mutableStateOf(false) }
    var transferError by remember { mutableStateOf<String?>(null) }

    if (confirmTransfer) {
        BoostyConfirmDialog(
            title = stringResource(R.string.login_pair_confirm_title),
            message = stringResource(R.string.login_pair_confirm_message),
            confirmLabel = stringResource(R.string.login_pair_confirm_grant),
            errorText = transferError,
            busy = backend.busy,
            onConfirm = {
                transferError = null
                backend.transferCurrentAccess(
                    invitation = invitation,
                    onSuccess = {
                        Toast.makeText(context, resources.getString(R.string.login_pair_connected), Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                    onError = { err -> transferError = err },
                )
            },
            onDismiss = onDismiss,
        )
    } else {
        BoostyOverlaySheet(
            title = stringResource(R.string.login_pair_title),
            onDismiss = onDismiss,
        ) {
            if (signedIn) {
                BoostySheetOption(
                    label = stringResource(R.string.login_pair_transfer_current),
                    iconRes = R.drawable.ic_tv,
                    onClick = { confirmTransfer = true },
                )
            }
            BoostySheetOption(
                label = stringResource(R.string.login_pair_by_phone),
                iconRes = R.drawable.ic_person,
                onClick = {
                    onDismiss()
                    onStartPhonePair(invitation)
                },
            )
            BoostySheetOption(
                label = stringResource(R.string.login_pair_via_social),
                iconRes = R.drawable.ic_qr,
                onClick = {
                    onDismiss()
                    onStartSocialPair(invitation)
                },
            )
        }
    }
}

