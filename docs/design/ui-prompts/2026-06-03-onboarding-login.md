# Design prompt: onboarding/login screen

For the "open design" tool. Target: Android phone, Jetpack Compose, Material 3.

## Prompt

Design a one-time onboarding/login screen for **Wattson**, an offline-first Android app
that monitors EcoFlow portable-power gear (power station, alternator charger) directly
over Bluetooth in a camper. This screen is the only moment the app ever touches the
internet; everything afterwards is fully offline. The tone should make that promise
visible: log in once, then the cloud goes away.

The app lives in a camper and is often used at night, so the design must be
dark-theme-first (a light variant is welcome but secondary).

The screen must contain:

1. App name ("Wattson") and a one-line purpose statement, e.g. "Your EcoFlow gear,
   live over Bluetooth. No cloud, no signal needed."
2. An EcoFlow account login form: one field for email or phone, one password field,
   and a primary "Log in" action. While the login call runs, the action shows a busy
   state.
3. A short reassurance under the form: the login happens once, only to fetch the
   account's User ID; credentials are not stored; afterwards the app works fully
   offline.
4. An inline error area for a failed login (e.g. "Password error" from the server, or
   "Could not reach EcoFlow"), styled to be readable but not alarming.
5. A secondary, initially collapsed path: "I already know my User ID" expands to a
   single User ID text field with a "Save" action, and a way back to the login form.
   This is the fallback when the user has the ID from elsewhere or the login API is
   unavailable.
6. A final lightweight step (can be a second pane or a dialog after login succeeds)
   explaining why the app will ask for the notification permission: a persistent
   notification keeps the Bluetooth connection alive while driving with the screen
   off. One "Continue" action triggers the system permission prompts (Bluetooth +
   notifications).

Keep it to one screen plus that final step. No bottom navigation, no settings. The
user does this exactly once per install.
