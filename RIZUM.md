# 阅读·R

A personal build of [LegadoTeam/legado](https://github.com/LegadoTeam/legado) for a keypad phone (640×960, a D-pad,
OK, digit keys, Call), based on release `3.26101819` (branch `rizum`). It installs next to the official app as
`com.legado.app.rizum` (阅读·R); move data over with 备份/恢复. Firebase is left out.

What used to be a book-source effect (the 晋江 source's WebView ◎ panel, guessed from the reading position) or a
Key Mapper map is in the app, using 阅读's own 段评 window.

## Building

JDK 21 and the Android SDK (`local.properties`: `sdk.dir=...`). Release signing reads `RELEASE_STORE_FILE`,
`RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` from the user's
`~/.gradle/gradle.properties`; the keystore is `~/.android/legado-rizum.jks`. Keep it: an update installs over the
app only when signed with the same key.

```powershell
.\gradlew.bat assembleAppRelease '-ParmOnly=true' '-Pksp.incremental=false'
```

`ksp.incremental=false` because KSP's incremental mode fails when the project and the Gradle cache are on different
drives ("this and base files have different roots"). The APK is in `app/build/outputs/apk/app/release/`.

## What it adds

**本页段评.** The reader knows which 段评 bubbles are on the screen (the `ReviewColumn`s of the current `TextPage`).
Digit keys 1–9 open the 1st–9th in the native window; in the window ←/→, a sideways swipe, 1–9 or a tap on the dots
in the header switch between them, and the paragraph's text is quoted at the top (two lines).

**The 段评 window.** The structure follows 晋江's app, the look stays 阅读's (theme colours day and night, its icons):
a header row (avatar, name, badges, floor), the text from the left edge, a footer (time and place, like, reply),
dividers between comments and replies in a tinted block with floors (1楼…). Upstream put the text beside the avatar
and hid the avatar when there was none, so comments with avatars looked like indented replies. Keys: ↑↓ select a
row, OK loads its replies, # likes, * opens the commenter's page, 0 writes (a reply when a comment is selected),
Back closes. The window is one rounded sheet (in 墨水屏 mode with a hairline along its top, where upstream draws
a straight line across a square sheet). On screens under 360 dp the spacing is tighter and the window opens taller (86%); wider phones keep
upstream's sizes (`values-w360dp`).

**按键设置** (阅读设置, formerly 自定义翻页按键): one row per action (上一页, 下一页, 本页段评, 朗读 播放/暂停, 朗读
上一段/下一段, 从此处朗读, 回到朗读位置, 菜单); OK on a row, then the key. Upstream's two text fields of key codes
cannot be filled on a keypad phone (the input method takes the digits, the arrows move the cursor). A bound key's
release is swallowed too, so Call does not go on to the dialer. 朗读 上一段/下一段 only act while reading aloud.

**墨水屏 read-aloud underline** 2 dp just under the words (upstream: 1 dp at the bottom of the line box).

**Shelf groups by book source**: a book that joins the shelf without a group (详情 page, search, leaving the reader)
goes to the first shelf group whose name is part of its source's name or groups: a group 「晋江」 takes the books
of 「🏷晋江文学」. No match: ungrouped, as upstream.

**Source login pages on narrow screens**: under 360 dp, buttons and toggles may wrap to two lines with 6 dp at the
sides (upstream: one line, 16 dp, which leaves two or three characters at five to a row on 355 dp).

**Web and MCP services start with the app** (其它设置, a switch each, off by default; LegadoTeam/legado#1462), when
the first activity comes to the front.

## Book-source fields it reads

Nothing in the app knows a site. A source opts in; a source without these behaves as upstream, and the official app
ignores them.

- `ruleReview.voteUpUrl` (declared upstream, unused): a URL rule called to like. Variables: `reviewId`, `parentId`
  (a reply's comment), `isReply`, `undo` ("1" takes the like back), `paraIndex`, `paraData`. A script signals failure
  by throwing; it may do the request itself and return a `data:` URL.
- `ruleReview.postReviewUrl` / `postQuoteUrl` (declared upstream, unused): post a 段评 / a reply. Variables:
  `content`, `paraIndex`, `paraData`; replies also `reviewId`, `parentId`, `isReply`, `replyToName`. Shown as a
  compose bar (and a reply button) only when present. Sending asks for confirmation first.
- `ruleReview.stickerUrls` (new): the source's sticker images (JSON array, one URL per line, or a script), fetched
  into the image cache at low priority the first time its 段评 open.
- In the content JSON (`detailContentRule`): `userUrl` (the commenter's page, opened as a 发现 list of the source),
  `liked`, and `richText` (the text with stickers as `<img src alt>`, drawn in the line; `text` stays the plain form).
- Badges are whatever `detailBadgeRule` returns.

## Still to do

- The 晋江 patch (rizum-read-aloud) can drop its WebView ◎ panel once 阅读·R is the app in use.
