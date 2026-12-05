# AGENT.md — Standalone Bot Home-screen Widgets

**Status:** Client implementation in progress  
**Target:** Android Telegram client fork  
**Base:** `master` at `7606ec2c479e52973bb7f6bee76ce30dfa925370`  
**Server access:** None. Do not modify or assume access to Telegram server or Bot API server.

## 1. Mission

Demonstrate one showcase bot's existing bot-profile widget as an Android home-screen widget in the modified Telegram client. This is a client-only showcase: no Telegram server, Bot API, or protocol changes. The widget is an existing bot-owned profile-widget definition; its identity must not depend on a Telegram message.

The demo flow starts on the showcase bot's existing profile-widget page. The user chooses **Add to Home Screen**; the client pins a generic Android widget associated with that bot. Each Android `appWidgetId` is a local launcher instance. The client owns pinning, rendering, persistence, Android lifecycle, and safe native actions.

**This is not a message-pinning feature.** Do not use a message ID, chat ID, message-media object, or message lifecycle as the source of truth for a home-screen widget.

## 2. Existing protocol: use what exists, do not invent methods

Repository reconnaissance on the current upstream-synced source found an existing bot-owned widget model:

- `TL_bots.TL_botProfileWidget`, exposed through `TLRPC.UserFull.bot_profile_widget`.
- The model carries compressed HTML payload, query flags, chat data, shared public data, and its hash.
- The client processes `TL_updateBotProfileWidgetData` for per-user chat state and has a profile-widget public-data fetch/update path.
- The current model exposes **one profile-widget definition per bot**. It is enough for the first working vertical slice, but it is not a general multi-widget catalogue. Do not pretend otherwise.
- Multiple launcher instances may reference the same bot definition. They have separate Android instance IDs and local presentation/lifecycle records. The existing bot profile protocol's chat state remains bot/user scoped and public state remains bot-shared; it does not provide separate server state per launcher instance.
- A future catalogue containing multiple definitions per bot would require a supported server/Bot API contract. It is not part of this client-only implementation.

Do not invent Bot API methods, update constructors, or server fields. Use the current generated TL types and update pipeline only.

## 3. Confirmed source architecture

The synchronized source already provides the renderer and profile-widget runtime:

- `TMessagesProj/src/main/java/org/telegram/ui/BotProfileWidgetActivity.java` reads `UserFull.bot_profile_widget` and opens the profile-widget surface.
- `TMessagesProj/src/main/java/org/telegram/ui/Components/BotProfileWidgetPage.java` creates a profile widget with `WidgetMedia.profileWidget(account, botId, widget)`, binds a `WidgetSandboxPlayer`, and uses the standalone profile page lifecycle.
- `TMessagesProj/src/main/java/org/telegram/utils/twidget/WidgetMedia.java` owns widget entries, payload inflation, chat/public data, Web Storage, profile data updates, query routing, and profile public-data refresh. A profile entry has `messageId = 0`; this is an internal storage convention, not a Telegram message identity.
- `TMessagesProj/src/main/java/org/telegram/utils/twidget/WidgetSandboxMessage.java` owns the runtime/session state and immutable published frames.
- `TMessagesProj/src/main/java/org/telegram/ui/Components/WidgetSandboxPlayer.java` paints a published frame directly into a supplied Android `Canvas`. It does not own a View. A bitmap-backed Canvas is therefore the intended snapshot target to investigate.
- `WidgetEngineService` and `WidgetRemoteEngine` run widget code in Telegram's existing isolated engine process. Preserve that sandbox, its process isolation, and limits.
- The normal update route for profile chat data is `TL_updateBotProfileWidgetData` in `MessagesController`; it updates `UserFull` and calls `WidgetMedia.onProfileDataEdited`.
- Shared profile state is refreshed through `bots.getProfileWidgetPublicData` in `WidgetMedia`.
- Existing Android App Widget examples are `ChatsWidgetProvider` and `ContactsWidgetProvider`; their manifest and XML registrations are in the main app module.
- Build baseline: `TMessagesProj`, compile SDK 36, min SDK 23. Preserve existing dependency versions and build configuration.

The renderer path is:

