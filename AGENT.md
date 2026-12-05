# AGENT.md — Bot-powered Home-screen Widgets (Android client prototype)

**Status:** Concept-contest implementation brief  
**Date:** 2026-12-02  
**Target:** Android Telegram client fork + one showcase weather bot  
**Repository access:** Client source only. No Telegram server, MTProto backend, or Bot API server changes.

## 1. Mission

Let a user pin an existing Telegram bot HTML widget from a private bot conversation onto their Android home screen. The launcher widget is a locally managed snapshot of that message. When the bot updates the message's widget data through the existing Bot API, the Telegram client receives the corresponding message-state update, rerenders the HTML with Telegram's existing widget engine, converts the result to a bitmap, and updates the Android App Widget.

**Core product idea:** one bot message is the source of truth; one or more local Android App Widget instances are projections of that message.

The prototype must demonstrate this end-to-end with a Weather Bot. Do not design or implement a new Telegram server protocol for the contest build.

## 2. Hard constraints

1. **Client-only Telegram changes.** Do not modify or assume access to Telegram's server, MTProto server implementation, or Bot API server.
2. **Use existing bot-widget transport.** Reuse the current Bot API methods where supported: `sendWidget`, `editMessageWidgetData`, `answerWidgetQuery`, and shared-widget methods. Do not invent new Bot API methods.
3. **Reuse Telegram's existing HTML widget engine.** Find the engine already used to render `messageMediaWidget` in chat. Reuse its host, validator, sandbox, renderer, theme handling, and limits. Do not build a second HTML/CSS engine, an HTML-to-RemoteViews compiler, or a WebView-based replacement.
4. **Android first.** iOS / WidgetKit is explicitly out of scope.
5. **The home-screen view is a snapshot.** Render off-screen, capture the result as a bitmap, then stop/destroy the engine. Do not keep a QuickJS runtime alive for every launcher widget.
6. **No direct bot networking from the launcher widget.** The `AppWidgetProvider` must not hold bot tokens or call a bot's HTTP API. Telegram's normal client update pipeline is the data transport.
7. **No automatic installation.** The user must approve the operating system's widget-pinning flow. Never silently place a widget.
8. **Do not promise instant or guaranteed background refresh.** Refresh depends on Telegram receiving the message-state update and Android allowing the app to process it. Always retain and display the last successful snapshot.
9. Follow the repository's existing architecture, minSdk/targetSdk, account model, dependency versions, UI conventions, and build tooling. Do not guess source paths or introduce broad unrelated refactors.

## 3. Existing Telegram capabilities to reuse

Telegram's Bot API supports HTML widgets in bot messages:

- `sendWidget`: sends the HTML document and initial state.
- `editMessageWidgetData`: changes `chat_data` and/or `public_data` for a widget in a message.
- `answerWidgetQuery`: answers a query made by an in-chat widget; it does not itself mutate widget state.
- `editSharedWidgetData`: updates the public state of a shared widget.

Important behavior to verify against current official documentation and this fork:

- Widget HTML is fixed when the message is sent. Ordinary data updates should not resend HTML.
- The bot changes widget state; the widget/client reads it.
- `chat_data` is message/chat-specific. `public_data` is shared state.
- Widget HTML and state have strict size limits; preserve server validation and do not increase client sandbox limits.
- Widget runtime has no arbitrary network access. Bot communication uses Telegram's widget request bridge, not direct HTTP from widget JavaScript.
- Confirm the exact MTProto schema/layer and update-dispatch path in this fork before coding. Do not invent server-side fields or assume an update is delivered until verified with a real bot.

**Important distinction:** existing message-widget APIs do not tell the bot that a user pinned a widget to their Android home screen. This prototype does not add that signal. The bot already knows the user/chat and message it sent; the client locally remembers which message was pinned.

## 4. User experience and showcase flow

### 4.1 Weather Bot flow

