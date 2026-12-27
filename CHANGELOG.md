## 1.30.0 — 2026-12-27

- New languages: Dutch, Polish, Indonesian, Japanese, Korean, Turkish, Vietnamese and Greek. All texts are translated, 16 languages in total. Players get the language of their Minecraft client automatically or pick one with `/language`. Vystorm Core 0.92.0 has the same languages for its own menus and the language selection.

## 1.29.0 — 2026-12-26

- Needs Vystorm Core 0.91.0 or newer.
- YAML error handling for config.yml and boards.yml now comes from Vystorm Core. A broken file is still left unchanged, the console and `/boards reload` name its line and column, and the last working settings and boards stay in use.

## 1.28.0 — 2026-12-23

- `/boards` (the list of saved boards for admins) can open as an HTML screen with Vystorm Core 0.90.0 or newer: every board with a small preview of its first page, its size and place, an Edit button, "New board" and a search field, eight boards per page. Clients that cannot show it, and older Core versions, get the button list as before. Switch: `page-editor.html-picker` (on).

## 1.27.1 — 2026-12-22

- config.yml: every setting now has a short explanation in plain English, which the config editor (/vadmin config) shows as well. No setting, default or behaviour changed, and an existing config.yml is kept as it is.

## 1.27.0 — 2026-12-20

- Page editor (`/boards edit`): simpler and easier to read. Short tab names (Pages, Edit, Areas, Fixed) that are no longer cut off; the page details lose the element badge and page count that the list already shows; "Duplicate", "Move up" and "Move down" fit on one row; the text field and the seconds-per-page field have short names. The bottom row now starts with "Review and apply" and ends with "Discard draft"; "Back to pages" only shows when you are not on the Pages tab.
- New board menu: an "Edit a board" button opens your saved boards (it replaces the line that named `/boards edit NAME`); width and height no longer repeat the 1-16 range the fields already enforce.
- `/boards` board list: "New board" comes before the search, and the page buttons say "Previous page" and "Next page" (they said "Move page earlier/later").
- Rankings window from the player menu: the back button says "Back" (it said "Back to pages").
- Requires Vystorm Core 0.88.0 or newer.

## 1.26.0 — 2026-12-17

- New `/boards ranking BOARD`: pick any ranking the Vystorm plugins on your server offer (skill levels, money, veins mined, races ...) and the board shows its first places. Nothing to write in boards.yml.
- Inside: the code is split into smaller parts by feature, the way Vystorm Core is. Apart from the points above, commands, permissions, configs and saved data stay the same.
- Requires Vystorm Core 0.88.0 or newer.

## 1.25.0 — 2026-12-16

- Runs on Folia. Boards, clicks, votes, guestbooks and rankings work there; boards built from real item frames are put up and taken down by the part of the world they hang in. Scoreboard rankings (`objective:`) stay empty on Folia, which has no scoreboards (one line in the console).
- Requires Vystorm Core 0.88.0 or newer.
- Elements can depend on the viewer with `if:`: `if: "%vault_eco_balance% >= 1000"`, `if: "{world} == world_nether"`, `if: "%luckperms_primary_group_name% != default"` or just `if: "%some_flag%"`. Numbers compare as numbers, text without case, `contains` looks inside; works together with `permission:`. A placeholder that cannot be filled in makes the condition false, never an error.
- `/boards import BOARD decentholograms|fancyholograms HOLOGRAM` puts the text of a DecentHolograms or FancyHolograms hologram on an existing board (centred lines, several hologram pages become board pages, colour codes become MiniMessage). Item, head and entity lines are skipped and counted. Players get a confirmation first; the hologram files are only read.

## 1.24.4 — 2026-12-12

- Minecraft 1.20.6 only: the "New board" menu works again. Its buttons did nothing and every click wrote an error to the console; `/boards create` was not affected.

## 1.24.3 — 2026-12-12

- `/boards create` from the console now shows the console usage (with world, position and facing) when the width or height is not a number.
- Fixed the Russian and Brazilian Portuguese texts that called Minecraft blocks "city blocks" when a board needs a wall.

