package ru.boostyatv.client


import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.util.Locale

internal interface LoginBackend {
    val api: BoostyApi
    val busy: Boolean

    fun sendCode(
        phone: String,
        pairSender: TvPairing.Sender?,
        onSuccess: (BoostyApi.Challenge) -> Unit,
        onError: (String) -> Unit,
    )

    fun confirmCode(
        challenge: BoostyApi.Challenge,
        code: String,
        pairSender: TvPairing.Sender?,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    )

    fun finishWebLogin(
        session: WebSession,
        pairSender: TvPairing.Sender?,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    )

    fun transferCurrentAccess(
        invitation: TvPairing.Sender,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    )
}

@Composable
internal fun LoginScreenView(
    backend: LoginBackend,
    pairSender: TvPairing.Sender?,
    onSignedIn: () -> Unit,
    onPairFinished: () -> Unit,
    onOpenWebLogin: (TvPairing.Sender?) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv
    val keyboard = LocalSoftwareKeyboardController.current

    // On Android TV, start directly on QR-code pairing!
    var tvPhoneMode by remember(isTv) { mutableStateOf(!isTv) }
    var challenge by remember(pairSender) { mutableStateOf<BoostyApi.Challenge?>(null) }
    var phoneInput by remember(pairSender) { mutableStateOf("") }
    var codeInput by remember(challenge) { mutableStateOf("") }
    var errorText by remember(challenge, tvPhoneMode) { mutableStateOf<String?>(null) }
    var resendAfter by remember { mutableLongStateOf(0L) }
    var showCountryPicker by remember { mutableStateOf(false) }

    val countries = remember(context) { PhoneCountry.load(context) }
    var selectedCountry by remember(context, countries) {
        val prefs = context.getSharedPreferences("login_prefs", Context.MODE_PRIVATE)
        val region = prefs.getString("phone_region", Locale.getDefault().country)
        mutableStateOf(countries.firstOrNull { it.region() == region } ?: PhoneCountry.RUSSIA)
    }

    if (isTv && !tvPhoneMode && pairSender == null) {
        TvQrLoginScreen(
            api = backend.api,
            onSignedIn = onSignedIn,
            onSwitchToPhone = { tvPhoneMode = true },
        )
        return
    }

    val confirming = challenge != null
    BackHandler(enabled = confirming) {
        challenge = null
        codeInput = ""
        errorText = null
    }
    BackHandler(enabled = isTv && tvPhoneMode && !confirming && pairSender == null) {
        tvPhoneMode = false
        errorText = null
    }
    val displayedCountry = remember(phoneInput, selectedCountry, countries) {
        PhoneCountry.fromInternational(phoneInput, selectedCountry, countries)
    }

    fun submitForm() {
        if (backend.busy) return
        val activeChallenge = challenge
        if (activeChallenge != null) {
            val code = codeInput.trim()
            if (!code.matches(Regex("[0-9]{6}"))) {
                errorText = resources.getString(R.string.login_error_code_format)
                return
            }
            keyboard?.hide()
            errorText = null
            backend.confirmCode(
                challenge = activeChallenge,
                code = code,
                pairSender = pairSender,
                onSuccess = {
                    challenge = null
                    phoneInput = ""
                    codeInput = ""
                    if (pairSender != null) {
                        Toast.makeText(context, resources.getString(R.string.login_pair_connected), Toast.LENGTH_SHORT).show()
                        onPairFinished()
                    } else {
                        onSignedIn()
                    }
                },
                onError = { errorText = it },
            )
        } else {
            val normalized = selectedCountry.normalize(phoneInput)
            if (normalized.isEmpty()) {
                errorText = resources.getString(R.string.login_error_select_country)
                return
            }
            keyboard?.hide()
            errorText = null
            backend.sendCode(
                phone = normalized,
                pairSender = pairSender,
                onSuccess = { next ->
                    challenge = next
                    codeInput = ""
                    resendAfter = SystemClock.elapsedRealtime() + 60_000L
                },
                onError = { errorText = it },
            )
        }
    }

    val firstKeypadFocus = remember { FocusRequester() }
    LaunchedEffect(isTv, confirming) {
        if (isTv) runCatching { firstKeypadFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (isTv) 44.dp else 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        val introContent: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.app_icon),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(44.dp)
                            .clip(ControlShape),
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.accent,
                    )
                }
                Text(
                    text = when {
                        confirming -> stringResource(R.string.login_title_code)
                        pairSender != null -> stringResource(R.string.login_title_tv)
                        else -> stringResource(R.string.login_title_phone)
                    },
                    style = if (isTv) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineLarge,
                    color = palette.ink,
                )
                Text(
                    text = if (confirming) {
                        when (challenge?.transport()) {
                            "sms" -> stringResource(R.string.login_delivery_sms)
                            "telegram" -> stringResource(R.string.login_delivery_telegram)
                            else -> stringResource(R.string.login_delivery_default)
                        }
                    } else {
                        stringResource(R.string.login_hint_phone)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.muted,
                )
            }
        }

        val formContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SheetShape)
                    .background(palette.surface)
                    .border(1.dp, palette.hairline, SheetShape)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(if (confirming) R.string.login_label_code else R.string.login_label_phone),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                )

                if (confirming) {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { value ->
                            if (value.length <= 6) codeInput = value
                        },
                        singleLine = true,
                        readOnly = isTv,
                        placeholder = { Text(stringResource(R.string.login_hint_code), color = palette.muted) },
                        textStyle = MaterialTheme.typography.titleLarge.copy(color = palette.ink),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitForm() }),
                        shape = ControlShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.hairline,
                            focusedContainerColor = palette.background,
                            unfocusedContainerColor = palette.background,
                            cursorColor = palette.accent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val prefixText = stringResource(
                            R.string.login_country_prefix,
                            displayedCountry.flag(),
                            displayedCountry.prefix(),
                        )
                        val prefixDesc = stringResource(
                            R.string.login_country_code_desc,
                            displayedCountry.name(),
                            displayedCountry.prefix(),
                        )
                        BoostyButton(
                            text = prefixText,
                            primary = false,
                            onClick = {
                                keyboard?.hide()
                                showCountryPicker = true
                            },
                            modifier = Modifier.semantics { contentDescription = prefixDesc },
                        )
                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { value ->
                                if (value.length <= 24) phoneInput = value
                            },
                            singleLine = true,
                            readOnly = isTv,
                            placeholder = { Text(stringResource(R.string.login_hint_no_code), color = palette.muted) },
                            textStyle = MaterialTheme.typography.titleMedium.copy(color = palette.ink),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Phone,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { submitForm() }),
                            shape = ControlShape,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.accent,
                                unfocusedBorderColor = palette.hairline,
                                focusedContainerColor = palette.background,
                                unfocusedContainerColor = palette.background,
                                cursorColor = palette.accent,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger,
                    )
                }

                if (isTv) {
                    TvNumericKeypad(
                        confirming = confirming,
                        firstFocus = firstKeypadFocus,
                        onKey = { key ->
                            if (key == "⌫") {
                                if (confirming) {
                                    if (codeInput.isNotEmpty()) codeInput = codeInput.dropLast(1)
                                } else if (phoneInput.isNotEmpty()) {
                                    phoneInput = phoneInput.dropLast(1)
                                }
                            } else {
                                if (confirming) {
                                    if (codeInput.length < 6) codeInput += key
                                } else if (phoneInput.length < 24) {
                                    phoneInput += key
                                }
                            }
                        },
                    )
                }

                BoostyButton(
                    text = stringResource(if (confirming) R.string.login_action_sign_in else R.string.login_action_get_code),
                    primary = true,
                    enabled = !backend.busy,
                    onClick = ::submitForm,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (confirming) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BoostyButton(
                            text = stringResource(R.string.login_action_change_number),
                            primary = false,
                            enabled = !backend.busy,
                            onClick = {
                                challenge = null
                                codeInput = ""
                                errorText = null
                            },
                            modifier = Modifier.weight(1f),
                        )
                        BoostyButton(
                            text = stringResource(R.string.login_action_resend),
                            primary = false,
                            enabled = !backend.busy,
                            onClick = {
                                val remaining = (resendAfter - SystemClock.elapsedRealtime() + 999L) / 1000L
                                if (remaining > 0L) {
                                    errorText = resources.getString(R.string.login_resend_in, remaining)
                                } else {
                                    val phone = challenge?.phone() ?: return@BoostyButton
                                    errorText = null
                                    backend.sendCode(
                                        phone = phone,
                                        pairSender = pairSender,
                                        onSuccess = { next ->
                                            challenge = next
                                            resendAfter = SystemClock.elapsedRealtime() + 60_000L
                                        },
                                        onError = { errorText = it },
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else if (pairSender != null) {
                    BoostyButton(
                        text = stringResource(R.string.login_action_cancel_pair),
                        primary = false,
                        onClick = onPairFinished,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (isTv) {
                    BoostyButton(
                        text = stringResource(R.string.login_tv_use_qr),
                        iconRes = R.drawable.ic_qr,
                        primary = false,
                        onClick = { tvPhoneMode = false },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    BoostyButton(
                        text = stringResource(R.string.login_action_social),
                        primary = false,
                        onClick = { onOpenWebLogin(null) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.login_google_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.accent,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (isTv) {
            Row(
                modifier = Modifier.widthIn(max = 1040.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) { introContent() }
                Box(modifier = Modifier.weight(1.1f)) { formContent() }
            }
        } else {
            Column(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                introContent()
                formContent()
            }
        }
    }

    if (showCountryPicker) {
        CountryPickerSheet(
            countries = countries,
            current = displayedCountry,
            onSelect = { country ->
                selectedCountry = country
                context.getSharedPreferences("login_prefs", Context.MODE_PRIVATE).edit {
                    putString("phone_region", country.region())
                }
                if (country.prefix() != displayedCountry.prefix()) {
                    val national = displayedCountry.nationalPart(phoneInput)
                    if (national != phoneInput) phoneInput = national
                }
                showCountryPicker = false
            },
            onDismiss = { showCountryPicker = false },
        )
    }
}

@Composable
private fun CountryPickerSheet(
    countries: List<PhoneCountry>,
    current: PhoneCountry,
    onSelect: (PhoneCountry) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = BoostyTheme.palette
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, countries, current) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) {
            listOf(current) + countries.filter { it != current }
        } else {
            countries.filter { it.matches(q) }
        }
    }

    BoostyOverlaySheet(
        title = stringResource(R.string.login_country_picker_title),
        scrollContent = false,
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.login_country_search_hint), color = palette.muted) },
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.ink),
            shape = ControlShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = palette.hairline,
                focusedContainerColor = palette.background,
                unfocusedContainerColor = palette.background,
                cursorColor = palette.accent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            Text(
                text = stringResource(R.string.login_country_not_found),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
                modifier = Modifier.padding(vertical = 20.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { "${it.region()}_${it.prefix()}" }) { country ->
                    BoostySheetOption(
                        label = "${country.flag()}  ${country.name()}",
                        trailingText = country.prefix(),
                        selected = country == current,
                        onClick = { onSelect(country) },
                    )
                }
            }
        }
    }
}

