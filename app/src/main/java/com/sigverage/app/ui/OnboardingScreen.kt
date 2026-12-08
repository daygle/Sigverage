package com.sigverage.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sigverage.app.R

/**
 * First-launch onboarding screen.
 *
 * Renders a seven-step carousel that walks the user through granting the
 * runtime permissions the app actually needs to record readings:
 *
 *   1. **Welcome** - explains the value of the app and what data it captures.
 *   2. **Location** - `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION`
 *      requested together (one system dialog).
 *   3. **Phone State** - `READ_PHONE_STATE`, a runtime permission on every
 *      supported API level. Optional: it unlocks the carrier name and the
 *      active data network type (used for network labels and 5G NSA
 *      detection), while signal strength and cell identity come from location
 *      access. Requested here so those fields work on modern devices too; a
 *      denial only advances the carousel.
 *   4. **Notifications** - `POST_NOTIFICATIONS`, only on Android 13+;
 *      skipped on older devices.
 *   5. **Activity Recognition** - `ACTIVITY_RECOGNITION`, only on Android 10+
 *      (API 29, where it became a runtime permission); skipped on older
 *      devices. Powers movement-based sampling, so it's requested up-front
 *      rather than left buried in Settings. It's optional: denying it does
 *      not block recording (the service degrades to continuous sampling), so
 *      a denial here does NOT flip the Done copy to the partial-setup nudge.
 *   6. **Background Location** - `ACCESS_BACKGROUND_LOCATION`, only on Android
 *      10+ (API 29); skipped on older devices, where foreground location
 *      already covers the background case. Android UX guidance requires
 *      foreground location to be granted first, so this step follows the
 *      Location step. Tapping the primary action first raises an in-app
 *      **"Allow background location?"** dialog (an explicit **Allow** button,
 *      matching the familiar system-style prompt) rather than jumping straight
 *      to the OS. Confirming there triggers the real grant: on Android 10 the
 *      runtime dialog; on Android 11+ (API 30), where the platform forbids an
 *      in-app grant dialog, a deep-link to system Settings ("Allow all the
 *      time"). Optional - a **Not now** action skips straight to Done, and no
 *      path flips the partial-setup copy.
 *   7. **Done** - confirmation screen with a button to enter the main app.
 *      When the user has denied location or notifications the Done body is
 *      swapped for a "you can finish from Settings → Permissions" nudge so
 *      they aren't quietly left without recording capability.
 *
 * A persistent **Skip** affordance lives at the top-right corner of every
 * step so the user can leave onboarding immediately. Skipping sets
 * `settingsViewModel.completeOnboarding()` to `true`; the user lands on
 * `MainScreen` and can finish granting permissions from Settings
 * → Permissions or by starting sampling from the Map FAB.
 *
 * Step state is held via `rememberSaveable` so a device rotation keeps
 * the user on the same step they were on before. The launchers are
 * hoisted to this composable so we can capture the system dialog's
 * grant result and adjust the Done copy accordingly.
 */