## 1.24.2

- Requires Vystorm Core again (the no-Core Lite mode was removed).

## 1.24.1 — 2026-12-06

- A broken boards.yml now keeps live boards online. Reload also retries repaired poll, ranking and guestbook files.
- Admins can save drafts for different boards independently. Duplicating a page copies its buttons.
- Applying a photo slideshow removes the previous buttons. Newest and photographer feeds show published photos by default. Use all:newest or all:player:NAME to explicitly include private photos.

- Board clicks follow the picture on the clicked tile. Page selection survives reconnects. Daily button waits survive restarts, and irreversible votes ask for confirmation.
- Guestbooks keep older signatures, count the full book and show eight entries at a time. Signing starts the wait only after acceptance.
- Entity walls repair missing maps and outdated frames. Placement checks also detect packet walls.
- The editor supports fixed text, larger existing layouts and full-resolution tile previews. Unsaved drafts survive reconnects during the same server run.
- Set number-source-locale to match numeric placeholders or animated-images.overflow to sample a long GIF. The tutorial setting now applies on reload.

## 1.24.0 (2026-12-03)

- Use `/boards` or `/vboards` to search saved boards or start a new one. The editor protects changed drafts, lets you add voting, guestbook and navigation click areas, and highlights their bounds in the preview.
- Board removal, photo replacement and guestbook moderation now ask for confirmation. Guestbook removal keeps targeting the same signature when new messages arrive. Signing and chest editor text fields use the compatible dialog.
- Open My rankings in the player menu or view someone’s places from their player icon. Poll results include deadline controls. Unknown poll IDs and incomplete board coordinates now give feedback before anything changes.

- Boards now starts in Lite mode when Vystorm Core is missing, disabled or older than 0.65.0. To display the live player count, sneak and right-click an empty item frame with an empty map in your main hand. You need the board admin permission. Existing boards with saved maps also show their background, public text and shapes. Install or update Core and restart for the board editor, menus and packet displays.

## 1.23.0 (2026-11-29)

- With Vystorm Core 0.74.0 or newer and Vystorm Protect, open **Plugins** in Protect’s area menu to control board clicks (including polls and guestbooks), board frame protection and new board placement. Without these integrations, boards behave as before.

## 1.22.0 — 2026-11-27

- New boards can be made from a menu instead of typing `/boards create NAME WIDTH HEIGHT`. `/boards` opens **New board** (when you have no page-editor draft open; with a draft it opens the draft as before): type the name, set the width and height (1 to 16 frames), then click **Choose wall**. The menu closes, you point at the wall and left-click the block that becomes the top-left corner. A particle outline shows where the board's frames will hang, green where it fits and red with the reason where it does not (no solid wall behind, something in front). The board is made with the same checks and the same starter content as the command, and you come back to the form with the result. The page editor has a **New board** button as well.
- Pointing at the wall needs Vystorm Core 0.71.0 or newer. With an older Core, **Choose wall** closes the menu and puts a **[Create here]** button into the chat: look at the wall block for the top-left corner and click it, which runs the same command on the wall you look at.
- The menu works as a Vystorm Screen and as a chest menu (Spigot, Paper 1.20.6, screens switched off): in the chest, click the name to type it and left- or right-click width and height to change them.
- Same permission as the command (`vystormboards.admin`). `/boards create` keeps working as before, also from the console. No new config keys. Still works with Vystorm Core 0.65.0 or newer.

## 1.21.0 — 2026-11-22

