# Spectra tools

Open **Tools** from Home or its overflow menu. The menu remains available when the Tools block is hidden. Classic uses a list. Expressive uses a two-column layout when there is room.

## Home and the floating panel

**Customize Home** lets you drag blocks into place, hide optional blocks and shorten the photo. The main adjustment stays accessible. The drag handles also offer move up and down actions for accessibility services. Save commits the layout. Dismissing the sheet discards the draft.

**Floating panel** needs permission to display over other apps. Start and stop it explicitly. Drag the handle to move it, minimize it to a single button or close it. A slider release submits one adjustment. The panel uses the same range, readback and confirmation rules as Home. It cannot change colors while the display is disconnected, paused, in demo mode, under test or pinned.

## Photos and calibration

**HSL mixer** adjusts eight overlapping hue ranges. Moving a band affects adjacent hues smoothly across the red boundary. Drag the divider or tap either label to compare. Save retains all eight bands for the next preview. The selected photo stays local. These edits are applied to the preview pixels only. A single global color matrix cannot represent a hue-selective edit.

**Guided calibration** uses near-black bars, near-white bars, a neutral ramp and a contrast chart. These are visual references, not colorimeter measurements. Save the draft to Lab or review it in Screen colors. Opening a chart never writes to the display. Global changes still require a supported route, a readability check and the existing timed test.

## Rules and priority

A group assigns a shared profile to multiple apps. One app can belong to one group. An individual rule takes precedence, including a disabled individual rule. Removing it reveals the group assignment. Removing a group leaves personal rules intact. Removing a referenced profile keeps the group and its membership so the user can choose a replacement.

Pause takes precedence. Pinning holds a profile across app switches in the current session. A manual change releases it. App rules and active scheduled slots take precedence over ambient profiles. The light sensor uses two thresholds with a 15% margin to avoid rapid switching. A band has to stay stable for 3.5 seconds. A blank band leaves the display alone. To remove the last assignment, stop the light service, set the band to **None** and tap **Save**. The service listens to sensor events while the screen is unlocked and stops listening when it is off. Starting the light service or the floating panel is a local action. Neither is started by importing a backup.

## Readback and history

The inspector reports the values Spectra can identify. RGB, contrast and filter settings describe the recognized transformation, not measured panel output. History holds up to 32 verified states in memory. A continuous drag or a completed app transition records one change. Undo and redo check the route, effective user, saturation, tuning and baseline before writing. A new adjustment after undo removes the redo branch. External changes break the chain. Closing the process clears this history. The persistent recovery journal remains separate.

## Optional Shell companion

Install the companion built from the `shell` module with the same signing key as Spectra. A Shizuku manager that can assign two independent sessions is needed. Authorize Spectra for System and Spectra Shell for ADB Shell, then enable **Hybrid access** in Tools. The companion requests its own authorization. It does not grant System access to Spectra.

The System connection remains responsible for the global matrix. The companion is limited to the supported Android color settings and saturation operations. The two routes check the effective identities. If the second session is unavailable, the main route remains usable within its capabilities. A pending native test made through the companion needs the same route to recover. Reconnect it before trying a new change. Do not remove the companion during a test.

## Storage

Older backups open with the default layout, no group assignments and a neutral mixer. Backups save group membership, layout, mixer values, lux thresholds and selected profiles. Live services, history, pin state and companion authorization are not part of the backup.