@Composable
fun OnboardingScreen(
    settingsViewModel: SettingsViewModel,
) {
    var step by rememberSaveable { mutableStateOf(OnboardingStep.Welcome) }
    // True once any permission was denied. Survives rotation. Drives the
    // copy on the Done page so users who skipped or denied aren't left
    // wondering why their first recording fails.
    var anyDenied by rememberSaveable { mutableStateOf(value = false) }
    // Controls the in-app "Allow background location?" confirmation dialog.
    // Survives rotation so the dialog stays up if the device is turned.
    var showBackgroundDialog by rememberSaveable { mutableStateOf(value = false) }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        // `grants` is a Map<String, Boolean> with one entry per requested
        // permission. Flag any denial but always advance - the user can
        // re-grant from Settings → Permissions.
        anyDenied = anyDenied || grants.values.any { !it }
        step = step.next()
    }

    val notificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        anyDenied = anyDenied || !granted
        step = step.next()
    }

    // Activity recognition is optional - the sampling service degrades to
    // continuous recording when it's missing - so a denial here does not
    // flip `anyDenied`; we simply advance to the Done page either way.
    val activityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        step = step.next()
    }

    // READ_PHONE_STATE is optional detail (carrier name, data network type).
    // A denial just advances - the Permissions screen can request it later.
    val phoneStateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        step = step.next()
    }

    val context = LocalContext.current

    // Background location is optional too. On Android 10 it can be requested
    // with a runtime dialog; on Android 11+ the platform refuses an in-app
    // dialog, so the Background Location step deep-links to system Settings
    // instead (see below). Both paths just advance to the next step - a
    // denial or a "no change" return does not flip `anyDenied`.
    val backgroundPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        step = step.next()
    }
    val backgroundSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        // Fires when the user returns from the app's system-settings page,
        // regardless of what they chose there. Advance so they aren't stuck.
        step = step.next()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        TextButton(
            onClick = settingsViewModel::completeOnboarding,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
        ) {
            Text(stringResource(R.string.onboarding_skip))
        }

        when (step) {
            OnboardingStep.Welcome -> OnboardingPage(
                icon = Icons.Filled.Celebration,
                title = stringResource(R.string.onboarding_welcome_title),
                body = stringResource(R.string.onboarding_welcome_body),
                cta = stringResource(R.string.onboarding_get_started),
                onContinue = { step = step.next() },
            )
            OnboardingStep.Location -> OnboardingPage(
                icon = Icons.Filled.LocationOn,
                title = stringResource(R.string.onboarding_location_title),
                body = stringResource(R.string.onboarding_location_body),
                cta = stringResource(R.string.onboarding_location_grant),
                onContinue = {
                    locationLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        )
                    )
                },
            )
            OnboardingStep.PhoneState -> OnboardingPage(
                icon = Icons.Filled.PhoneAndroid,
                title = stringResource(R.string.onboarding_phone_state_title),
                body = stringResource(R.string.onboarding_phone_state_body),
                cta = stringResource(R.string.onboarding_phone_state_grant),
                // READ_PHONE_STATE is dangerous (runtime) on every API level we
                // support, so this prompt is valid from minSdk up.
                onContinue = { phoneStateLauncher.launch(Manifest.permission.READ_PHONE_STATE) },
            )
            OnboardingStep.Notifications -> OnboardingPage(
                icon = Icons.Filled.NotificationsActive,
                title = stringResource(R.string.onboarding_notifications_title),
                body = stringResource(R.string.onboarding_notifications_body),
                cta = stringResource(R.string.onboarding_notifications_grant),
                onContinue = {
                    // POST_NOTIFICATIONS only exists on Android 13+; older
                    // devices never prompt for it, so move on instead of
                    // launching a request that is denied before it is shown.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        step = step.next()
                    }
                },
            )
            OnboardingStep.ActivityRecognition -> OnboardingPage(
                icon = Icons.Filled.Sensors,
                title = stringResource(R.string.onboarding_activity_title),
                body = stringResource(R.string.onboarding_activity_body),
                cta = stringResource(R.string.onboarding_activity_grant),
                onContinue = {
                    // ACTIVITY_RECOGNITION is runtime-grantable only from API 29.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                    } else {
                        step = step.next()
                    }
                },
            )
            OnboardingStep.BackgroundLocation -> OnboardingPage(
                icon = Icons.Filled.LocationOn,
                title = stringResource(R.string.onboarding_background_title),
                body = stringResource(R.string.onboarding_background_body),
                cta = stringResource(R.string.onboarding_background_grant),
                // Raise our own "Allow" dialog first; confirming there kicks
                // off the actual grant flow (see BackgroundLocationDialog below).
                onContinue = { showBackgroundDialog = true },
                // Optional: let the user move on without granting it.
                secondaryCta = stringResource(R.string.onboarding_background_skip),
                onSecondary = { step = step.next() }
            )
            OnboardingStep.Done -> OnboardingPage(
                icon = Icons.Filled.LocationOn,
                title = stringResource(R.string.onboarding_done_title),
                body = stringResource(
                    if (anyDenied) R.string.onboarding_done_body_partial
                    else R.string.onboarding_done_body
                ),
                cta = stringResource(R.string.onboarding_open_app),
                onContinue = settingsViewModel::completeOnboarding,
            )
        }

        // In-app confirmation for background location. Gives the user the
        // familiar "Allow" prompt before we invoke the OS - on Android 10 the
        // runtime dialog, on Android 11+ the system Settings deep-link (the
        // platform disallows an in-app grant dialog for background location
        // there, so the best we can do is explain and hand off).
        if (showBackgroundDialog) {
            BackgroundLocationDialog(
                onAllow = {
                    showBackgroundDialog = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        backgroundSettingsLauncher.launch(appDetailsSettingsIntent(context.packageName))
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        backgroundPermLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } else {
                        // Below API 29 background location is not a permission at
                        // all - the foreground grant is the whole story.
                        step = step.next()
                    }
                },
                onDismiss = { showBackgroundDialog = false },
            )
        }
    }
}