1. User opens the showcase Weather Bot and starts the bot.
2. Bot asks for a city and units, through ordinary bot messages or its Mini App. The bot stores preferences against the user's Telegram ID / private chat.
3. Bot calls `sendWidget` to send one weather widget message. HTML contains layout/rendering logic; initial weather values and city preferences are in `chat_data`.
4. Client renders the message normally in chat using its existing widget engine.
5. User opens that message's context/overflow menu and chooses **Add to Home Screen**.
6. Client asks Android to pin its generic Telegram Bot Widget provider. Android/launcher obtains user approval.
7. Once Android returns the new `appWidgetId`, client stores a local link from that ID to the source Telegram message and renders the initial snapshot.
8. Weather bot fetches weather from its own provider and calls `editMessageWidgetData` for that user's widget message when displayed state changes.
9. Telegram delivers the widget-state update through its normal client update pipeline. Client finds all locally pinned instances referencing that account/chat/message, renders a new bitmap, and calls `AppWidgetManager.updateAppWidget`.
10. Tapping the launcher widget opens the source bot conversation/message in Telegram. Configuration and richer interactions remain in the bot chat/Mini App for the first prototype.

### 4.2 Bot ownership and per-user data

The bot does not need the city sent on every refresh. It stores preferences on its backend, keyed by the authenticated Telegram user/private chat, and sends the resulting values in that message's `chat_data`.

For the weather demo:

- Use `chat_data` for city-specific and user-specific weather state because the widget is sent in a private bot chat.
- Use `public_data` only for information genuinely identical across every viewer/instance.
- Do not use shared state for user-specific city settings.
- Do not put bot tokens, API keys, or private credentials in HTML, `chat_data`, `public_data`, or the client.

The bot knows it sent a widget message to a user; it does **not** know whether the user actually pinned it. That is acceptable for the concept. The client owns the pinned-instance mapping.

## 5. Proposed client architecture

Use one generic Android `AppWidgetProvider` for all bot-provided widgets. Each Android `appWidgetId` stores a reference to a source Telegram message. Do not register one Android provider per bot or per widget design.

Names below are conceptual; follow existing repository naming and dependency patterns.

### A. Add-to-home-screen action

- Add an action only for supported bot HTML widget messages.
- Check that the device supports App Widgets.
- API 26+: use `AppWidgetManager.requestPinAppWidget` from a foreground Activity when supported by the launcher.
- Store a pending-install record before requesting the pin. Correlate the success callback's `EXTRA_APPWIDGET_ID` with that pending record; do not rely on callback ordering or a global singleton.
- On older Android versions or launchers without pin-request support, provide an explicit fallback: user adds the generic Telegram widget from the launcher picker, then selects the source bot message in a configuration screen.
- Never report success until Android confirms the widget was pinned.

### B. Pinned widget store

Persist one record per Android `appWidgetId`, scoped to the Telegram account:

- `appWidgetId`
- Telegram account identifier/index used by this fork
- source dialog/chat ID
- source message ID
- bot/user ID where available from the message sender
- widget HTML or a stable reference to the source message's stored HTML
- latest `chat_data` and `public_data` (or canonical serialized state)
- content hash / state revision if available; otherwise a local digest
- cached snapshot location and rendered size bucket
- last successful render timestamp and last error status

Use private app storage / the fork's normal persistence layer. Avoid duplicating large HTML strings and bitmaps in a database row when a file reference is sufficient. Do not persist bot tokens or secrets. Handle multiple Telegram accounts without mixing message IDs or cached state.

### C. Home-screen widget provider

- Implement one generic `AppWidgetProvider` and a small `RemoteViews` layout.
- The layout should contain an `ImageView` for the rendered bitmap and a native click target. For MVP, the whole widget opens the source chat/message.
- On `onUpdate`, render from the latest local cache. Do not make network requests from the receiver.
- On `onAppWidgetOptionsChanged`, request a new snapshot for the new available dimensions.
- On `onDeleted`, delete the corresponding mapping and per-instance cache.
- On app/account removal or logout, purge records and snapshots belonging to that account.