`TL_botProfileWidget + current state → WidgetMedia profile runtime → WidgetSandboxMessage / WidgetSandboxSession → WidgetSandboxPlayer.draw(Canvas) → Bitmap → RemoteViews`

No WebView, browser runtime, HTML-to-RemoteViews compiler, or second widget engine.

## 4. Target client architecture

```
Bot profile widget definition (bot-owned)
        │
        ▼
Home-widget instance store
(appWidgetId → account + botId + definition revision + local options)
        │
        ▼
Standalone profile-widget runtime
(unique runtime identity per launcher instance)
        │
        ▼
Telegram sandbox + WidgetSandboxPlayer
        │
        ▼
Bitmap snapshot
        │
        ▼
Generic Android AppWidgetProvider / RemoteViews
        │
        ▼
Android launcher
```

- Use one generic Android `AppWidgetProvider`, not one provider per bot.
- Persist one installation record per `appWidgetId`; include account and bot ID to prevent cross-account state leakage.
- Keep widget runtime identity distinct between launcher instances, even when those instances use the same bot definition.
- The app widget must render from the latest locally available state and retain the last successful bitmap on failure/offline.
- Native whole-widget interactions should be explicit client-owned `PendingIntent`s. The first useful action is opening the bot's profile or chat. Do not allow widget JS to choose Android components or arbitrary intents.
- Do not put bot tokens, API keys, or Telegram session credentials in launcher records, HTML, or widget state.
- Never claim that installation is reported to the bot. The existing profile-widget contract does not provide launcher-install telemetry.

## 5. Rendering and lifecycle rules

- Run the existing Telegram sandbox. Do not move widget JavaScript into the main process or a WebView.
- Render on the UI thread only where required by the current `WidgetSandboxPlayer` API; run session creation and other work on the engine's existing asynchronous path.
- Draw the player's immutable frame into a bounded `Bitmap` through `Canvas(bitmap)`. Confirm loaded-frame readiness, dimension handling, alpha/background, and cleanup before wiring to the launcher.
- Do not assume the profile page's current singleton runtime can be bound to two players simultaneously. Each launcher instance needs a distinct runtime entry, or a deliberately serialized render lifecycle.
- Attach the runtime with the same profile update/query bridge used by the existing page. Ensure engine-death restart, profile data updates, and public-state updates still reach every installed instance.
- Release sessions, entry records, and bitmaps when a launcher instance is deleted or its Telegram account is removed.
- Coalesce state updates and renders. Discard stale render results when a newer state is already pending.
- Respect Android background execution limits. No direct bot networking from the launcher provider.

## 6. Security and privacy

- Treat bot HTML, JavaScript, and state as untrusted.
- Preserve Telegram's existing widget validator, isolated process, no-network policy, limits, and query bridge.
- Widget code must not access Android APIs, application storage, account/session data, or arbitrary intents.
- Validate every persisted account/bot/instance mapping before opening a Telegram destination.
- Keep per-user chat data separate from bot-shared public data and from other Telegram accounts.
- Use unique immutable PendingIntents per `appWidgetId`.
- Preserve the last valid image if rendering or synchronization fails; never crash the launcher.

## 7. Implementation phases

### Step 0 — Baseline and source reconnaissance
- [x] Confirm fork `master` is synchronized with upstream.
- [x] Preserve the old `feature/bot-home-screen-widgets` branch; it contains a conflicting message-backed design and is 48 commits behind current master.
- [x] Create a fresh implementation branch from synchronized master.
- [x] Trace the standalone `TL_botProfileWidget` model, profile renderer, sandbox, profile update path, public-state refresh path, and Android App Widget examples.
- [x] Record the one-definition-per-bot protocol limitation.

### Step 1 — Standalone bitmap rendering proof
- [x] Give each launcher installation an independent profile-widget runtime identity via `WidgetMedia.profileWidgetInstance(account, botId, widget, appWidgetId)`.
- [x] Add `BotHomeWidgetSnapshotRenderer`, a host for the standalone profile runtime that draws `WidgetSandboxPlayer` into a bounded `Bitmap`.
- [x] Implement loaded-frame gating, a 15-second fallback timeout, background fill, dimension/pixel caps, engine-death restart, callback ownership, and runtime cleanup.
- [ ] Validate rendering, resize, data updates, engine restart, and release on a device or emulator.
- [ ] Add focused tests or a debug-only proof surface where the repository's existing test infrastructure supports it.
- [ ] Build the main Android module and record the exact result. GitHub source operations do not provide a Gradle execution environment; do not imply a build passed.