/**
 * In-app "Allow background location?" confirmation shown from the Background
 * Location onboarding step. Presents an explicit **Allow** button (mirroring
 * the system permission prompt users recognise from other apps) plus a
 * **Not now** dismissal that simply closes the dialog and leaves them on the
 * step. On Android 11+ the body notes that the final "Allow all the time"
 * choice happens on the location settings screen, since the platform forbids
 * granting background location from an in-app dialog.
 */
@Composable
private fun BackgroundLocationDialog(
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(imageVector = Icons.Filled.LocationOn, contentDescription = null)
        },
        title = { Text(stringResource(R.string.onboarding_background_dialog_title)) },
        text = {
            Text(
                stringResource(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        R.string.onboarding_background_dialog_body_settings
                    } else {
                        R.string.onboarding_background_dialog_body
                    }
                )
            )
        },
        confirmButton = {
            Button(onClick = onAllow) {
                Text(stringResource(R.string.onboarding_background_dialog_allow))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.onboarding_background_dialog_deny))
            }
        },
    )
}

/**
 * Linear ordering of the onboarding steps. Held in an enum so the
 * `step.next()` transition is exhaustive and the type system catches
 * regressions if a new step is added.
 *
 * Notifications is skipped entirely on devices older than Android 13
 * (API 33) because the underlying permission is auto-granted there.
 * Activity Recognition and Background Location are skipped on devices older
 * than Android 10 (API 29), where neither is a separate runtime permission.
 */
private enum class OnboardingStep {
    Welcome,
    Location,
    PhoneState,
    Notifications,
    ActivityRecognition,
    BackgroundLocation,
    Done,
    ;

    fun next(): OnboardingStep = when (this) {
        Welcome -> Location
        Location -> PhoneState
        PhoneState -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Notifications
        } else {
            afterNotifications()
        }
        Notifications -> afterNotifications()
        // Both API 29+ steps; ActivityRecognition is only ever reached on
        // Android 10+, so BackgroundLocation is always applicable next.
        ActivityRecognition -> BackgroundLocation
        BackgroundLocation -> Done
        Done -> Done
    }

    /**
     * The step that follows Notifications: on Android 10+ the pair of API 29
     * runtime steps (Activity Recognition then Background Location),
     * otherwise straight to Done.
     */
    private fun afterNotifications(): OnboardingStep =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ActivityRecognition
        } else {
            Done
        }
}

/**
 * Intent that opens this app's system-settings details page, where the user
 * can flip location access to "Allow all the time". Used for the Background
 * Location step on Android 11+, where the platform disallows an in-app grant
 * dialog for `ACCESS_BACKGROUND_LOCATION`.
 */
private fun appDetailsSettingsIntent(packageName: String): Intent =
    Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    )

@Composable
private fun OnboardingPage(
    icon: ImageVector,
    title: String,
    body: String,
    cta: String,
    onContinue: () -> Unit,
    secondaryCta: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(48.dp))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(112.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(56.dp),
                )
            }
        }
        Spacer(Modifier.height(32.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(48.dp))
        Button(
            onClick = onContinue,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
        ) {
            Text(cta, style = MaterialTheme.typography.titleMedium)
        }
        if ((secondaryCta != null) && (onSecondary != null)) {
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(secondaryCta, style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
