# Vystorm Boards

**Live billboards for your server.** Hang a board of any size on a wall with one command and fill it with images, styled texts, live placeholders, player faces and buttons. Every player can see their own version: "Hello Steve", their rank, their balance.

- `/boards create <name> <width> <height>` while looking at a wall: invisible glow frames with maps appear, the block you look at is the top-left corner. Up to 16x16 frames.
- Or from the menu: open `/vboards`, select **New board**, enter the name, width and height, then select **Choose wall** and left-click the wall block for the top-left corner while an outline shows the board's size (with Vystorm Core 0.71.0 or newer; with an older Core the menu hands you a chat button that uses the wall you look at, as the command does). The page editor has a **New board** button too.
- Content in `boards.yml`: rectangles, images (PNG/JPG from `images/`, fitted and dithered for the map palette), MiniMessage texts in any font and size with alignment and shadow, player heads.
- Placeholders `{player}` `{world}` `{online}` `{max}` `{time}` `{date}`, countdowns `{countdown:2026-12-24T18:00|Merry Christmas!}` (time left, then the text after `|`), plus every PlaceholderAPI placeholder when installed.
- Per-player rendering only where needed; content is recomposed only when it actually changes, at most every `refresh-seconds`.
- Click areas: run a command as the player or the console, or send a message. Left and right click both work. Areas can be tied to a page (`page: 2`) or a permission (`permission: vip` / `'!vip'`) and can have a per-player cooldown (`cooldown: 86400` for a daily reward).
- Pages: a board can rotate through several pages (`pages`, `page-seconds`), e.g. news, rules and a shop.
- Animated GIFs play on the board (frame rate capped by `animation-fps`).
- Progress bars (`type: progress`) fed by placeholders, e.g. a server goal or the player's balance.
- Elements with `permission: vip` (or `!vip`) show only to players with (or without) that permission.
- Texts shrink to fit their box, `/boards info NAME` shows size, pages, mode and map ids.
- Frames cannot be broken, rotated or emptied; the board survives restarts (maps are reattached on load).
- **Lightweight packet mode** (`render-mode: auto`): boards are sent to nearby players as client-only frames and maps, so the server has no item frame entities, no map ticking and no map rendering for them. With 200 boards and 5 players this saved about 500 MB of memory and cut the tick time and bandwidth by roughly 40 % compared to real frames. Falls back to real frames on servers Core cannot support; switching modes removes or re-hangs the frames automatically.
- **Rankings** (`type: top`): live leaderboards for playtime, kills, mined diamonds, balance or any scoreboard – with faces and medals. See below.
- **Polls**: board buttons with `vote:` let players vote with one click; results show live on the board. See below.
- `/boards create … <world> <x> <y> <z> <facing>` from the console, `/boards remove`, `/boards list`, `/boards reload`.
- Texts in sixteen languages (`lang/en.yml`, `de`, `fr`, `es`, `nl`, `pl`, `id`, `ja`, `ko`, `tr`, `vi`, `el`, `it`, `pt_br`, `ru` and `zh_cn`) through the Vystorm Core language system (player language, `/vadmin language audit`); `config.yml` is editable in game with `/vadmin config`.
- Needs [Vystorm Core](https://www.spigotmc.org/resources/139848/) 0.91.0 or newer (free); PlaceholderAPI optional. What the build checks: the plugin is compiled for Java 21 (`--release 21`) against the Paper API 1.21.11 and, in `compat1206`, against Paper 1.20.6; packet mode needs a server where Core supports client-only displays (Paper/Purpur 1.21.8 to 26.2), elsewhere boards use real item frames. Use the Java version your server needs.
- Tested on Paper and Purpur 26.2, Paper 1.20.6 and Spigot 26.2.
- On older servers, packet rendering uses real item frames and maps when Core's runtime capability probe cannot support client displays. Board content, GIFs, personal pages, clicks, rankings and polls remain available. Ranking sources for materials, entities or statistics absent on that server are skipped and logged; use sources available on that server.

## Area flags

With Vystorm Core 0.74.0 or newer and Vystorm Protect, open **Plugins** in Protect’s area menu to set these flags.

- `click-boards` controls buttons, polls, guestbooks and page navigation at the clicked board tile.
- `board-frame-protection` controls whether Boards cancels use, damage and break events at a board frame.
- `create-boards` controls placement from the menu or command at the selected top-left wall block.

The global feature switches still apply. Without area flags, boards behave as before.

## In-game clock

Use `{world_time}` in a text element to show the viewer's Minecraft world time as `HH:mm` (tick 0 = `06:00`, tick 18000 = `00:00`). It follows sleep, `/time` and a paused daylight cycle, and refreshes with the board's existing refresh interval. `{time}` continues to show the server's real-world clock. No PlaceholderAPI, extra task or world/chunk load is required.

```yaml
- {type: text, x: 16, y: 16, text: "In-game time: {world_time}", size: 20}
```

## Rankings

Hang a "Top 10" on your spawn wall. A `top` element draws a ranking: place (gold, silver and bronze for the first three), the player's face, name and value.

```yaml
elements:
  - {type: top, source: "stat:PLAY_ONE_MINUTE", x: 16, y: 48, width: 480, rows: 10, size: 18, format: time, label: Playtime}
  - {type: top, source: "placeholder:%vault_eco_balance%", rows: 5, format: decimal, highlight: true}
  - {type: top, source: "objective:kills", rows: 5, order: highest}
```

- **Sources:** `stat:NAME` for any Minecraft statistic (`PLAY_ONE_MINUTE`, `PLAYER_KILLS`, `DEATHS`, `JUMP`, `MINE_BLOCK:DIAMOND_ORE`, `KILL_ENTITY:ZOMBIE` …), `placeholder:%…%` for any PlaceholderAPI number, `objective:NAME` for a scoreboard objective (live), `minigames:COURSE` for the best times of a Vystorm Minigames course, `NAMESPACE:KEY` for a ranking another Vystorm plugin offers (1.21.0, see below).
- Statistic and placeholder values are read from online players every `sample-seconds` and when they leave, and kept in `leaderboards.yml`, so the ranking also lists offline players. The first time a statistic ranking is used, the saved statistics of offline players are read once (spread over several ticks), so playtime rankings are complete right away.
- **Course times from Vystorm Minigames (1.20.0):** `source: "minigames:COURSE"` shows the best times of a jump and run course, fastest first, offline players included. Vystorm Minigames is a coming plugin that is not released yet, so this ranking stays empty until it is. Boards reads them on the same `sample-seconds` timer; Minigames is no dependency, and while it is not installed or knows no such course the ranking stays empty (one line in the console per source). Boards keeps no copy of these times, so `/boards top minigames:COURSE reset` only tells you to reset them in Minigames. Example:

```yaml
elements:
  - {type: text, text: "<gold>Spawn run", x: 16, y: 12, size: 22}
  - {type: top, source: "minigames:spawn_run", x: 16, y: 48, width: 480, rows: 10, size: 18, format: duration, highlight: true, label: "Spawn run"}
```

### Rankings from other Vystorm plugins (1.21.0)

Other Vystorm plugins offer rankings through Vystorm Core 0.67.0 or newer. `/boards top` lists the ones on your server with their names (tab completion knows them too), and `/vadmin placeholders rankings` shows them with their placeholders.

| You write | Meaning |
| --- | --- |
| `source: "NAMESPACE:KEY"` | The ranking KEY of the plugin with the placeholder namespace NAMESPACE, for example `estates:area`, `paddock:race-records`, `locks:containers`, `gallery:votes` |
| no `order` | The ranking's own order (best times lowest first, counts highest first) |
| `order: ascending` / `descending` | Your own order, applied to the best 100 rows the plugin gives |
| no `format` | The ranking's own format: `number`, `decimal`, `duration` (milliseconds), `duration-ticks` (ticks as a time) or `blocks` (`850 m`, `1.25 km`) |
| `format: ...` | Any format from the options below |
| `rows`, `heads`, `medals`, `highlight`, `label`, ... | As for every ranking |

The quick way: `/boards ranking BOARD` lets you pick one of them from a list and turns the board into a heading with the first places (after a question, because it replaces what the board shows). `/boards ranking BOARD skills:mining` does the same without the list.

Offline players are included; faces and `highlight: true` come from the players in the ranking. The rows are read every `sample-seconds`, never while a board is drawn. A ranking that no plugin offers (yet), or a Vystorm Core older than 0.67.0, gives the empty "no data" look and one console line per source; a plugin that starts later shows up at the next sample. `stat:`, `placeholder:`, `objective:` and `minigames:` keep their meaning, so a plugin namespace with one of these names is never asked. Boards keeps no copy of these rankings: `/boards top SOURCE reset` only says to change them in their plugin. Two examples, each with a text element above as heading:

```yaml
elements:
  - {type: text, text: "<gold>Biggest landowners", x: 16, y: 12, size: 22}
  - {type: top, source: "estates:area", x: 16, y: 48, width: 480, rows: 10, highlight: true}
```

```yaml
elements:
  - {type: text, text: "<gold>Course record holders", x: 16, y: 12, size: 22}
  - {type: top, source: "paddock:race-records", x: 16, y: 48, width: 480, rows: 10, size: 18, medals: true}
```

Any text on a board can also show these values directly through Core's placeholders, for example `%vystorm_estates_top_area_1_name%` or `{paddock:rank_race-records}`.

- **Options:** `rows` (1-50), `size`, `color`, `value-color`, `format` (`number`, `decimal`, `time` for statistic ticks, `seconds`, `distance` for centimetre statistics, `duration` for milliseconds shown as `1:01.234`, from one hour on `1:02:03.456`, `duration-ticks` for ticks shown the same way, `blocks` for a distance in blocks such as `850 m` or `1.25 km`), `order` (`descending` or `highest`: largest value first, the default; `ascending` or `lowest`: smallest value first, the default for `minigames:` sources; rankings of other plugins bring their own), `heads`, `medals`, `font`, `label` (the ranking's name in `/boards top` and the player menu; it is not drawn on the board: put a `text` element above the ranking as its heading, as in the Minigames example) and `highlight: true` (the viewer's row is yellow and their own place is added below the list; makes the board per player).
- `/boards top` lists the rankings on your boards and the rankings other Vystorm plugins offer (click one), `/boards top SOURCE` shows the first ten in chat, `/boards top SOURCE reset` forgets the stored values.
- **Player menu**: open **My rankings** in `/vmenu` or sneak and right-click another player and select **Rankings**. Use **Back** to return after browsing their places.

## Guestbooks (1.14.0)

Guestbooks archive older signatures. The wall displays the newest 50, while `/boards guestbook ID page N` can reach older entries. A click area with `guestbook: ID` lets players leave a short line; texts show the newest entries with `{guestbook:ID:1}` (newest), `{guestbook:ID:N:name}`, `{guestbook:ID:N:text}` and `{guestbook:ID:count}`. Admins clean up with `/boards guestbook ID`.

## Polls

Let players decide the next event, map or build right on the board. A click area with `vote: "poll:option"` is a poll button; texts and progress bars show the result live.

```yaml
elements:
  - {type: text, x: 0, y: 8, size: 22, align: center, text: "<b>Next event?</b><br><gray>You voted: {vote:event}"}
  - {type: text, x: 16, y: 80, size: 18, text: "PvP tournament – {votes:event:pvp} votes"}
  - {type: progress, x: 16, y: 104, width: 220, height: 10, value: "{votes:event:pvp}", max: "{votes:event}"}
  - {type: text, x: 272, y: 80, size: 18, text: "Build contest – {votes:event:build:%} %"}
  - {type: progress, x: 272, y: 104, width: 220, height: 10, value: "{votes:event:build}", max: "{votes:event}"}
clicks:
  - {x: 0, y: 64, width: 256, height: 64, vote: "event:pvp"}
  - {x: 256, y: 64, width: 256, height: 64, vote: "event:build", command: "eco give {player} 10", as: console}
```

- One vote per player and poll, stored in `polls.yml`. Clicking another option moves the vote (turn off with `polls.allow-change: false`).
- Placeholders: `{votes:POLL:OPTION}` votes, `{votes:POLL:OPTION:%}` percent, `{votes:POLL}` all votes, `{vote:POLL}` the viewer's choice.
- Set `label` on a vote area to provide its display name or a Core translation reference. Set `id` to preserve its cooldown when moving the button.
- A `command` on a vote button runs only for a player's first vote, so it can be a small thank-you reward. `message` replaces the default "You voted for …".
- Vote buttons still respect `page`, `permission` and `cooldown`.
- `/boards poll` lists all polls, `/boards poll ID` shows the results with clickable **Close**, **Open**, **Reset** buttons (reset asks for confirmation).

- **Automatic closing:** `/boards deadline ID 2026-12-24T18:00` sets a deadline in the server time zone (a date alone means midnight at its start). Only future dates are accepted. `/boards deadline ID` shows it; `/boards poll ID` also includes it. Deadlines survive restarts and reject new or changed votes at the exact deadline, including after server downtime.
- `/boards deadline ID clear` removes the deadline, leaving votes and the manual closed state intact. `/boards poll ID open` reopens the poll and clears its deadline; resetting votes keeps it. Setting a deadline does not reopen a manually closed poll. Uses `vystormboards.admin`; no new config keys.

## Personal page navigation

Turn a rotating board into a browsable rules wall, guide or catalogue. Add `navigate` to a click area in `boards.yml`:

```yaml
elements:
  - {type: text, x: 8, y: 8, text: "{page}/{pages}"}
pages:
  - [{type: text, x: 8, y: 40, text: "Welcome!"}]
  - [{type: text, x: 8, y: 40, text: "Server rules"}]
clicks:
  - {x: 0, y: 96, width: 40, height: 32, navigate: previous}
  - {x: 40, y: 96, width: 48, height: 32, navigate: auto}
  - {x: 88, y: 96, width: 40, height: 32, navigate: next}
```

Draw your own button labels in `elements`. `next` and `previous` wrap around; a quoted number such as `navigate: "2"` opens that page (1-based). The selected page stays pinned for that player until they click `auto`, disconnect, or boards reload. Other viewers keep their own selection or automatic rotation. Both packet and entity modes support navigation; GIFs keep animating on pinned pages.

`{page}` and `{pages}` show the current page and total (both 1 without pages). The existing `page`, `permission` and `cooldown` click options apply to navigation too, and page-bound buttons follow the viewer's selected page. A navigation button only navigates: `command`, `vote` and `message` on the same area are ignored. Invalid targets leave the selection unchanged and show a localized error.

The optional `clicks[].navigate` key defaults to empty (ordinary click action). Existing boards require no migration or edits and continue rotating. No new commands or permissions; restrict individual buttons with their `permission` option as needed.

## Commands

`/boards` (board picker or current draft), `/vboards` (board picker), `/boards edit NAME`, `/boards create NAME WIDTH HEIGHT`, `/boards info NAME`, `/boards list`, `/boards remove NAME`, `/boards reload`, `/boards top [SOURCE] [reset]`, `/boards poll [ID] [close|open|reset]`, `/boards deadline ID [TIME|set|clear]`, `/boards render` (render mode and packet counters).

## Permissions

`vystormboards.admin` (op): all `/boards` commands. Clicking boards needs no permission; the commands behind a click check their own permissions when run as the player.
`vystormboards.rankings` (everyone): the "Rankings" entry in the Vystorm Core player menu.

## Config

Every feature has an on/off switch in `config.yml` (all on by default, listed in Vystorm Core's `/vadmin features`, applied on reload): `boards.enabled` (the whole plugin), `frame-protection.enabled`, `images.enabled`, `animated-images.enabled`, `text.enabled`, `rectangles.enabled`, `player-heads.enabled`, `progress-bars.enabled`, `placeholders.enabled`, `countdowns.enabled`, `placeholderapi`, `per-player.enabled`, `pages.enabled`, `click-areas.enabled`, `packet-mode.enabled`, `render-diagnostics.enabled`, `leaderboards.enabled`, `leaderboards.player-menu`, `leaderboards.seed-offline-stats`, `polls.enabled`, `polls.allow-change`, `polls.deadlines.enabled`, `guestbooks.enabled`, `snapshot-photos.enabled`, `world-clock.enabled`, `page-navigation.enabled`, `page-editor.enabled`, `tutorial.enabled`, `defaults.glow`. A switched-off feature answers "This feature is switched off on this server."; saved boards, rankings, votes and guestbooks are kept.

`render-mode` (auto, packets or entities), `packet-view-distance` (48), `animation-fps`, `placeholderapi`, `defaults.glow`, `defaults.background`;
`leaderboards.enabled` (true), `leaderboards.sample-seconds` (60), `leaderboards.seed-offline-stats` (true), `leaderboards.max-players` (1000), `leaderboards.player-menu` (true);
`polls.enabled` (true), `polls.allow-change` (true).

## Placeholders

With Vystorm Core 0.65.0 the plugin registers the namespace `boards` (server thread; empty while the feature is switched off): `votes`, `votes_percent`, `vote`, `poll_open`, `guestbook_count`, `guestbook_name`, `guestbook_text`, `rank`, `rank_value`, `top_name`, `top_value`, `board_count`. Examples: `%vystorm_boards_votes_event_pvp%` (votes for option pvp of poll event, also `{boards:votes:event:pvp}`) and `%vystorm_boards_rank_play_one_minute%` (the viewer's place in the playtime ranking). `/vadmin placeholders boards` lists them. In the percent form an id with an underscore splits into arguments; use the brace form for such ids.

## Building

Build with JDK 25; all Java sources compile with `--release 21`. Supply Core with `-PvystormCoreJar=<path-to-core.jar>` (default `libs/Vystorm_Core.jar`).

`check` includes `compat1206`, which separately compiles all main sources against the offline Paper 1.20.6 library tree, without the current Paper API on its classpath. Set `-Ppaper1206Libraries=<libraries-directory>` to override `<home>/source/tools/smoke-1206/libraries`. The check fails with setup instructions if those libraries are missing. No additional modern API adapter is needed by Boards; Core already provides runtime detection and fallback for client displays.

`./gradlew build` → `build/libs/VystormBoards-<version>.jar`

## Board list as an HTML screen (1.28.0)

With Vystorm Core 0.90.0 or newer, `/boards` shows the saved boards as an HTML screen: a preview of each board's first page, its size and place, an Edit button, New board and a search field. Clients that cannot show it and older Core versions get the button list. Switch: `page-editor.html-picker`.

## Page editor with private preview

Administrators with `vystormboards.admin` can open `/boards edit NAME` to edit a detached draft. Add or duplicate pages, edit text elements, remove elements, reorder pages and set the rotation interval. The fixed layer can be edited independently from each page. Page-specific click bindings and numeric navigation targets follow reordered pages; bindings involving a deleted page are removed.

Preview gives the administrator a personal map containing the current draft page, scaled to fit while preserving its aspect ratio. It is visible only to that administrator while they retain permission, for two minutes. Click **1:1** and the arrows in chat to inspect individual tiles. The preview expires after two minutes and Boards reclaims the issued map from your inventory. A full inventory prevents allocation; existing items are never replaced. `/boards edit` returns to the draft. Preview images are temporary, and `editor-previews.yml` stores reusable map IDs only (up to 256 simultaneous previews).

Saving checks the edited board for conflicts and merges other changes to `boards.yml`. Unsaved drafts can be resumed after inactivity or a reconnect while the server is running. Larger existing layouts open in a paginated chest editor. Use **Fixed elements** to edit the base layer and right-click text in the chest editor to move it. Edited text is limited to 240 characters. The editor is translated into all seven bundled languages.

## License

Copyright (c) 2026 Esoren / Vystorm

Versions after 1.17.0 are licensed under the GNU General Public License v3.0 (GPL-3.0), see [LICENSE](LICENSE).
Version 1.17.0 and earlier were released under the MIT License ([LICENSE-MIT-until-1.17.0.txt](LICENSE-MIT-until-1.17.0.txt)) and stay available under those terms.

## Support

Questions, bug reports and update news: [Vystorm Discord](https://discord.gg/U9DK6Huv7z)