- Boards can show the rankings that other Vystorm plugins offer: write the plugin's ranking id as the source, for example `{type: top, source: "estates:area", rows: 10}` for the biggest landowners of Vystorm Estates or `{type: top, source: "paddock:race-records", rows: 10}` for the record holders of Vystorm Paddock. Faces, medals and `highlight: true` work as in every other ranking, and players who are offline stay in the list. The ranking says itself whether the smallest or the largest value comes first and how its values look (times, distances, numbers); `order` and `format` in the element still win.
- `/boards top` now also lists every ranking that the plugins on your server offer, with its name in your language; click one to see the first ten. Tab completion of `/boards top` knows them as well.
- The rows are read on the same `leaderboards.sample-seconds` timer as the other rankings, never while a board is drawn. A ranking that no plugin offers (yet) stays empty and the console names the source once; when the plugin starts later or turns its ranking on, the ranking appears at the next sample.
- These rankings need Vystorm Core 0.67.0 or newer and a plugin version that offers them (for example Locks 1.4.0, Estates 1.20.0, Paddock 1.19.0 and Gallery 1.20.0). Boards itself still runs with Vystorm Core 0.65.0 or newer; with an older Core the plugin works as before and only these rankings stay empty.
- New `format` values `duration-ticks` (ticks shown as a time, 20 ticks = `0:01.000`) and `blocks` (a distance in blocks, `850 m`, from 1000 blocks on `1.25 km`), used by rankings of other plugins.
- `stat:`, `placeholder:`, `objective:` and `minigames:` sources work as before and keep their names. A `minigames:` course is read from the ranking Vystorm Minigames offers in Vystorm Core once Minigames offers one with that name; the console says so once.
- README and the comments in `boards.yml`: the `label` of a ranking is its name in `/boards top` and in the player menu; it is not drawn on the board. To give a ranking a heading, put a `text` element above it, as in the examples.

## 1.20.0 — 2026-11-20

- Rankings can show the best times of a Vystorm Minigames course: `source: "minigames:COURSE"` in a `top` element, for example `{type: top, source: "minigames:spawn_run", rows: 10, format: duration, highlight: true}`. The fastest time comes first, and players who are offline stay in the list. The times are read on the same `leaderboards.sample-seconds` timer as the other rankings. Minigames is no dependency: without it, or for a course it does not know, the ranking stays empty and the console names the source once. If Minigames is started after Boards, its times appear at the next sample. Faces, medals and `highlight: true` work as in every other ranking. Vystorm Minigames is a coming plugin that is not released yet, so a `minigames:` ranking stays empty until it is.
- New `order` values for every ranking: `ascending` puts the smallest value first (the same as `lowest`), `descending` the largest (the same as `highest`, still the default). Rankings from `minigames:` start with the smallest value unless `order` says otherwise.
- New `format: duration` for values in milliseconds: 61234 is shown as `1:01.234`, 999 as `0:00.999`, and from one hour on with hours, such as `1:02:03.456`. The other formats are unchanged.
- The message for an unknown ranking source now lists `minigames:` as well, and in French, Italian, Brazilian Portuguese and Russian it shows the source names as you type them.
- Still works with Vystorm Core 0.65.0 or newer.

## 1.19.1 — 2026-11-20

- `/boards reload` with a YAML syntax error in `config.yml` keeps the last working settings and boards instead of falling back to the defaults, and answers with the line and column of the error (also shown in the console, as on start). The file is never changed.
- `/vadmin features` shows every switch of the plugin with a readable name in the admin's language, for example "Poll deadlines" and "Offline statistics for rankings", instead of a name built from the config key such as "Leaderboards › Seed offline stats". The names exist in all seven languages.
- A page button on a board that needs `pages.enabled` or `per-player.enabled` now names the switch in full, for example "This needs “Rotating pages” (pages.enabled), which is switched off on this server."
- README: names the platforms the plugin was tested on (Paper and Purpur 26.2, Paper 1.20.6, Spigot 26.2).

## 1.19.0 — 2026-11-18

