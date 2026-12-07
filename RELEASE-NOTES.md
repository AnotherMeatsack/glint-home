# Glint 1.4.2 — Immediate return to Home

Home is clear and fully visible as soon as you return from an app. The previous version started a separate blur, dimming and zoom animation after the app window was already closing, which made Home look delayed.

- Restores Home before app-list and widget refreshes run.
- Removes the return focus spring and delayed notification-badge fade.
- Keeps Home opaque beneath Glint’s own closing screens.
- Closes Search and Library immediately when returning with Home, while keeping their animations when you are already on Home.
- Preserves clear glass, weather tinting, the liquid touch effect, layout, dock, icon packs and the app-opening transition.

## Upgrade

Install **Glint-1.4.2.apk** over the official public edition. The public package and signing key are unchanged; version code 40 follows 1.4.1/code 39. Layout and saved data stay in place. Android may ask you to choose Glint as Home again.

The personal edition has its own package, signer and private update feed. The public APK does not replace it.

## Verification

The launch regression checks Home’s state directly inside the resume callback, before waiting for animations. It checks opacity, scale, blur visibility, badge gating and focus-spring state. See [verification](VERIFICATION.md) for release checks and device limits.

Android 12 or later. Refracting glass uses Android 13+; Android 12 retains its translucent fallback. Physical return timing and feel still need in-hand review.