### Step 2 — Android launcher integration
- [x] Add the generic `AppWidgetProvider`, `RemoteViews` layout, and `appwidget-provider` metadata.
- [x] Add a bot-profile **Add to Home Screen** action using Android's supported pin-widget request; no separate bot picker is needed for the showcase flow.
- [x] Persist `appWidgetId → account + botId` in app-private preferences.
- [x] Render the initial snapshot from the locally cached `UserFull.bot_profile_widget` using the existing sandbox renderer.
- [x] Make the widget tap open the selected bot's chat through a private receiver that revalidates the widget ID, account mapping, active login, and bot identity before launching Telegram.
- [x] Handle deletion and resize-triggered re-render.
- [x] Restore persisted account/bot mappings when Android restores widget IDs.
- [x] Remove launcher mappings and release active renderers when an account is signed out or removed.
- [x] Recover after process death/reboot when the bot user is cached but its UserFull is not, by reloading through the existing MessagesController request; retain the launcher's last successful RemoteViews snapshot while loading. If even the bot user is absent from local storage, the widget asks the user to open Telegram. Pin decline has no app callback in the platform API.

### Step 3 — Live updates
- [x] Fan out `TL_updateBotProfileWidgetData` and profile public-data changes to all matching installed instances through `WidgetMedia`.
- [x] Refresh from the current cached `UserFull.bot_profile_widget`; discard stale render callbacks when a newer render has replaced the old one.
- [x] Keep the launcher's last successful `RemoteViews` snapshot in place when a later refresh fails.
- [ ] Verify update propagation and rapid-update behavior on a device. Public-data polling remains governed by the existing profile-widget lifecycle; this implementation does not add a new background polling service.

### Step 4 — Showcase bot and demonstration
- [ ] Configure a showcase bot to expose a profile widget using supported existing Telegram behavior.
- [ ] Demonstrate bot profile → install → launcher snapshot → bot state update → refreshed snapshot.
- [ ] Do not simulate unsupported catalog methods or server install notifications.

### Later / server-dependent
- A general catalogue with multiple widget definitions per bot, independent server-side configuration per launcher instance, or bot install telemetry requires a server/API contract. Keep these out of the client-only implementation unless an existing supported contract is found.

## 8. Acceptance criteria

- [ ] A bot-owned profile widget renders into a launcher-sized bitmap without a source message.
- [ ] The launcher instance is keyed by its Android `appWidgetId`, account, bot, and definition revision; it is not keyed by message ID.
- [ ] Two launcher instances can coexist without stealing or corrupting each other's renderer binding.
- [ ] Profile chat/public data updates propagate to all matching instances using existing Telegram update/API paths.
- [ ] Widget code continues to run only in Telegram's sandbox.
- [ ] Tapping the widget opens a validated bot destination through a native PendingIntent.
- [x] Deletion and account removal release exact associated records and resources.
- [ ] Failed refreshes retain the last good bitmap and do not crash the launcher.
- [ ] No new server method or unsupported Bot API behavior is required for the implemented vertical slice.

## 9. Implementation log

### Step 0 — Complete
- Repository: `hesCalledAJ/Telegram`.
- Base commit: `7606ec2c479e52973bb7f6bee76ce30dfa925370`, the same commit as upstream `TelegramMessenger/Telegram-Android` at reconnaissance time.
- New branch: `feature/standalone-bot-home-screen-widgets`.
- The old `feature/bot-home-screen-widgets` branch was left untouched.
- Confirmed the profile widget is already standalone in the client source and is the most defensible existing server-backed starting point.

