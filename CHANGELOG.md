# Changelog

All notable changes to OpenZeekr are recorded here. OpenZeekr is a free, non-commercial
clean-room app and is not affiliated with Zeekr.

## [0.3.3] - 2026-12-27

### Fixed
- **Safe zones no longer behave backwards.** In 0.3.2 a safe zone could stop the car locking when you
  walked away somewhere else, and let it lock while parked at home. The app was using the car's
  location from the last time you opened it, which after a drive was the previous place. It now uses
  only an up-to-date location: the car's, if the app fetched it in the last few minutes, otherwise your
  phone's. If neither is available it takes a quick fresh fix from the phone. If it still can't tell,
  walk-away lock and approach unlock work as if no safe zone were set, so the car is never left open.
  (#114, #101)
- **Zeekr X Bluetooth key: a failed connection no longer gets stuck.** If setup with a Zeekr X failed
  part-way, the half-open link stayed up and blocked every later connect or calibration attempt until
  the car dropped it, which showed as "Status 257". The app now closes the failed link straight away so
  the next attempt starts clean. Calibration also retries properly now instead of showing an old error.
  Error messages now say which step of the key handshake failed, which helps us diagnose. Zeekr X
  owners, please send a new log on #3. (#3)
- **Auto-Sentry now arms whenever the car locks.** It used to arm only after a walk-away lock or the
  Lock button in the app, and even then it often failed: it asked for Sentry the moment the lock was
  sent, before the car reported itself locked, and the car refused. Now any lock counts: the widget,
  the watch, the lock-screen panel, the app, a walk-away lock, or the key fob and the car's own
  auto-lock while the app is open. It waits until the car reports locked, then arms once.
  Safe zones for Sentry still apply. (#96)
- **The home-screen widget shows the car's real lock state.** The Lock/Unlock tile used to remember
  only your last tap on the widget. It now updates whenever the car is locked or unlocked, however
  that happened. (#98)
- **Watch: lock and unlock work while your phone holds the car's Bluetooth key.** When the phone was
  connected to the car with Proximity unlock on (for example at home, where a safe zone pauses
  approach unlock), the watch refused to lock or unlock. It now passes the tap to the phone, which
  carries it out. The watch also no longer shows an hours-old lock state: when the state is out of
  date it says so and offers both Lock and Unlock. The message now says "Proximity unlock" instead of
  "Lock-on-approach". (#101)

- **Bluetooth key setup after switching region.** Key requests could stay on the region the app
  started with after you changed region or imported a config. They now always go to your current
  region. On Latin America accounts, an existing owner key is now found instead of the app trying to
  create a duplicate. Thanks @danielnzlz01. (#89)
- **Departure schedules work again.** You can now set Once or Cycle (weekly) departures, delete a
  schedule properly, and use Summer/Winter/Custom presets. Seat heating, seat ventilation and the
  heated wheel appear only if your car supports them. Thanks @wysie. (#104, #43)

### Changed
- **Waze police alerts use less data.** Polling now adapts to your speed and pauses while the car is
  parked. It polls sooner when you speed up, and never more often than your setting. Thanks
  @DonnySus. (#100)

### Security
- **Safer "Send to car" links.** Shared links are only expanded when they are Google Maps links over
  https, every redirect is checked, and the app connects only to public addresses. Other map links
  still work if the coordinates are in the shared text. Thanks @adamreisnz. (#58)
- **Tokens no longer leak into logs when a log line is cut short.** Thanks @adamreisnz. (#60)

## [0.3.2] - 2026-12-14

### Fixed
- **Android Auto no longer starts on its own, and is far more stable on the Zeekr 7X.** Android Auto now
  starts only when your phone actually connects to the car's audio - opening the official Zeekr app (or
  any other app) can no longer wake it up away from the car. On the Zeekr 7X (Bosch head unit) the
  connection now completes reliably, even with the phone locked, and the stuck head unit that used to
  need a two-wheel infotainment reboot no longer happens. (#90, #92)
- **Fewer permissions.** The app no longer asks for "Display over other apps", so strict banking apps
  no longer flag it, and "Physical activity" is only requested once you set up the Bluetooth key.
- **Car animation.** Drag the car to spin it and see it from more angles; the wheels now roll in step
  with your road speed and in the right direction. (#93)
- **The Bluetooth key no longer disturbs Android Auto.** The key's positioning beacon is now
  advertise-only, so the car's head unit can no longer latch onto it and interfere with Android Auto.

### Added
- **Zeekr X (BX1E) digital key over Bluetooth.** The Zeekr X uses a newer generation of the key
  protocol than other Zeekr models. The app now detects a Zeekr X by its VIN and speaks its dialect, so
  pairing and the certificate exchange complete; every other model is unchanged. This is new - please
  test and report on #3. Thanks to @dpincus and the testers on #3.
- **Open and close the tailgate, including over Bluetooth.** (#94)
- **Safe zones follow the car's location.** Auto-lock and walk-away lock now stand down entirely while
  the car is parked inside one of your safe zones.
- **The lock-screen key panel only appears near the car.** The double-press volume panel first checks
  that the car is in Bluetooth range, so it no longer pops up when you are nowhere near it.
- **PayPal** donation option alongside Revolut.

This release also includes the 0.3.1 sign-in fix.

## [0.3.1] - 2026-12-02

### Fixed
- **Sign-in works again (login outage fix).** On 2 December 2026 a Zeekr server-side change started
  rejecting the app's sign-in for everyone - the login step failed with an internal "user check" error.
  The app had been identifying itself with an outdated app build-name and a placeholder ("emulator")
  device name, which the server now blocks. It now presents a current app identity and your phone's real
  device model, so sign-in succeeds again in every region. Thanks to the zeekr_ev_api community for
  diagnosing the root cause.

## [0.3.0] - 2026-11-25

### Added
- **A completely new look.** The whole app has been redesigned with a cleaner, more modern interface,
  and a theme setting to pick Light, Dark, or Auto (follow the system). The classic dark cockpit look
  is still available if you prefer it.
- **Speed-camera HUD now works without a Waze key.** The fixed speed-camera overlay (from the open
  GATSO / OpenStreetMap feeds, including Brazil) runs on its own - you no longer need a Waze API key
  for it. A Waze key still adds the live police layer on top. The cluster shows "Cameras: N" in
  cameras-only mode.
- **Windshield / auxiliary HUD support.** Cars that route their secondary navigation projection to a
  windshield (auxiliary) display, rather than the instrument cluster, are now supported for the HUD.

### Fixed
- **Android Auto no longer starts when you are not at the car.** It now starts only when your car's
  Bluetooth is actually connected (and advertises Android Auto), so opening another app (e.g. the
  official Zeekr app) while away from the car can no longer wake the head-unit link.
- **Android Auto projection is far more robust.** The link to Android Auto is made self-clearing: if
  the car's Wi-Fi drops or the projection goes silent, the connection is closed cleanly so Android Auto
  frees up instead of getting stuck, and it reconnects on the next approach without needing a restart.

## [0.2.9] - 2026-11-23

### Added
- **Animated car on the Vehicle tab (Zeekr 7GT and 7X).** For these models the Vehicle tab now shows a
  rendered car, painted to match your car's real colour, that animates as you use the controls: doors,
  windows, frunk and boot open and close, the headlight flash plays, and it shows motion and a charging
  glow. It uses your car's steering side (right- or left-hand drive) so the near doors are the correct
  ones. Other models keep the classic hero card, and more models will follow.
- **Choose your own speed-camera feeds (Android Auto Enhancement).** The cluster camera and red-light
  alerts now pull from a list of open GitHub feeds you can edit in the Android Auto tab - add your
  region's feed (as owner/repo) with no app update needed. Brazil is included by default alongside the
  existing Europe/Canada feed, thanks to apgneto's open Brazil camera dataset.

## [0.2.8] - 2026-11-22

### Added
- **Android Auto Enhancement (optional, experimental; off by default).** A new tab that improves Android
  Auto on the car's screen. It adds EV routing to Google Maps, so Maps plans your route around the battery
  and charging, and it can show Waze police alerts on the instrument cluster in place of the secondary
  map. It is opt-in behind a single on/off switch and needs Android 13 or newer. It only ever starts when
  your car's Bluetooth connects and the head unit is a Zeekr - it only ever bootstraps against a Zeekr
  head unit, so a stray Android Auto device just does nothing. The Android Auto certificate it needs is fetched and kept
  current silently in the background; you are only shown a certificate button if it genuinely cannot be
  read. The tab walks you through the one-time Android Auto setup (enable developer settings, turn off
  Wireless Android Auto, start the Head unit server) with links to the guides.

### Changed
- **The bottom tab bar now scrolls sideways.** With the extra tab the navigation bar scrolls horizontally,
  with left and right arrows that appear when there are more tabs off-screen, so every tab stays reachable
  on any phone.

### Fixed
- **Sign-in no longer reverts your region to Europe.** On the Settings sign-in, choosing a non-EU region
  (for example Australia / SEA) could silently snap back to EU the instant you tapped Sign in, so the app
  logged in to the wrong servers and sign-in failed. Your chosen region is now kept. (#77)
- **Norwegian wording for walk-away lock.** The texts said "bortgang" (which reads as "passing away")
  instead of "avgang", with one approach line also phrased backwards. Corrected throughout. Thanks to
  Arnfinn Bakke for the catch.
- **Seat heating and cooling no longer snap back a level.** Cycling a seat through its levels quickly
  (for example low to medium to high to off) could leave it stuck on an in-between level: a slightly
  stale status update from the car would overwrite the level you had just set. The app now holds your
  choice for a few seconds after you tap and sends a single command once the taps settle, so a fast
  cycle to off goes straight to off. Thanks to David for the report.
- **The fridge now stays on in the app.** The fridge on/off state was forgotten whenever you left the
  Vehicle tab or the app went to the background, so the fridge tile snapped back to Off even though the
  fridge was still running. People then re-toggled it to match, which sent a real Off to the car and
  switched the actual fridge off. The on/off state is now remembered (like the temperature already was),
  so it survives tab changes and restarts. (#79) Thanks to the testers who reported it.

## [0.2.7] - 2026-11-21

### Added
- **Home-screen widget.** A resizable OpenZeekr quick-action widget for your Android home screen - a
  Lock/Unlock toggle, Trunk, Charge port, Flash + honk and a Sentry toggle - that fire straight to the car
  without opening the app. The buttons shown adapt to the widget's size (lay all five in a row when it is
  wide, stack when it is tall), the Lock and Sentry tiles flip to reflect your last action, and a command
  to a sleeping car reads "Car offline - move closer or wake it" rather than a raw error. Signed-out taps
  just say "Open app to sign in". (#69)
- **"Session rejected" banner with a one-tap re-check.** If the app keeps getting turned away by the
  server (an expired or wrong-region sign-in), the Vehicle screen now shows a calm banner explaining that
  this usually means the wrong region is selected, with a "Re-check now" button that retries straight
  away. No more silent failures where nothing works and nothing says why.

### Changed
- **Opening the trunk is now one tap, no confirmation.** The trunk tile fires directly, like lock/unlock.
  When your phone key is connected over Bluetooth (or on a powered tailgate) it reads "Open" and actually
  opens the boot; a cloud-only car that can only unlatch honestly reads "Unlock". (#69)
- **Approach-unlock and walk-away-lock now work fully offline.** Whether you are inside one of your
  exclusion zones (e.g. "Home") is now judged from your phone's own location first, instead of the car's
  cloud position. The phone is right next to the car as you walk away, so this needs no connectivity and
  works in a concrete garage or when the servers are down. The car's cloud position is used only as a
  fallback when the phone has no fix.
- **Much quieter diagnostic logs.** When HTTP logging is on, the app no longer dumps every request and
  response header (that was drowning the log). It keeps the request line, the result and its own summary
  lines, so the Bluetooth/proximity traces you actually need now survive in the on-device log.
- **Your country follows your account.** After sign-in the app adopts the country your account reports,
  so a non-EU user whose region defaults to a different country (for example an Australian on the
  Australia/SEA servers) no longer sees the wrong country code.

### Fixed
- **Sentry trusted areas no longer block your digital key.** A Sentry "trusted area" was being treated as
  a proximity exclusion zone, so a Sentry Home area silently switched off approach-unlock and walk-away-
  lock even when you had set no proximity zone at all ("proximity doesn't work"). The two lists are now
  fully independent: only the dedicated proximity exclusion zones affect the key; Sentry areas affect only
  Sentry.
- **The app stops hammering a dead server.** When sign-in is being rejected, the online heartbeat now
  backs off (waiting longer between tries, up to a few minutes) instead of retrying every 30 seconds
  forever. It snaps back to normal the moment it succeeds, or when you tap "Re-check now". This also
  spares the car's 12V battery.

### Notes
- **Car-side passive entry is run by the car, not the app.** The developer "Car-side passive entry"
  controls and the exclusion-zones screen now make clear that once you arm the car's own approach/walk-
  away behaviour, the car runs it everywhere - the app's exclusion zones cannot hold it back, so it can
  trigger at home too. Whether the car honours it at all depends on your market and firmware.

## [0.2.6] - 2026-11-18

### Added
- **Two more languages: Norwegian (Bokmål) and Arabic.** That brings the app to 27 languages. Arabic lays
  the whole app out right-to-left. Both follow your phone's language automatically.

### Security
- **Removed a hardcoded account token from the login path.** A contributed change in 0.2.5 left a real
  account token in the code as a login fallback. A login that cannot obtain a proper token now fails
  cleanly instead of falling back to it (which could have signed you in as the wrong account). If you ran
  0.2.5, sign out and back in to be safe.
- **Your password is never sent unencrypted.** Login now refuses to proceed if the password public key is
  missing, instead of ever falling back to sending the password in the clear. (#62)
- **The digital key is pinned to your car only after it proves itself.** The car's certificate is now
  pinned after the car has proven it holds the matching private key, not on first sight of a (replayable)
  certificate, and all pins are cleared when you remove the key. This closes a gap where a relay/fake car
  could have been pinned. (#54)
- **Config export leaves your login out by default.** Exporting your configuration no longer copies your
  account password or session tokens unless you tick a box; the clipboard copy is also flagged sensitive so
  modern keyboards keep it out of their history. (#61)
- **The Apple Wallet (CCC) pairing password is no longer written to the log,** and its clipboard copy is
  flagged sensitive. (#56)

### Fixed
- **Non-EU login works again (Australia / SEA, and others).** 0.2.5 reset the selected region back to the
  EU servers on every launch, so non-EU accounts could no longer sign in (they could on 0.2.4). The region
  and its hosts are now kept, and SEA/EU keep the account app-id they used before 0.2.5.
- **"Remove key" no longer claims success when it failed.** If the cloud revoke does not go through, the
  key is kept so you can retry, instead of wiping it locally while it stays valid on the car.
- **Sign-out clears more.** It now also removes the remaining session tokens, your saved home/work zones,
  the paired-phone identity and the auto-Sentry / proximity toggles, not just the main login. (#59)
- **Exporting your config asks first.** A confirmation now warns that the copied text contains your
  password, tokens and keys in plain text before anything is copied.

## [0.2.5] - 2026-11-17

### Added
- **OpenZeekr now speaks 25 languages.** The whole app is translated into Bulgarian, Croatian, Czech,
  Danish, Dutch, Estonian, Finnish, French, German, Greek, Hungarian, Irish, Italian, Latvian, Lithuanian,
  Maltese, Polish, Portuguese, Romanian, Slovak, Slovenian, Spanish and Swedish, plus Latin American
  Spanish and Brazilian Portuguese. It follows your phone's language automatically, and falls back to
  English everywhere else (including Ireland and Malta).
- **Set the walk-away lock distance on its own.** How far you walk before the car locks itself is now a
  separate "Lock distance" setting (Setup, next to the approach sensitivity), instead of being tied to the
  approach-unlock distance. The two are kept from overlapping so the car can't lock and unlock in a loop.
  (#44)

### Fixed
- **Latin America (Brazil) now works end-to-end.** Login, the API endpoints and Digital Key provisioning
  are fixed for the LA region (tested on a Zeekr 7X in Brazil): the right gateway and login parameters, and
  the newer LA production key / VIN crypto format. Thanks to apgneto for the fix and testing. (#48)
- **Charge limit now lands on exactly 60% / 90%.** Some slider stops were showing and sending 59% / 89%
  because of a rounding error; the limit now snaps to the clean value. (#46)
- **Trusted areas now go by the car's location.** The zones where approach-unlock and walk-away-lock are
  held off (home, work) are now checked against where the car is actually parked, not your phone's
  position, so they stay reliable even when indoor GPS drifts. Still an experimental feature. (#42)

## [0.2.4] - 2026-11-10

### Added
- **Share your car by email.** A new Car sharing screen (Security tab) lets you see everyone the car is
  shared with, share it with someone new just by entering their email, and revoke anyone's access - all
  without opening the stock Zeekr app. The person you share with gets an invite in their Zeekr app to
  accept.
- **Turn trip logging on or off, and export your trips.** The Journey log screen gains a "Record trips"
  switch and a CSV export with a date-range picker (last 30 / 90 / 180 / 365 days, or a custom range), so
  an export stays manageable even after years of driving. (#39)
- **Rapid cool / rapid heat.** One-tap buttons to quickly cool or warm the cabin. (#24)
- **Trusted areas can keep the car unlocked (experimental, not fully tested).** The geofenced zones you
  set for Sentry (home, work) can now also hold off walk-away auto-lock there, so the car stays unlocked
  on your own driveway. This one is new and not fully tested yet. (#42)

### Changed
- **Clearer "Car not in range" message** when a Bluetooth lock/unlock can't find the car, and it only
  hands off to background proximity scanning when you actually have an approach/walk-away feature on.
- **Password-manager friendly sign-in** and an updated build toolchain (Kotlin 2.1 / newer Compose). (#31)

### Fixed
- **Setting up a digital key on a shared car works again.** A regression had broken Bluetooth-key setup
  on cars shared to you (it was using the owner-only path and getting rejected); OpenZeekr now uses the
  correct shared-key path.
- **Departure schedules are no longer rejected as "too close to departure time."** A departure set days
  ahead was being refused by the car; it now sends a real next-occurrence time and takes effect. (#36)
- **Actions that need the car locked now say so.** Sentry and other lock-only functions no longer report
  success when the car is unlocked - OpenZeekr checks first and asks you to lock the car. (#41)
- **"Mark all as read" actually clears the badge.** It now marks every unread message across all inbox
  pages and categories, with on-screen confirmation.
- **Force-unlock panel no longer pops up when a call wakes the screen.**
- **Departure day picker** no longer clips Saturday and Sunday off the edge of the dialog.
- **The "Clear" button** in Settings no longer wraps to "Cle / ar".

## [0.2.3] - 2026-11-01

### Added
- **Separate switches for auto-unlock and auto-lock.** "Unlock on approach" and "Lock on walk-away" are
  now two independent options, so you can turn on one without the other.
- **Auto-enable Sentry when the car locks, with trusted areas.** Optionally arm Sentry every time the car
  locks on walk-away (or a manual lock), and define geofenced exclusion zones - home, work - where it
  won't. Add a zone from your current location, or by dropping a pin anywhere on a map with an adjustable
  radius. If your location can't be determined it errs toward NOT arming, so it never arms at a trusted
  spot by mistake. Lives in the Security tab, next to the manual Sentry toggle.
- **Lock-screen volume shortcut (opt-in).** Control the car without unlocking your phone: on the lock
  screen, double-press Volume Up to unlock the car and Volume Down to lock it. A small panel shows the
  gesture plus an "Unlock phone" button; face unlock still works and closes the panel instantly. Only
  available when a secure screen lock is set, and gated behind a clear warning - anyone holding the locked
  phone who knows the gesture can open the car.
- **Approach-unlock and walk-away-lock now work on phones without a wake-up motion sensor.** These phones
  previously couldn't reliably notice you walking up to or away from the car in the background. OpenZeekr
  now uses the significant-motion sensor, and - while you're in the car - treats the car's Bluetooth
  (hands-free) disconnecting as you step out as a fast "you've left" signal, so it doesn't have to keep
  the CPU awake while you drive.
- **Per-category notifications.** Car messages now arrive on separate channels - charging, security,
  vehicle, updates, service, news - so you can silence any one of them independently. (Thanks calvinbui, #33.)

### Changed
- **Zero background cost when proximity is off.** With both approach-unlock and walk-away-lock disabled,
  OpenZeekr stops all background scanning entirely; manual lock/unlock just connects on demand.
- **The car-location map follows the car live.** It updates as the car moves without leaving and
  re-opening the tab.
- **Sign-in works with password managers.** The email and password fields now expose autofill and
  Next/Done keyboard actions. (Thanks calvinbui, #30.)

### Fixed
- **No more false auto-lock while you unload the boot.** A brief signal dip from your body blocking the
  car as you stand at the tailgate no longer fires a walk-away lock a few steps away; it waits until
  you've genuinely moved off.
- **Walk-away lock is now verified, and retried if a door was open.** The car's "locked" reply only means
  it received the command, so OpenZeekr now checks the car actually locked. If a door or the boot was
  open it warns you and locks the car automatically once it's closed (within a few minutes), and Sentry
  only auto-arms once the car is confirmed locked.
- **Unlock when you return to the car without having left Bluetooth range.** If you parked, stepped a
  short way off and came back (a petrol station, for example) without the connection ever dropping, the
  car now unlocks on your return instead of staying shut.
- **No more repeated "Sentry armed" notifications** at the same spot.
- **The car pin no longer drags around when you touch the location map** - it's a display pinned to the
  car, not a movable marker. (The movable pin + radius circle is now the map picker for Sentry zones.)
- **Correct colour for the 7X "Shadow Blue (including silver roof)" paint.** (Thanks calvinbui, #32.)
- **Clearer phone-placement prompt** in the first digital-key calibration step. (Thanks calvinbui, #29.)

## [0.2.2] - 2026-10-22

### Added
- **Wear OS watch: battery, climate and charging, not just lock/unlock.** The watch app now shows a
  dashboard-style charge gauge around the screen - live battery percentage and range, coloured by
  level (green when high, through yellow and orange to red when low) and filling bottom-left to
  bottom-right as a car gauge does.
- **Climate from your wrist.** Set a target temperature with - / + and turn the A/C on or off with a
  single switch that follows the car's actual state.
- **Charging from your wrist.** Open or close the charge port, and once the port is open and the
  cable is plugged in, start or stop charging - each button reflecting what the car is doing.
- **Lock as a slide switch.** Lock and unlock are now one switch that shows whether the car is
  locked, and flips as soon as you act.
- **The watch keeps working when the car is offline.** Lock and unlock run over the watch's own
  Bluetooth key and stay available even when the car has been off the network for days; climate and
  charging (which need the cloud) grey out until the car is reachable again, instead of looking
  available and silently failing. The watch sends those through your phone, so no account or keys
  ever live on the watch.

### Fixed
- **Charging speed shows during DC fast charging.** On a DC charger the app showed "Charging" with
  no kW figure, because the DC charger's current and voltage were never read from the car's status.
- **Background detection recovers if the phone's Bluetooth drops it.** If the phone's Bluetooth chip
  stopped the background search for the car, OpenZeekr never restarted it until the app was
  restarted. It now re-arms itself. (Thanks to clydebarrow, PR #25.)
- **Unlock on approach works with the phone locked (Samsung and others, #21).** When the phone had
  been locked for a while, reconnecting to the car could silently wait until you woke the screen, so
  the car only unlocked once you unlocked your phone. Reconnecting now works with the screen off,
  including when you were using the phone and then put it in your pocket.- **Faster, more reliable reconnects.** OpenZeekr now connects straight away when the phone's
  Bluetooth spots the car, without a second search. It stops trying an old car address once the car
  has changed it, and gives up on a stalled connection attempt after 12 seconds instead of waiting
  much longer.
- **The key connection is checked while you walk up, not at the door.** Approach unlock now confirms
  the car still accepts the key session as you approach, and refreshes it early if not, instead of
  failing and reconnecting when you reach the handle.

### Changed
- **Proximity now follows your walking.** When you start walking, OpenZeekr listens for the car at
  full speed (so it is noticed within about a second, phone in your pocket), easing off after five
  minutes of walking and stopping completely 30 seconds after you stop. While you stand still it does
  nothing at all, so it uses no battery; walking with the car in range, it keeps the connection ready
  to unlock as you arrive and to lock as you leave.
- **Debug logs keep 10 times more history** (5000 lines), so a log sent after a problem covers the
  whole walk away and back. Use "Share" to send it; long logs are too big to copy.

## [0.2.1] - 2026-10-09

### Fixed
- **Digital Key works again on current phones - and repairs keys the old version stranded.**
  Zeekr recently dropped some older phones (including the Pixel 6a) from the list of models allowed
  to hold a Digital Key on the 7GT. Any key OpenZeekr had created under the old phone identity was
  left stuck on Zeekr's servers in a half-created state that could never activate and that retrying
  could not fix. OpenZeekr now presents a currently-supported phone identity, so Digital Keys
  provision normally again.
- **Automatic broken-key repair.** When setup finds one of these stranded keys bound to your device,
  OpenZeekr now deletes it and creates a fresh one automatically - instead of trying, and failing, to
  reuse it. No manual delete-and-retry needed. Repair only ever touches a stuck key that belongs to
  your own device.
- **Digital Key setup no longer fails after a server rate-limit.** If Zeekr's gateway throttled the
  key-creation request while the key was in fact created, setup used to stop with an error. It now
  recognizes that the key already exists and carries on.
- **Software updates on shared accounts.** Checking for and installing updates is an owner-only
  action on Zeekr's side. Shared (non-owner) accounts used to see a confusing "Current version:
  Unknown"; the Updates tab is now hidden for shared accounts, with a clear "managed by the car's
  owner account" message as a safety net.
- **Session expiry is handled cleanly.** When your sign-in expires, OpenZeekr now drops you to the
  sign-in screen with "Session expired - please sign in again" instead of silently retrying with a
  dead token.

### Changed
- **Reported device identity updated to a modern Pixel (Pixel 7 / Android 16).** This is only what
  Zeekr's backend sees when checking Digital Key eligibility and looking up calibration; it changes
  nothing about your actual phone.

### Developer tooling
- A dev-only (developer mode) **Cancel update** button to abort an update assignment that froze
  mid-install and is blocking remote control. The request is validated live, but a deeply stuck
  assignment may still need Zeekr or a dealer to clear it server-side.

## [0.2] - 2026-10-02

### Added
- **Software updates - the full flow.** The Updates tab now drives your car's software update end to
  end, like the official app: it shows the available version and release notes, follows the car's
  **download progress live** (with a percentage), and lets you **Install now** or **Schedule install**
  for a later time. While an install is scheduled you can still install it now or pick a different time.
- **Live update status.** Once an update is downloading or installing, the tab tracks the whole
  lifecycle on its own - Downloading, Ready to install, Vehicle self-check, Installing, Finalizing,
  Installed - updating in real time from the car's own status pushes, with no need to tap Refresh.

### Changed
- The Updates tab loads the current update status automatically when you open it.

### Developer tooling
- Cross-platform `verify` Gradle tasks (build + test + lint), a baselined Android Lint gate, an
  `.editorconfig`, and a toolchain preflight that fails early with an actionable message on a wrong
  setup. Thanks to Erik Günther. (Lint runs under `verify`/`check`, not the normal app build.)

## [0.1.9] - 2026-10-01

### Added
- **Live speed on the hero card.** When the car is being driven, the home card shows the
  current speed; while it's parked you get the normal card. Updates refresh faster while
  driving (and only while the app is open).
- **Software updates tab (experimental).** A new "Updates" tab checks whether your car has a
  new software version available. It's under development - it can only check for now, not
  install - and on most setups the check needs credentials it won't have, so it may be
  unavailable.

### Fixed
- **Crash on startup (introduced in 0.1.8).** On setups without the optional inbox
  credentials (which most people don't have), the app could crash right after the main
  screen. Those overseas-app features are now simply unavailable when the keys aren't set,
  instead of taking the app down. Thanks to Fredrik for the report and diagnosis.
- **Approach unlock** now triggers when you reach the car even if your phone had already
  connected to it as you walked up. Previously it only unlocked if the key was still linking
  at the moment you arrived, so walking up to an already-connected car often did nothing. It
  still unlocks only once per approach and re-arms after you walk away.
- **Rear seat ventilation** buttons no longer show on cars that don't have the feature (e.g. a
  7GT with heated-only rear seats). The Climate tab now follows the car's actual fitted
  ventilation zones instead of a generic four-seat layout. Thanks to Atarinside (issue #20).

### Changed
- **Walk-away auto-lock** now waits until you've clearly left the car before locking - it was
  locking too soon, as little as a step back from the door. The unlock and lock points now use
  one consistent gap (calibrated or not).
- **Calibration** step 2 now says "the driver's side" instead of "to the left", so it's correct
  on right-hand-drive cars (left for LHD, right for RHD).
- **Bottom navigation** adapts to the screen: it keeps labels where there's room and falls back
  to clean icons on smaller / large-display screens, so the tabs never crowd.

## [0.1.8] - 2026-09-30

### Added
- **Approach unlock & walk-away lock.** The car can unlock as you walk up to it and lock
  itself as you walk away, over the BLE digital key. Because every phone-and-car pair is
  different, this is set up with a quick, one-time **"Calibrate at your car"** walk in the
  **Key** tab: you stand at four spots around the car once and OpenZeekr learns your phone's
  real signal at the door and at ~6 m. Approach unlock stays off until you've calibrated, and
  the sensitivity (very close / close / far) is then based on your measured distances instead
  of one-size-fits-all guesses. The digital key itself still sets up from your account with no
  car present - only approach unlock needs the at-car walk.

### Changed
- **Bottom navigation** now shows every tab at once on any phone - tabs are no longer pushed
  off the edge of the screen where they can't be found.
- **Scaling on any phone.** The home dashboard, stat row and control tiles now fit correctly
  on phones with a large display size or font size, instead of wrapping or clipping (e.g.
  "Locked" or "578 km" splitting across lines).
- The **donate link** in Settings now opens when tapped.
- Passive-entry setup and proximity calibration are consolidated in the **Key** tab.

### Fixed
- **Paint colour.** Cars (for example the 7GT) no longer show the wrong colour - the real
  exterior paint is read from your account and is matched even when the colour name comes back
  localised.
- **Car name.** The top bar now shows your car's real name or nickname (including a name you
  set in the official app) instead of an internal model code.
- **Charging speed.** Three-phase AC charging now reports the correct power (about 11 kW)
  rather than a third of it.
- **Windows tile** now uses a car-window icon instead of the Windows logo.
- **Notifications badge.** The unread count now goes down as you read messages or tap
  "mark all read" - previously it could stay stuck at the total.
- **Login.** A clearer message when an account can't be found in the selected region, instead
  of a bare error code.

### Digital key
- Fixed the constant Bluetooth **pairing-request buzz** some phones got near the car. Pairing
  is now used only briefly during calibration and is cleared straight afterwards.
- Self-calibration now completes under OpenZeekr's own key - the groundwork that makes the new
  at-car approach-unlock calibration possible.

## [0.1.7] - 2026-09-24

### Added
- **Multi-car switcher.** Switch between every car on your account (owned and shared)
  from the car-name dropdown in the top bar. The hero card, live status, capabilities
  and remote controls all follow the selected car. Cars can be renamed individually.
- **Accept shared cars in-app.** When someone shares a car with you, OpenZeekr now shows
  an Accept / Decline prompt (with the owner, model, granted access and expiry) so you no
  longer need the official app to accept. There is also a "Check for shared cars" button
  in Settings.
- **Fridge / cool-box control.** On/off plus a target-temperature sheet, for cars that
  have the powered fridge.
- **Sun-shield control.** Rear sunshade open/close (e.g. on the 7X), matching the stock
  app's "Sun-shield".
- **Vehicle stats card.** Odometer, distance and time until the next service, and the
  12 V auxiliary battery voltage (shown amber when low).

### Changed
- The charge tile is now labelled **"Charge & more"** so it's clear it opens all the
  charge settings (charge limit, scheduled charging, battery pre-conditioning, and
  port open/close), not just the port.
- The quick-action grid reflows into clean rows of four - controls a car doesn't have no
  longer leave a hole, and a short final row is centred.
- Each car now renders with the correct model artwork and colour for its VIN.

### Fixed
- The hero card now shows the correct car when switching vehicles - previously it could
  keep rendering the first car's model and colour for every car on the account.
- The fridge tile is no longer shown on cars that only send fridge *alarms* but have no
  remote fridge control (a false positive).
- Sunroof and sun-shield controls now appear only when the car actually supports them.
- When a shared car's access ends, it is removed from the switcher and the top bar no
  longer stays stuck showing the removed car's name and VIN.

### Digital key
- Removed the experimental pairing frame introduced in 0.1.6 that could corrupt the car's
  stored key and break entry/start. Real pairing data is device-native and cannot be
  faked, so OpenZeekr no longer sends it.
- Fixed key-slot exhaustion: removing and re-sharing a key now frees the slot correctly.

## [0.1.6] - 2026-09-23
- SEA / Australia login support, logout-then-relogin fix, and gzip response handling.

## [0.1.5] - 2026-09-23
- Capture and share the login logs from the setup screen; fix the setup spinner buttons.

## [0.1.4] - 2026-09-22
- Share the log as a file, shared-account key minting, handshake-drop fix, 16 KB alignment.

## [0.1.3] - 2026-09-22
- Confirmed self-healing lock/unlock, handshake and scan fixes, security hardening.

## [0.1.2] - 2026-09-19
- Early beta.