- Requires Vystorm Core 0.65.0 or newer. Update Core before you update this plugin.
- Every feature can now be switched on and off in `config.yml`. All switches are on by default, so a server that updates keeps working as before; the new keys are added to your existing `config.yml` with their comments. Each switch is listed in Core's `/vadmin features` with a one-line description in seven languages and applies at once, without a restart (only `tutorial.enabled` needs one).
  - The whole plugin: `boards.enabled`. Off: no board is drawn or clickable, packet boards disappear, item frames stay on the walls, and every `/boards` command except `reload` is switched off.
  - Frames and display: `frame-protection.enabled`, `packet-mode.enabled` (off works like `render-mode: entities`), `per-player.enabled` (off: one picture for everyone), `pages.enabled` (off: first page only), `render-diagnostics.enabled`.
  - Element types: `images.enabled`, `animated-images.enabled` (off: first frame of a GIF), `text.enabled`, `rectangles.enabled`, `player-heads.enabled`, `progress-bars.enabled`.
  - Texts: `placeholders.enabled` (built-in placeholders), `countdowns.enabled`.
  - Clicks: `click-areas.enabled`.
  - Polls: `polls.deadlines.enabled` (off: deadlines are kept but do not close a poll).
  - Tutorial: `tutorial.enabled` (needs a restart).
  - Keys that already existed keep their names and are now listed as switches too: `placeholderapi`, `leaderboards.player-menu`, `leaderboards.seed-offline-stats`, `polls.allow-change`, `defaults.glow`.