### Step 1 — Code implemented; device/build validation pending
- Added `WidgetMedia.profileWidgetInstance(..., appWidgetId)`. Its runtime URL now includes the launcher instance id, so each installed instance gets its own `Entry`, `WidgetSandboxMessage`, and player binding. Existing profile chat/public data semantics remain bot/user scoped.
- Added `BotHomeWidgetSnapshotRenderer`, which starts the existing profile-widget runtime, paints through `WidgetSandboxPlayer.draw(Canvas, width)` into a bounded bitmap, waits for a loaded frame or a failure/timeout, and releases the exact runtime after callback delivery.
- The snapshot renderer preserves the existing `WidgetMedia` request, storage, profile-update, and public-data plumbing. It does not create a message or use a message id as its identity.
- Code review only so far. No Android build, emulator run, or device test has been performed; validation is still required.
- Next: validate the launcher flow and rendering on a real Android build/device.


### Step 2 — Launcher integration; first pass committed, validation pending
- Added `BotHomeWidgetProvider` and `bot_home_widget.xml` / `bot_home_widget_info.xml`.
- Registered the provider and pin callback receiver in the manifest.
- Added **Add to Home Screen** to the existing bot profile widget menu. It uses `AppWidgetManager.requestPinAppWidget` and passes the current account and bot id through the system pin callback.
- Added `BotHomeWidgetPinReceiver` to persist the resulting `appWidgetId → account + botId` mapping.
- The provider reads the cached `UserFull.bot_profile_widget`, starts `BotHomeWidgetSnapshotRenderer`, and updates a `RemoteViews` image when the first frame is ready. Resizing requests a fresh snapshot; deleting a widget clears its mapping and releases an in-process renderer.
- This is intentionally scoped to pinning from the bot's existing profile-widget page, not a general bot/widget browser.
- Known gaps at this stage were addressed in the Step 2/3 follow-up below. Remaining gaps are build/device validation and the showcase-bot demonstration.
- No Gradle build, emulator, or device test has been run. Source changes are not yet validated as a working installable widget.


### Step 2/3 — Launcher and update fan-out follow-up
- Widget taps now pass through a private receiver that checks the persisted appWidgetId/account/bot mapping, confirms the account is still activated, and verifies the target is still a bot before opening the chat with Telegram's existing userId and currentAccount extras.
- Added Android widget-ID restoration mapping in `BotHomeWidgetProvider.onRestored`.
- Added `BotHomeWidgetProvider.refreshBot(account, botId)`, called from the existing profile-definition, per-user chat-data, and shared public-data update paths. Matching installed instances request a fresh snapshot.
- A stale renderer callback cannot remove or overwrite a newer render for the same `appWidgetId`.
- A failed refresh leaves the previous successful launcher `RemoteViews` snapshot untouched. The first render still displays a diagnostic status if it cannot load.
- Public-data refresh is still driven by Telegram's existing profile-widget polling lifecycle. No background poller or new network path was added.
- Account removal cleanup and missing-cache recovery are implemented. Android's launcher retains the last successful RemoteViews snapshot, so a second bitmap store is unnecessary. Actual launcher behavior and build/device validation remain outstanding.


### Showcase constraint
The modified client does not manufacture bot HTML or server state. The demonstration bot must already have a profile-widget definition delivered in `UserFull.bot_profile_widget` through the existing Telegram protocol. No Bot API or server-side work has been added or is assumed. If the chosen bot does not expose that existing field, the widget cannot render from client changes alone.


### Step 2/3 — Account lifecycle and cold-start recovery
- Added account cleanup to UserConfig.clearConfig(): widgets associated with the signed-out account lose their stored bot/account mapping, active renderers are released, and the launcher receives a signed-out state.
- When Android asks the provider to refresh after process death or reboot and the bot user is cached but its UserFull is not, the provider now requests it through the existing MessagesController.loadFullUser path. A successful response triggers a fresh snapshot only if the same widget ID is still mapped to the same account and bot. If the bot user itself is absent from local storage, the widget asks the user to open Telegram rather than guessing a bot identity.
- Repeated cache misses are throttled per widget to avoid issuing a request on every resize/update. Existing launcher content is retained while a previously rendered widget is waiting for fresh data.
- Source-level change only. Build, sign-out/reboot, and launcher verification remain pending.
