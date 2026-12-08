package ru.boostyatv.client


import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress

@Composable
internal fun TvQrLoginScreen(
    api: BoostyApi,
    onSignedIn: () -> Unit,
    onSwitchToPhone: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = BoostyTheme.palette
    var sessionSeed by remember { mutableIntStateOf(0) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusError by remember { mutableStateOf<String?>(null) }
    val phoneButtonFocus = remember { FocusRequester() }

    DisposableEffect(sessionSeed) {
        val activity = context as? Activity
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        qrBitmap = null
        statusError = null

        val local = localNetworkAddress(context)
        var receiver: TvPairing.Receiver? = null
        var worker: Thread? = null

        if (local == null) {
            statusError = resources.getString(R.string.login_pair_tv_not_connected)
        } else {
            try {
                receiver = TvPairing.Receiver(local, object : TvPairing.Handler {
                    private var pending: BoostyApi.Challenge? = null

                    override fun handle(action: String, input: JSONObject): JSONObject {
                        if (api.hasSession()) {
                            throw BoostyApi.Problem(R.string.login_pair_already_connected)
                        }
                        when (action) {
                            "send" -> {
                                val phone = input.getString("phone")
                                if (!phone.matches(Regex("\\+[1-9][0-9]{6,14}"))) {
                                    throw BoostyApi.Problem(R.string.login_pair_invalid_phone_format)
                                }
                                val sent = api.sendCode(phone)
                                pending = sent
                                return JSONObject().put("transport", sent.transport())
                            }
                            "confirm" -> {
                                val active = pending ?: throw BoostyApi.Problem(R.string.login_pair_request_code_first)
                                val code = input.getString("code")
                                if (!code.matches(Regex("[0-9]{6}"))) {
                                    throw BoostyApi.Problem(R.string.login_pair_invalid_code_format)
                                }
                                api.confirm(active, code)
                            }
                            "web" -> api.importWebSession(
                                WebSession(
                                    input.getString("access"),
                                    input.getString("refresh"),
                                    input.getLong("expiry"),
                                    input.getString("device"),
                                )
                            )
                            "access" -> api.importSharedAccess(
                                BoostyApi.AccessSession(
                                    input.getString("access"),
                                    input.getLong("expiry"),
                                    input.getString("device"),
                                )
                            )
                            else -> throw BoostyApi.Problem(R.string.login_pair_unknown_method)
                        }
                        return JSONObject()
                    }
                }, resources)

                qrBitmap = renderQrBitmap(receiver.invitation(), 480)
                val activeReceiver = receiver
                worker = AppExecutors.thread("boosty-tv-pair") {
                    val connected = activeReceiver.await()
                    activity?.runOnUiThread {
                        if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
                        if (connected) {
                            onSignedIn()
                        } else {
                            statusError = resources.getString(R.string.login_pair_qr_expired)
                            qrBitmap = null
                        }
                    }
                }
                worker.start()
            } catch (e: Exception) {
                Log.w("BoostyATV", "Pairing receiver failed to start", e)
                receiver?.close()
                receiver = null
                statusError = resources.getString(R.string.login_pair_cannot_open)
            }
        }

        onDispose {
            worker?.interrupt()
            runCatching { receiver?.close() }
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(Unit) {
        runCatching { phoneButtonFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 56.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.widthIn(max = 1040.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1.15f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.app_icon),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(ControlShape),
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.accent,
                    )
                }

                Text(
                    text = stringResource(R.string.login_tv_qr_headline),
                    style = MaterialTheme.typography.displaySmall,
                    color = palette.ink,
                )

                Text(
                    text = stringResource(R.string.login_pair_instruction),
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.muted,
                )

                Spacer(Modifier.height(6.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (statusError != null) {
                        BoostyButton(
                            text = stringResource(R.string.login_tv_qr_refresh),
                            iconRes = R.drawable.ic_refresh,
                            primary = true,
                            onClick = { sessionSeed++ },
                        )
                    }
                    BoostyButton(
                        text = stringResource(R.string.login_tv_use_phone_number),
                        primary = statusError == null,
                        onClick = onSwitchToPhone,
                        modifier = Modifier.focusRequester(phoneButtonFocus),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(SheetShape)
                    .background(palette.surface)
                    .border(1.dp, palette.hairline, SheetShape)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = qrBitmap
                if (bmp != null) {
                    Box(
                        modifier = Modifier
                            .size(252.dp)
                            .clip(CardShape)
                            .background(Color.White)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = remember(bmp) { bmp.asImageBitmap() },
                            contentDescription = stringResource(R.string.login_pair_qr_description),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.size(252.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (statusError != null) {
                            Text(
                                text = statusError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.accent,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            ShimmerBox(modifier = Modifier.size(220.dp), shape = CardShape)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvNumericKeypad(
    confirming: Boolean,
    firstFocus: FocusRequester,
    onKey: (String) -> Unit,
) {
    val palette = BoostyTheme.palette
    val deleteDesc = stringResource(R.string.login_keypad_delete)
    val rows = remember {
        listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("+", "0", "⌫"),
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEachIndexed { rowIdx, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                row.forEachIndexed { colIdx, key ->
                    val hidden = confirming && key == "+"
                    if (hidden) {
                        Spacer(Modifier.weight(1f).height(40.dp))
                    } else {
                        var focused by remember { mutableStateOf(false) }
                        val bg by animateColorAsState(
                            targetValue = if (focused) palette.surfaceFocused else palette.surfaceElevated,
                            animationSpec = tween(120),
                            label = "keyBg",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .then(if (rowIdx == 0 && colIdx == 0) Modifier.focusRequester(firstFocus) else Modifier)
                                .clip(ControlShape)
                                .background(bg)
                                .border(
                                    width = if (focused) 2.dp else 1.dp,
                                    color = if (focused) palette.focusRing else palette.hairline,
                                    shape = ControlShape,
                                )
                                .onFocusChanged { focused = it.isFocused }
                                .semantics {
                                    if (key == "⌫") contentDescription = deleteDesc
                                }
                                .clickable(role = Role.Button) { onKey(key) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = key,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (focused) palette.accent else palette.ink,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun renderQrBitmap(content: String, sizePx: Int): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val pixels = IntArray(sizePx * sizePx)
    for (y in 0 until sizePx) {
        val offset = y * sizePx
        for (x in 0 until sizePx) {
            pixels[offset + x] = if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE
        }
    }
    return Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
}

@Suppress("DEPRECATION")
private fun localNetworkAddress(context: Context): InetAddress? {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
    val candidates = buildList {
        manager.activeNetwork?.let(::add)
        manager.allNetworks.forEach { if (it !in this) add(it) }
    }
    for (candidate in candidates) {
        val capabilities = manager.getNetworkCapabilities(candidate) ?: continue
        val properties = manager.getLinkProperties(candidate) ?: continue
        val localTransport = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!localTransport) continue
        for (link in properties.linkAddresses) {
            val address = link.address
            if (address is Inet4Address && address.isSiteLocalAddress) return address
        }
    }
    return null
}