- A switched-off feature answers one shared message, "This feature is switched off on this server.", and its subcommands are hidden from help and tab completion. A feature that needs another switch says which one (page buttons need `pages.enabled` and `per-player.enabled`). Boards, rankings, votes and guestbooks stay saved and work again when the switch is back on.
- Tab completion and help follow a switch at once, without registering the command again.
- Placeholders: the plugin registers its values with Vystorm Core under the namespace `boards`: votes, vote shares, the viewer's vote, open polls, guestbook entries, the viewer's place and value in a ranking, names and values on each place, and the number of boards. Examples: `%vystorm_boards_votes_event_pvp%` (votes for the option pvp of the poll event) and `{boards:rank:play_one_minute}` (the viewer's place in the playtime ranking). They work wherever Core or PlaceholderAPI resolves placeholders; `/vadmin placeholders boards` lists them. A value of a switched-off feature is empty.
- Fixed: a guestbook line could contain placeholders such as `%vystorm_core_player%` or `{player}` that were then filled in for every viewer of the board. Guestbook lines are now put into the text last and are always shown exactly as the player wrote them; formatting tags were already removed when the line was written.

## 1.18.1 — 2026-11-18

- Fixed: left click on a board's click area did nothing when boards are shown as real item frames (`render-mode: entities`, also the fallback on Spigot).

## 1.18.0 — 2026-11-17

- Requires Vystorm Core 0.64.0 or newer. Update Core before you update this plugin.
- The order in which Vystorm plugins react to the same event is now set in one place, Vystorm Core (`event-order` in Core's `config.yml`). The protection of board frames (breaking, hitting and use) now denies before other plugins act.
- License: GPL-3.0 from this version. Earlier versions stay under the MIT License.

## 1.17.0 — 2026-11-16

- Four more features can be switched off on their own in `config.yml` (all on by default, shown as feature switches in Vystorm Core 0.60.0): the in-game clock (`world-clock.enabled`), personal page navigation (`page-navigation.enabled`), the page editor with private preview (`page-editor.enabled`) and photo slideshows (`snapshot-photos.enabled`).
- A switched-off feature answers "This feature is turned off on this server." in the player's language and does nothing else. Boards, pages and elements stay in `boards.yml` untouched and work again as soon as the switch is back on.
- With the clock off `{world_time}` stays blank, with navigation off every viewer follows the page rotation, with the editor off open drafts end unsaved and `/boards` shows the board list, and with photos off the slideshow images stay empty.

## 1.16.0 — 2026-11-15

- Rebuild the board editor's page overview and element controls as a Core Panel with selection, tabs, inline text and interval fields, and confirmation for destructive actions.
- Keep both original chest views as fallbacks for unavailable panels or older Core; no item-moving chest menus exist in this plugin.

## 1.15.0 — 2026-11-12

- Photo slideshow boards: `/boards photos <board> [gallery|newest|player:NAME]` turns a board into a slideshow of VystormSnapshot photos – the photos on show in the Snapshot gallery, the newest photos or one photographer's photos. Any image element can use the same sources as its file (`snapshot:gallery`, `snapshot:newest`, `snapshot:player:NAME`). New photos appear within a minute; time per photo and the number of photos under `snapshot-photos`. Parts of big photos are skipped.

## 1.14.0 — 2026-11-11

- Guestbook boards: a click area with `guestbook: ID` opens a dialog where players leave one short line (60 characters, plain text, 60 s cooldown). Show the newest entries with `{guestbook:ID:1}`, `{guestbook:ID:2:name}`, `{guestbook:ID:2:text}` and `{guestbook:ID:count}`. `/boards guestbook [ID] [remove N|clear]` lists and cleans up. Saved in `guestbooks.yml`.

## 1.13.0 — 2026-11-11

- Short tutorial in the main menu (/vmenu → Tutorials) in all seven languages.
- /boards without arguments opens the board editor (console: the board list).

## 1.12.0 — 2026-11-10

- First-run setup: when the plugin is installed for the first time, admins answer a few questions or take the recommended settings, with a preview before anything is saved (needs Vystorm Core 0.54.0 or newer).
- All settings, including extra configuration files, appear in Core's new `/vadmin config` menu.

## 1.11.1 (2026-11-08)

- Protect saved boards, rankings and votes when writes fail; prevent duplicate board names from overwriting skipped boards.
- Restore entity maps and frames correctly when individual packet boards fall back, including after chunk loads.
- Prevent rewards from disabled, invalid or unreadable polls; preserve newly opened polls and resolve uppercase vote placeholders.
- Keep newer ranking samples and last-seen times, and apply reduced player limits correctly.
- Fix mixed-case board names, editor navigation bindings and preview page numbers; close editor inventories on disable.
- Handle invalid image paths and profile names safely, and respect GIF frame disposal and individual frame delays.
- Discard outdated skin downloads after reconnects and release expired cooldowns of disconnected players.
- Correct translated command hints and poll buttons across the bundled languages.

## 1.11.0 - Page editor with private preview

Administrators with `vystormboards.admin` can open `/boards edit NAME` to edit a detached draft. Add or duplicate pages, edit text elements, remove elements, reorder pages and set the rotation interval. Other fixed content and board metadata are preserved. Page-specific click bindings and numeric navigation targets follow reordered pages; bindings involving a deleted page are removed.

Preview gives the administrator a personal map containing the current draft page, scaled to fit while preserving its aspect ratio. It is visible only to that administrator while they retain permission, for two minutes. A full inventory prevents allocation; existing items are never replaced. `/boards edit` returns to the draft. Preview images are temporary, and `editor-previews.yml` stores reusable map IDs only (maximum 256 administrators).

Saving requires confirmation and refuses to overwrite any intervening edit to `boards.yml`. Discarding a draft leaves the live board intact. Drafts expire after 30 minutes and on logout; their limits are 32 pages and 45 elements per page, with up to 240 characters per edited text. Existing larger configurations remain usable, but must be edited in YAML. The editor is translated into all seven bundled languages.

## 1.10.0 - Spigot and CraftBukkit compatibility

- Require Vystorm Core 0.51.0 or newer.
- Preserve live player skins through Core profiles and use portable ray tracing and last-played lookups.
- Validation: 75 automated checks (0 skipped), plus combined startup, listener registration and Core diagnostics/help on official Spigot26.3 and CraftBukkit26.3.
- Platform detail: Core0.51 uses the existing actual item-frame backend on Spigot/CraftBukkit when client-only packet displays are unavailable; forced packet mode cannot be used there.

## 1.9.0 (2026-11-06)

- Add complete French (`fr`), Brazilian Portuguese (`pt_br`), Italian (`it`) and Russian (`ru`) language bundles. Minecraft client locales and the Core language selector choose them automatically.
- Validate packaged language keys, placeholders, formatting and tutorial coverage in server-loader tests.

## 1.8.0 (2026-11-05)

- Add `{world_time}` for the viewer's in-game clock (`HH:mm`, tick zero = 06:00). It follows world time changes and the existing board refresh interval, without an extra scheduler or chunk loading. `{time}` remains the real-world clock.

# Changelog

## 1.7.0 (2026-11-03)

- Runs on Paper 1.20.6 – 26.x. Java 21 bytecode and `api-version: '1.20.6'`; use the Java runtime required by your server. Core minimum stays 0.45.0; on 1.20.6 use a compatible Core build, such as 0.48.0.
- Older servers use real item frames and maps when Core cannot provide packet rendering. All board features remain available; ranking sources referring to materials, mobs or statistics missing on the server are skipped with a diagnostic. Existing behavior on current servers is unchanged.
- Added the offline `compat1206` compilation check to `check` and regression tests for Core capability detection, packet selection and entity fallback. No newer Paper API calls require a separate adapter module.

## 1.6.0 (2026-11-02)

- **Personal page navigation**: click areas with `navigate: next|previous|auto` or a 1-based page number let each player browse a board independently. Selections stay pinned until automatic rotation is resumed, the player disconnects or boards reload. Page-bound clicks follow the selected page, permissions and cooldowns still apply, and GIFs keep animating. Works in packet and entity mode. New `{page}` / `{pages}` placeholders, localized feedback in English, German and Simplified Chinese, and unit tests for navigation, rendering and viewer isolation. Existing boards keep rotating without changes; no new permissions or commands.

## 1.5.0 (2026-11-02)

- **Poll deadlines**: `/boards deadline ID [TIME|clear]` shows, sets or removes an automatic closing time (server time zone). Deadlines are saved with votes and enforced on every vote, including after a restart. Poll results show the deadline; opening a poll clears it, resetting votes keeps it. Uses the existing admin permission and Core commands with English, German and Simplified Chinese text.

## 1.4.0 (unreleased)

- **Countdowns on boards**: the new placeholder `{countdown:2026-12-24T18:00}` shows the time left until that moment (server time zone), as `04:12:09` or `3d 04:12:09`, live on any text or progress element. After the moment it shows the text after a `|` – `{countdown:2026-12-24T18:00|Merry Christmas!}` – or `00:00:00`. A date alone (`{countdown:2026-12-31}`) counts to midnight at its start. The day word comes from the language files (`countdown-days`).

## 1.3.0 (unreleased)

Needs Vystorm Core 0.45.0.

- Simplified Chinese (zh_cn) translation.
- `/boards` now runs through Vystorm Core's command system: subcommands, keywords (`close`, `open`, `reset`, `confirm`), help, tab completion and error messages in the player's language (`/boards liste`, `/boards umfrage ID schließen`, `/boards 排行` work next to the English names for everyone), a clickable `/boards help` (`hilfe`, `帮助`), a "did you mean" for typos and an entry in `/vhelp`. New localized root commands `/anzeigetafeln` (German) and `/看板` (Chinese) from the language files (`commands.boards.*`); which languages are active is set server-wide in Core (`commands.localized-aliases`). All English commands, the console form of `/boards create` and the click actions on boards work as before. The command is no longer declared in plugin.yml.

## 1.2.0 (2026-10-30)

- **Rankings on boards**: new element `type: top` draws a live leaderboard with rank, medal colours for the first three, player faces, names and values. Sources: any Minecraft statistic (`stat:PLAY_ONE_MINUTE`, `stat:MINE_BLOCK:DIAMOND_ORE`, `stat:KILL_ENTITY:ZOMBIE` …), any PlaceholderAPI number (`placeholder:%vault_eco_balance%`) or a scoreboard objective (`objective:kills`). Values of online players are sampled every `leaderboards.sample-seconds` and on quit and stored in `leaderboards.yml`, so offline players stay on the board; the first time a statistic is used the saved statistics of offline players are read once. Options: `rows`, `format` (number, decimal, time, seconds, distance), `order: lowest`, `heads`, `medals`, `highlight` (marks the viewer and adds their own place under the list), `label`. `/boards top` lists the rankings in use (clickable), `/boards top SOURCE` shows the first ten, `/boards top SOURCE reset` forgets stored values. With Vystorm Core 0.43.0 players see someone's places in the player menu (sneak + right-click a player, permission `vystormboards.rankings`, default everyone). Config: `leaderboards.*`.
- **Polls on boards**: a click area with `vote: "event:pvp"` becomes a poll button. Every player has one vote per poll (moving it to another option is allowed unless `polls.allow-change: false`), votes are stored in `polls.yml`. Results go straight onto the board with `{votes:event:pvp}`, `{votes:event:pvp:%}`, `{votes:event}` and `{vote:event}` (the viewer's own choice) – also as progress bars. A `command` on a vote button runs only for the first vote (e.g. a small reward). `/boards poll` lists polls, `/boards poll ID` shows the results with clickable buttons to close, reopen or reset (with confirmation). Config: `polls.*`.

- **Packet mode** (needs Vystorm Core 0.44.0): new `render-mode: auto|packets|entities` (default `auto`). In packet mode every board is a Vystorm Core client-only map wall: players within `packet-view-distance` (48 blocks) get the frames and maps as packets, the server keeps no item frame entities and no maps and renders nothing per tick. `auto` uses packets when Core supports them on the server (Paper/Purpur 1.21.8 to 26.2) and real frames otherwise; `packets` does the same but warns when it falls back; `entities` is the previous behaviour. Everything keeps working: GIFs, pages, per-player pictures, click areas with page/permission/cooldown, rankings and polls (clicks have the vanilla reach). Migration is safe: a board's real frames are removed only after its packet wall was created, and switching back to `entities` hangs them again (boards created in packet mode get their maps then). `/boards render` shows the active mode and Core's packet counters.
- Measured with 200 boards (2757 frames) and 5 protocol bots on Paper 1.21.8: 0 instead of 2757 entities, live heap 366 instead of 865 MB, average tick 7-12 instead of 10-23 ms, about 36 instead of 57 KiB/s per player after compression.
- Faster drawing for every mode: the colour matching now uses a flat lookup table instead of a boxed hash map, and the board picture is read straight from the image buffer. On the 200-board test this took the average tick with 5 players from about 30 ms down to about 10 ms.

Fixed (before release):

- The first use of a `stat:` ranking read the saved statistics of offline players on the server thread (20 players per tick through the Bukkit API, each loading its stats file), which caused a lag spike on servers with many players. The stats files (`<world>/players/stats`, older worlds `<world>/stats`) are now read and parsed on an async thread and only the results are put into the ranking on the server thread.
- A YAML error in `boards.yml` was read as an empty file, and the next `/boards create` or `/boards remove` then rewrote `boards.yml` with only that one change, so every other board was lost. An unreadable `boards.yml` is now reported in the console, the file is left untouched and `/boards create|remove` are refused until it is fixed (`/boards reload`).

## 1.1.0 (2026-10-29)

- Click areas can be tied to a page (`page: 2`) and a permission (`permission: vip` or `'!vip'`). On boards with rotating pages a button now only reacts while its page is shown, and areas a player does not match let the click fall through to the area underneath.
- Click areas can have a per-player cooldown in seconds (`cooldown: 86400` for a daily reward button). Players clicking too early get "try again in N s"; the cooldown survives relogging.

## 1.0.1 (2026-10-28)

- Registers itself for the Vystorm Core update check (Core 0.40.2+); older Cores are unaffected.

## 1.0.0 (2026-10-28)

- First release: wall boards from glow item frames and maps, images with dithering, MiniMessage texts with fonts, alignment and shadow, player heads, built-in and PlaceholderAPI placeholders, per-player rendering, change-based refresh, click areas with commands and messages, protected frames, console create, English and German messages.
- Built on Vystorm Core: Core language system (`lang/en.yml`, `lang/de.yml`), in-game config editor (`/vadmin config`), Core task groups and atomic file writes.
- Rotating pages, animated GIFs, progress bars, permission-gated elements, texts that shrink to fit, `/boards info`.
