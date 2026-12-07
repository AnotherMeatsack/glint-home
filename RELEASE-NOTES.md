# Glint 1.4.4 — Graceful motion and silent navigation setup

App windows now grow over 420 ms and shrink away over 360 ms, with Home clear and opaque underneath. Closing keeps the outgoing window visible through most of its movement and dissolves only its final 80 ms. The extra delayed Home fade remains removed.

## Silent navigation on Samsung

- First-time setup includes **Set up silent navigation**.
- Existing Samsung users with navigation vibration on get a one-time card after updating.
- **Open System vibration** takes you to Android Settings, where you turn **Navigation gestures** off. Glint checks the result when you return.
- Phones already set to silent skip the card. **Keep current feedback** dismisses it without another automatic offer.
- Revisit the control in **Glint Settings → Navigation gesture feedback**.

Samsung protects this phone-wide setting, so an app update cannot silently switch it off. Home, Back and Recents gesture vibration share the switch; other touch feedback has separate controls.

## Upgrade

Install **Glint-1.4.4.apk** over the official public edition. Version code 42 follows 1.4.2/code 40. The package and public signing key are unchanged, and layout and saved app data remain in place. Android may ask you to choose Glint as Home again. The personal edition retains its separate package, signer and private update feed.

## Requirements and verification

Android 12 or later. Refracting glass and the liquid touch effect require Android 13+. Native task and gesture animations can also be controlled by the phone manufacturer. See [verification](VERIFICATION.md) for first-return-frame, animation, setup and upgrade checks. The older screenshot gallery and demo video predate the latest window motion.