### D. Widget snapshot renderer

- Wrap the exact existing Telegram widget engine used by in-chat bot widgets.
- Render off-screen at the requested widget dimensions and appropriate density/theme.
- Prefer an existing renderer snapshot/export API if one exists. Otherwise investigate whether its Android host `View` can be safely measured, laid out, drawn into a `Canvas`, and captured as a `Bitmap`.
- Do not create a WebView or a second HTML renderer.
- Do not assume a renderer's view can be detached/reparented or rendered without an Activity; inspect its lifecycle and dependencies.
- Destroy the host/runtime after producing the bitmap.
- Set the bitmap using `RemoteViews.setImageViewBitmap()`.
- Bound dimensions and memory. Handle timeout, missing assets, invalid content, and bitmap allocation failures without crashing Telegram or the launcher.

**Primary technical risk:** verify off-screen capture of the existing widget engine in a small proof of concept before implementing pinning or persistence.

### E. Update bridge

- Trace the actual incoming widget-state update in the fork (expected conceptually to update a message's widget data).
- After the message model is updated, notify the pinned-widget manager.
- Match all local widget instances by the full tuple: Telegram account + dialog ID + message ID.
- Persist the latest state before scheduling rendering.
- Coalesce rapid updates. If revision 42 arrives while revision 41 is rendering, discard the stale render and render only the latest state.
- Do not fetch HTML again for ordinary state-only updates.
- If the message is not loaded in memory, use the normal client storage/update path; do not add a separate bot API network client.

## 6. Refresh and data flow

1. Bot backend fetches weather from its weather provider, ideally once per city/cache window rather than once per user.
2. Bot stores each user's city/unit preferences against that user's Telegram identity/private chat.
3. When displayed values change, bot calls `editMessageWidgetData` for that user's widget message and updates only `chat_data`.
4. Telegram sends the existing widget-state update through the normal Telegram update pipeline.
5. Client persists the new state, compares its digest/revision, and schedules one coalesced render per affected source message/size.
6. Existing widget engine renders the fixed HTML with the new state into a bitmap.
7. Client updates all local `appWidgetId` instances mapped to that source message.
8. If offline or rendering fails, keep the last valid bitmap and show stale/error information only when it can be represented safely.

Do not poll the bot from the launcher widget. Do not assume Android background execution is immediate or guaranteed. Push/update-driven refresh is the primary path; existing Telegram sync and OS scheduling are fallbacks.

## 7. Rendering approach and interaction limits

For Android, the initial concept is:

`Existing widget HTML + CSS + JSON state → existing Telegram widget engine → off-screen View/snapshot → Bitmap → RemoteViews.setImageViewBitmap() → launcher`

This avoids implementing an HTML-to-RemoteViews compiler and avoids embedding a WebView in the launcher.

Constraints:

- A bitmap is a flattened snapshot: HTML elements are not individually clickable or accessible.
- MVP interaction should be one native whole-widget tap that opens the source bot chat/message.
- Do not claim CSS animations, continuous JavaScript, or live DOM interaction on the launcher.
- Rerender on install, state change, resize, or relevant theme/configuration change; not continuously.
- Test accessibility. Provide a native content description derived from safe widget metadata/state where possible; document that bitmap text is not individually screen-reader accessible.
- Cache per appWidgetId and size bucket, with bounded bitmap dimensions and storage.
- Verify Android bitmap memory limits for the app's target SDK; treat system ceilings as limits, not targets.

## 8. Security and privacy requirements

- Treat all bot HTML, CSS, JS and state as untrusted input.
- Use Telegram's existing widget sandbox and strict validation. Never evaluate bot JavaScript in the app's main process or an unrestricted WebView.
- Preserve the engine's no-network policy. No external scripts, fonts, stylesheets, image URLs, fetch, XHR, sockets or arbitrary navigation from widget code.
- Keep existing sandbox memory, CPU, timer and paint limits. Do not increase limits to make a demo widget work.
- Do not expose bot tokens, API keys, Telegram session data, filesystem paths or arbitrary app intents to widget code.
- Only allow the native launcher click action chosen by the client: open the associated bot chat/message. Validate the stored source mapping before opening it.
- Use explicit, immutable `PendingIntent` instances with unique identity per `appWidgetId`; untrusted widget data must not choose a component or intent action.
- Isolate records by Telegram account and widget instance. Never copy one user's `chat_data` into another user's widget.
- Keep widget data in app-private storage. Clear it when the App Widget is deleted or its Telegram account is removed/logged out.
- If the source message is deleted, bot blocked, account unavailable, or widget cannot be rendered, keep the last valid snapshot with a clear stale/unavailable state or safe fallback. Do not crash the launcher.

## 9. Performance and lifecycle requirements

- Never render HTML on the main thread.
- Do not instantiate a host for every widget on every app launch. Render only on install, state change, resize, relevant theme change, or explicit local refresh.
- Coalesce updates by `(account, dialogId, messageId)` and discard outdated render jobs/results.
- Cache the latest bitmap by widget instance and size bucket. Avoid unnecessary copies.
- Bound bitmap width/height and total memory.
- Use full App Widget updates when replacing bitmaps; do not repeatedly append bitmap updates using partial updates.
- On process restart/reboot, render from persisted HTML/state or last cached bitmap without requiring an immediate network request.
- On removal, delete database records and bitmap files.

## 10. Explicit non-goals

Do not implement these for the contest prototype:

- Telegram server or Bot API server changes.
- A new bot API method for launcher-widget registration or installation notifications.
- A general bot-widget marketplace/catalog protocol.
- iOS WidgetKit support.
- Arbitrary browser-compatible HTML/CSS/JS beyond Telegram's existing widget profile.
- A second HTML renderer or custom HTML-to-RemoteViews compiler.
- WebView hosted inside the launcher widget.
- Continuous JavaScript execution, CSS animation playback, or real-time background polling in the launcher.
- Individual HTML element click handling after bitmap flattening.
- Shared-widget polling for the weather use case.
- Any guarantee that bot updates appear instantly while Telegram is force-stopped or prevented from receiving updates by the OS.

## 11. Implementation phases

### Phase 0 — Repository reconnaissance (no feature code yet)

- Identify Telegram Android fork/base revision, minSdk/targetSdk, architecture and app-widget support.
- Find the existing `messageMediaWidget` model, widget bubble renderer, `WidgetHost` integration, sandbox version, and MTProto update that changes widget state.
- Confirm a real `sendWidget` message from a test bot renders correctly in chat.
- Trace `editMessageWidgetData` from server update to in-memory message model and UI refresh.
- Record actual classes/files and existing abstractions in a short implementation note. Do not invent names or duplicate the engine.

### Phase 1 — Prove snapshot rendering

- Build a small internal test that loads an existing widget message's HTML/state into the exact existing host.
- Measure/layout it at explicit dimensions off-screen.
- Capture the host view into a bitmap and display it in a test `RemoteViews` widget.
- Verify on real devices, not only previews/emulators.
- Test transparency, fonts, images, dark/light theme, resize, host readiness, destruction, and bitmap memory.
- If capture fails, investigate the existing renderer's snapshot/export capability before proceeding. This is the main technical risk.

### Phase 2 — Pin a source message

- Add the message context action.
- Implement the one generic provider and pin/configuration fallback paths.
- Persist `(account, chat, message)` for the returned `appWidgetId`.
- Render the initial cached snapshot.
- Implement whole-widget tap-to-open-source-message.
- Support delete/unpin and account cleanup.

### Phase 3 — Live state mirroring

- Subscribe to the existing widget-state message update path.
- Match updates to pinned widget records.
- Persist, coalesce, rerender and update the launcher bitmap.
- Verify HTML is not resent or reloaded when only `chat_data` changes.
- Add stale/error states and safe last-known snapshot behavior.

### Phase 4 — Weather showcase bot and contest recording

- Implement a small bot backend using existing Bot API methods only.
- Let users select city/units through bot chat or Mini App.
- Send one weather widget message per user using `sendWidget`.
- Change weather values with `editMessageWidgetData` while keeping HTML fixed.
- Record: bot discovery/configuration → in-chat widget → Add to Home Screen → launcher snapshot → bot state update → launcher snapshot refresh → tap opens source bot chat.
- Clearly label the feature as a client-side concept prototype if contest requirements imply production server rollout.

## 12. Acceptance criteria

- [ ] A real Bot API `sendWidget` message from the showcase bot renders in Telegram chat using the existing engine.
- [ ] User can choose **Add to Home Screen** from that specific message.
- [ ] Android launcher confirms the pin; app associates returned `appWidgetId` with correct account/chat/message.
- [ ] Launcher shows a bitmap produced by the existing widget engine, not a separately recreated native weather layout.
- [ ] Bot changes only `chat_data` through `editMessageWidgetData`, and launcher snapshot updates when the client receives the corresponding server state update.
- [ ] HTML is not retransmitted or reloaded for ordinary weather data changes.
- [ ] Tapping snapshot opens the original bot conversation/message.
- [ ] Resizing launcher widget produces a correctly sized new snapshot.
- [ ] Removing widget and logging out/removing an account clean up correct local records.
- [ ] Failed render/network sync never crashes launcher and preserves last valid image.
- [ ] Demo does not depend on a Telegram server change, new Bot API method, or bot-install telemetry.

## 13. Required tests

At minimum, test:

- One user / one widget; one user / multiple widget instances; multiple Telegram accounts.
- Two users with different cities and different `chat_data` values.
- Bot update arriving while previous render is running; only newest state wins.
- Duplicate/no-op state updates; no redundant bitmap render.
- Bot message deleted, edited, unavailable, or account logged out.
- Widget resized, removed, restored after process death, and restored after reboot.
- Pin request accepted, unsupported, or declined.
- Empty/malformed/oversized state, invalid HTML, renderer timeout/crash, and bitmap-memory failure.
- At least one real Android launcher/device and one emulator. Verify minimum supported Android version and API 26 pin-request path.

## 14. Official references

Re-check these before implementation:

- [Telegram Widgets guide](https://core.telegram.org/bots/widgets)
- [Telegram Bot API](https://core.telegram.org/bots/api)
- [Telegram widget-sandbox repository](https://github.com/TelegramMessenger/widget-sandbox)
- [Widget sandbox integration](https://github.com/TelegramMessenger/widget-sandbox/blob/main/docs/integration.md)
- [Widget sandbox client checklist](https://github.com/TelegramMessenger/widget-sandbox/blob/main/docs/client-checklist.md)
- [Android App Widgets guide](https://developer.android.com/develop/ui/views/appwidgets)
- [Android RemoteViews API](https://developer.android.com/reference/android/widget/RemoteViews)
- [AppWidgetManager.requestPinAppWidget](https://developer.android.com/reference/android/appwidget/AppWidgetManager#requestPinAppWidget(android.content.ComponentName,android.os.Bundle,android.app.PendingIntent))

---

## Instructions to coding agents

Before changing code, complete Phase 0 and report exact existing classes, update events, renderer API, and build constraints. Then implement the smallest vertical slice in order: **existing message → pin request → bitmap snapshot → local state update → bot-driven data refresh**.

Do not start by building a general widget platform. Do not touch server code. Do not duplicate Telegram's widget engine. Keep the showcase path narrow, test each phase on a real Android launcher, and document any behavior that cannot be achieved with the current server/client protocol rather than simulating it as if it were real.
