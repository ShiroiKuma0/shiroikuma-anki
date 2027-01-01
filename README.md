<div align="center">

<img src="AnkiDroid/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="120" alt="白い熊 暗記 icon" />

# 白い熊 暗記 (shiroikuma-anki)

**AnkiDroid in yellow on black, every screen of it — with working video, 169 settable colours, a font engine, and Japanese throughout.**

A fork of [AnkiDroid](https://github.com/ankidroid/Anki-Android) with **major additions**: a native fullscreen video player for `[sound:]` tags, yellow-on-black theming of every screen with 169 individually settable colours on a folding, reorderable settings page, its own file dialog and share dialog, role-based external fonts, deck-list density control, a category-based Export/Import of the whole collection and every setting, a headless backup surface that lets a sister app back up every setting and restore it onto a wiped phone — pointing the app straight back at a collection that never left shared storage — a sync door that keeps a 言語島 (Language Islands) deck in step with 白い熊 自由作業盤, and **not one tracker**.

Installs **side-by-side** with official AnkiDroid (app id `shiroikuma.anki`).

**📥 Latest release: [`2.26.0alpha20+004`](https://github.com/ShiroiKuma0/shiroikuma-anki/releases/latest)** — [all releases & APK downloads »](https://github.com/ShiroiKuma0/shiroikuma-anki/releases)

</div>

---

## 🎬 Video that actually plays

Upstream AnkiDroid broke video in `[sound:]` tags ([issue #20668](https://github.com/ankidroid/Anki-Android/issues/20668)): the WebView blocked `file://` sources from its old `http://127.0.0.1` base URL, and short clips still get misclassified as audio. Upstream has since closed the issue without a fix of its own. This fork restores the pre-2.17 behavior with a **native fullscreen video player** — video tags are classified by file extension alone, render a play button on the card, and open in a dedicated `VideoPlayerActivity`.

## 🖤 Black and yellow, every screen

Not a coat of paint on a few screens: **every surface of the app** follows one set of rules. Buttons are **outlined pills**, never filled — the main action of a block heavier, a delete button red. Switches are an **outlined pill with a dot**. Dialogs are framed black panels with pill buttons. Popup menus are columns of full-width pills, each with an **icon coloured by what it does** — green to study and sync, blue to write, cyan for decks and cards, orange to share and export, magenta to suspend and bury, red to delete. Settings screens, the navigation drawer, bottom sheets, the message bar and both study screens' answer buttons follow suit, and the web pages from Anki desktop (deck options, statistics) take the same colours. **Cards stay exactly as your note templates draw them.**

Upstream's screens are not edited for it: a theme overlay points every colour AnkiDroid and Material read at the fork's colour roles, and the stored colours are laid over them at run time — so the look survives every rebase onto a new upstream.

## 🎨 169 colours, each one settable

A dedicated page — reached from Settings, from a drawer entry, by long-pressing the toolbar hamburger, or by long-pressing the deck picker's top-right ⋮ — where **every kind of text, frame, ground, icon, divider and control state is a colour of its own**, set with swatches, sliders, a hex field and a live preview. The defaults are pure yellow `#FFFF00` on black; a colour you never touched follows the foundation colours, so changing the accent moves everything you did not set separately.

The page is a **folding accordion**: every section starts folded, a grid of small chips on top jumps straight to one, and **long-pressing a chip drags it** to reorder the sections, live. Sections follow the surfaces — Buttons, Dialogs, Switches, Menus, Lists, Bars, Navigation drawer, Deck list, Study screen, Card browser, Settings screens, Web pages and more — and Maintenance resets the section order or every colour at once.

## 🌐 App language, first on the page

The fork's settings page opens with **App language**: a picker with 日本語 and English pinned on top and, below them, only the languages AnkiDroid is really translated into — 25 instead of upstream's 82 — each with its flag, its own name, its country and its tag. The choice is for this app only and survives an update. Everything the fork adds is **fully translated into Japanese**, down to the label of every colour.

## 📂 Its own file dialog

Every save, open and choice of a directory goes through **one dialog**, not through Android's picker: five looks of the list, four orders, several storages, a path typed by hand, several files marked at once. Its **search** walks everything below the open directory and finds files by name, by the **tags, codes and years in their names**, or by a regular expression, and narrows the results with filters that can be dragged and pinned. Without all-files access Android's picker steps in, so nothing ever fails for it.

## 📤 Its own share dialog

Sharing an exported deck opens a **dialog of pills in your order**, not the system's sheet. Hold a pill to move it, hide its app, or edit it: another name, another icon — a glyph, the icon of any installed app, a picture of yours — and a colour of its own. Sister apps can offer **direct targets**, such as a single chat, as pills beside the apps.

## 🔤 Role-based fonts

Three independent font roles — menu, deck list, settings — each loading an **external ttf/otf** of your choosing (picked in the fork's own file dialog), with per-role text size and weight. CJK-aware: deck rows use a tight line-height cap so ideographic font metrics don't push rows apart.

## 📏 Density down to zero

Deck-list line padding is a slider that goes all the way to 0 — every 48dp minimum in the row layout is removed so rows can genuinely touch. Fit twice the decks on one screen.

## 💾 Export / Import — the collection and every setting

The first section of the UI page opens a category-based Export/Import panel: tick what travels — the **whole collection** (a backend `.colpkg`, with an *Include media* toggle informed by a live count of your media directory's files and size), the fork's **UI colours & fonts** (including the font files), the **control bindings**, and the remaining **AnkiDroid settings** — and everything lands in one zip in your chosen export directory. The directory is remembered, queried on page open for the latest export, and a one-tap export shows a live progress meter (media counts, then a byte meter) with a working *Cancel export* button. Import applies exactly the categories you tick and offers a clean restart. Account credentials are deliberately excluded; the collection location travels, so a restored install finds its collection.

## 🤖 Backed up without being touched

The same export runs **headlessly**, so an automation app can back this one up unattended — as one of many, in a single sweep — and a companion app can restore it onto a freshly wiped phone. What travels is **the settings, never the collection**: the collection lives on shared storage and survives a reinstall on its own, so a restore writes nothing but the app's own preferences and font files — nothing on shared storage, and no all-files access needed — and it brings back the **collection location**, so the app finds the collection where it always was. It answers out of the box: there is nothing to switch on and nothing to paste, because a pasted secret is exactly what a factory reset destroys. An authorization token still exists and can be demanded, but it is opt-in rather than the gate; the master switch remains, so one app can still be closed off. Anything that moves actual data goes through a separate door that **identifies its caller** from the framework — an exact package name, the uid the kernel reports, and a pinned signing certificate — and the backup travels through a file descriptor the caller opens, never a path, so it lands *inside* the caller's encrypted, checksummed archive rather than beside it in plaintext. Callers can enumerate the exportable categories, pick a subset, override the destination, and watch progress arrive as **real counts** — categories done, bytes written — never a percentage, with a heartbeat so a long single step is never mistaken for a dead app. The enumeration also **says which items start ticked**, so a backup picker never has to guess. Each reply also names where the job wrote or read — the app's private data directory — beside the result, failures included. A running export can be **stopped from outside**, and a stopped one leaves the backup directory exactly as it found it — no short archive, no stray file. What comes back is an ordinary backup zip, restorable from the panel like any other, named the way every sister app names its own so they all sort together in one directory.

A restored install has everything but permission, so the app **asks for all-files access at the start**, before anything looks at the collection: *Grant* opens Android's page for it, and *Not now* lets a phone that will not grant it open the app all the same.

## 🏝️ 言語島 sync

白い熊 自由作業盤's 言語島 suite writes islands of sentences, translates them and voices them in Japanese and English; this app is where they are reviewed. After every edit there, the suite syncs the `Language Islands` notes here through the same caller-checked door the backups use. New sentences become notes, edited ones are **updated in place, so their review history survives**, removed ones are deleted, and each island gets its own pair of decks — Recognition under `言語島々::認識`, Production under `言語島々::製作` — renamed when the island is. A one-time adoption takes over an existing hand-made deck note by note, keeping every review and putting misfiled cards where they belong. Audio is stored under content-hashed names, and files nothing uses any more go to the media trash. Every sync is a single undo step, and only the notes the suite owns are ever deleted.

## 🚫 Zero trackers

Upstream reports crashes with ACRA, which uploads the stack trace, 500 lines of logcat, your whole preferences file, your device details and a persistent install UUID to a server. This fork does not ship it — not switched off, **not there**: the dependencies, the reporter, the report dialog, its separate process and the report URL are all removed, and the built APK contains zero occurrences of the string `acra`. Crash reporting still exists as a seam, but it writes to the log and stops. The two settings that only fed it — *Error reporting mode* and *Send exception report* — are gone with it, because a switch controlling nothing is worse than no switch. A test in the build fails the moment a rebase brings the library back.

## 🖤💛 Fork identity

Black-and-yellow traced launcher icon and a black splash screen (including the Android 12+ splash API). The app id `shiroikuma.anki` keeps permissions and provider authorities separate, so it coexists with the official build on the same device — and the public card API answers under that id too (`shiroikuma.anki.flashcards`).

---

## Built on AnkiDroid

A fork of [AnkiDroid](https://github.com/ankidroid/Anki-Android) (app id `shiroikuma.anki`, so it coexists with the official build), the semi-official Android port of the open-source [Anki](https://apps.ankiweb.net/) spaced-repetition flashcard system. All credit for the app itself goes to the AnkiDroid maintainers and contributors. The code remains under the [GPL-3.0 license](COPYING) (with the [AGPL-3.0](https://github.com/ankitects/anki/blob/main/LICENSE) Anki backend and the [LGPL-3.0](api/COPYING.LESSER) AnkiDroid API).

The fork lives as a clean commit stack on the `custom` branch, rebased onto upstream as it moves; `main` mirrors `upstream/main`.

## Building

```bash
git clone git@github.com:ShiroiKuma0/shiroikuma-anki.git
cd shiroikuma-anki
git checkout custom
./gradlew :AnkiDroid:assembleFullRelease -x lintVitalFullRelease
```

The release APK is split per ABI; the arm64-v8a artifact is the one published here. Signing uses the standard AnkiDroid env-var hooks (`KEYSTOREPATH`, `KEYSTOREPWD`, `KEYALIAS`, `KEYPWD`). The fork's own builds go through `tools/shiroikuma/build.sh`, which raises the build counter and version code kept in `gradle.properties`, reads the signing values from a `keystore.properties` that is never committed, and checks the APK before staging it. Every release is described in [`CHANGELOG-shiroikuma.md`](CHANGELOG-shiroikuma.md).
