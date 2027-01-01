# Spectra tools

Open **Tools** from Home or its overflow menu. The menu remains available when the Tools block is hidden. Classic uses a list. Expressive uses a two-column layout when there is room.

## Home and the floating panel

**Customize Home** lets you drag blocks into place, hide optional blocks and shorten the photo. The main adjustment stays accessible. The drag handles also offer move up and down actions for accessibility services. Save commits the layout. Dismissing the sheet discards the draft.

**Floating panel** needs permission to display over other apps. Start and stop it explicitly. Drag the handle to move it, minimize it to a single button or close it. A slider release submits one adjustment. The panel uses the same range, readback and confirmation rules as Home. It cannot change colors while the display is disconnected, paused, in demo mode, under test or pinned.

## Photos and calibration

**HSL mixer** adjusts eight overlapping hue ranges. Moving a band affects adjacent hues smoothly across the red boundary. Drag the divider or tap either label to compare. Save retains all eight bands for the next preview. The selected photo stays local. These edits are applied to the preview pixels only. A single global color matrix cannot represent a hue-selective edit.

**Guided calibration** uses near-black bars, near-white bars, a neutral ramp and a contrast chart. These are visual references, not colorimeter measurements. Save the draft to Lab or review it in Screen colors. Opening a chart never writes to the display. Global changes still require a supported route, a readability check and the existing timed test.

## Gaming, photos and HDR

Open **Home → Tools** to start a session. Opening a tool or picking an image leaves the display alone.

**Advanced gaming mode** holds a profile and a saturation setting across app switches. Choose a duration or end the session yourself. Home and the optional floating panel let you adjust saturation during play. The panel also switches between favorites. These changes leave your saved profiles intact. A matrix must already have passed the screen color test. ADB Shell can only lower saturation from the system baseline. The timer checks for expiration again after a restart or reconnection.

**Photography mode** suspends recognized global adjustments for photo review, including in other apps. The optional photo picker opens a scaled local sample. Use your editor to inspect the full-resolution original. Android filters and per-window adjustments can still affect what you see.

**HDR protection** offers manual protection or automatic monitoring. Monitoring runs as a user-started foreground service while the screen is unlocked. Display callbacks trigger a check, with a slower check for content changes at constant brightness. Spectra only uses a single unambiguous active-layer flag from the display service. A supported HDR format or a brightness ratio alone cannot start a session. Some devices report HDR only above a layer size threshold. Use manual protection if the signal is missing or playback goes undetected.

The monitor waits for two negative readings before resuming. Unreadable state never counts as the end of HDR. Gaming resumes only if its timer is still running or it has no deadline. Manual pause and photography take priority. Stop monitoring from Tools or the ongoing notification. A session interrupted by process death stays visible on Home for manual recovery.

Temporary sessions suspend normal automation and keep one local recovery record. Spectra restores only its own verified changes, through the same access method and UID. A different display state cancels restoration. Session data and running monitors stay out of exported settings.

## Rules and priority

A group assigns a shared profile to multiple apps. One app can belong to one group. An individual rule takes precedence, including a disabled individual rule. Removing it reveals the group assignment. Removing a group leaves personal rules intact. Removing a referenced profile keeps the group and its membership so the user can choose a replacement.

Pause takes precedence. Pinning holds a profile across app switches in the current session. A manual change releases it. App rules and active scheduled slots take precedence over ambient profiles. The light sensor uses two thresholds with a 15% margin to avoid rapid switching. A band has to stay stable for 3.5 seconds. A blank band leaves the display alone. To remove the last assignment, stop the light service, set the band to **None** and tap **Save**. The service listens to sensor events while the screen is unlocked and stops listening when it is off. Starting the light service or the floating panel is a local action. Neither is started by importing a backup.

## Readback and history

The inspector reports the values Spectra can identify. RGB, contrast and filter settings describe the recognized transformation, not measured panel output. History holds up to 32 verified states in memory. A continuous drag or a completed app transition records one change. Undo and redo check the route, effective user, saturation, tuning and baseline before writing. A new adjustment after undo removes the redo branch. External changes break the chain. Closing the process clears this history. The persistent recovery journal remains separate.

## Storage

Older backups open with the default layout, no group assignments and a neutral mixer. Backups save group membership, layout, mixer values, lux thresholds and selected profiles. Live services, history and pin state are not part of the backup.
