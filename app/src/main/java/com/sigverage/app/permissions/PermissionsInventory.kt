package com.sigverage.app.permissions

import android.Manifest
import android.os.Build
import com.sigverage.app.R

/**
 * One logical permission item shown in the Settings → Permissions screen.
 *
 * Every entry is a runtime permission: `runtime` drives the Grant affordance
 * and the permanently-denied detection, and the UI has a single display path
 * (granted / permanently denied / not yet granted). A permission that the
 * platform grants at install time would always read as granted and need no
 * request, so it does not belong in this inventory.
 *
 * `required = true` means the app cannot function without this permission;
 * missing required permissions show a red banner above the list.
 */
data class PermissionItem(
    val key: String,
    val labelRes: Int,
    val descriptionRes: Int,
    val permission: String,
    val runtime: Boolean,
    val required: Boolean = true,
)

/**
 * Single source of truth for both the manifest declaration and the
 * per-row UI display in the Settings screen. Adding/removing a permission
 * here updates both at once (the manifest is hand-maintained alongside).
 *
 * Permissions that only exist from a given API level are added only on
 * devices that have them: listing `POST_NOTIFICATIONS` on Android 12, or
 * `ACCESS_BACKGROUND_LOCATION` on Android 9, would show a row that can never
 * be granted. Gating the entries also keeps the constant references inside
 * `Build.VERSION.SDK_INT` checks, so lint's InlinedApi check is satisfied
 * without suppressing it.
 */
val PERMISSIONS_INVENTORY: List<PermissionItem> = buildList {
    add(
        PermissionItem(
            key = "fine_location",
            labelRes = R.string.perm_fine_location_label,
            descriptionRes = R.string.perm_fine_location_desc,
            permission = Manifest.permission.ACCESS_FINE_LOCATION,
            runtime = true,
            required = true,
        )
    )
    add(
        PermissionItem(
            key = "coarse_location",
            labelRes = R.string.perm_coarse_location_label,
            descriptionRes = R.string.perm_coarse_location_desc,
            permission = Manifest.permission.ACCESS_COARSE_LOCATION,
            runtime = true,
            required = true,
        )
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        // Background location was split out of ACCESS_FINE_LOCATION in API 29.
        add(
            PermissionItem(
                key = "background_location",
                labelRes = R.string.perm_background_location_label,
                descriptionRes = R.string.perm_background_location_desc,
                permission = Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                runtime = true,
                required = false,
            )
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(
            PermissionItem(
                key = "post_notifications",
                labelRes = R.string.perm_post_notifications_label,
                descriptionRes = R.string.perm_post_notifications_desc,
                permission = Manifest.permission.POST_NOTIFICATIONS,
                runtime = true,
                required = false,
            )
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        add(
            PermissionItem(
                key = "activity_recognition",
                labelRes = R.string.perm_activity_recognition_label,
                descriptionRes = R.string.perm_activity_recognition_desc,
                permission = Manifest.permission.ACTIVITY_RECOGNITION,
                runtime = true,
                required = false,
            )
        )
    }
    // READ_PHONE_STATE is optional detail: the carrier name and data network
    // type behind the network label. It is a runtime permission on every
    // supported API level (dangerous since API 23), so it is requested like
    // the others instead of being advertised as install-time.
    add(
        PermissionItem(
            key = "read_phone_state",
            labelRes = R.string.perm_phone_state_label,
            descriptionRes = R.string.perm_phone_state_desc,
            permission = Manifest.permission.READ_PHONE_STATE,
            runtime = true,
            required = false,
        )
    )
}
