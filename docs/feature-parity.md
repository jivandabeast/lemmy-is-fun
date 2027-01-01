# Feature parity spec

What RIF 5.6.22 did, and how each feature maps to Lemmy. "LIF" is a working title.

## Ground rules

- This describes behaviour in our own words. Do not copy RIF's code, layouts, strings, icons or themes into the app.
- Sources: the APK's manifest, menus, settings definitions, layout structure, bundled changelogs (2012 to 2023) and, since 2026-12-25, its decompiled code, read to learn behaviour. RIF itself has not been run.
- Logged-in behaviour has its own, more detailed notes, which are not in this repository.
- Jerboa and the Lemmy server are AGPL-3.0. Use them to understand the API, but don't copy from them unless we choose a compatible licence.

## Status

Stage 1 was built on 2026-12-25 and tried on a Galaxy S24 Ultra (Android 17). Still to do from stage 1: the newest-comments tab for communities.

The feel was then checked against RIF's code and the user's memory. See [How RIF behaves](#how-rif-behaves) for what LIF copies and where it differs on purpose.

Stage 2 was built on 2026-12-25 and tried on the same phone against a private Lemmy 0.19.22 test server (`dev/test-server.sh`). It covers login, several accounts, voting, saving, hiding, subscribing, replying, editing, deleting, the inbox, messages, reporting and blocking. Moved to later: submitting posts, profiles, messaging someone who hasn't written first, a list of saved comments, and unblocking inside the app.

After a day of use, these were added on 2026-12-25 and tried on an emulator against the test server:

- Pictures inside comments and post text are shown in place; custom emoji are shown inline.
- Links can open in LIF, in a tab of a chosen browser, or in the default browser.
- Communities the user's server doesn't have are fetched by it, or opened in the browser, as set in Settings. Guests can't make a server fetch. Fetching from a real remote server has not been tested.
- The main feed and the place in it are kept between launches. Tapping the current sort tab goes to the top and refreshes.
- Profiles, with unblocking.
- Discover, which RIF didn't have: the communities that live on each of the user's servers, plus popular servers they switch on, in one list by monthly active users or subscribers. Opening one shows it as a guest on its own server, and subscribing goes through the user's own server. Subscribing was tested with a community the test server already had, and with one it refused to fetch, but not with a real fetch.

## API target

Checked 2026-12-25.

- Latest stable server is 0.19.22. 1.0 is at beta 3 and has a new v4 API, but keeps a v3-compatible one.
- **Decision: build on v3 first**, behind our own interface, so v4 can be added later without touching the UI.
- Login is username/email + password + optional TOTP code, returning a JWT sent as a bearer token.
- Post lists page by cursor; other lists page by number.
- v4-only features (multi-communities, post tags, server-side keyword filters, scheduled posts) wait for v4.

## Legend

**Yes**: Lemmy supports it. **Adapt**: possible, but works differently. **Local**: done entirely in the app. **v4**: needs Lemmy 1.0. **Drop**: no Lemmy equivalent, or not wanted.

Stage: 1 browsing, 2 accounts, 3 RIF feel, 4 extras.

## Navigation

| RIF behaviour | Lemmy | Stage | Notes |
|---|---|---|---|
| Community list in the left drawer | Yes | 1 | All / Local / Subscribed at the top |
| Sort tabs across the top of the post list; each can be hidden | Yes | 1 | Hiding tabs is stage 3 |
| Pick a community by typing; matches mid-word | Yes | 1 | Local list plus server search |
| Sidebar: description, subscriber count, subscribe, share, mods | Yes | 1 | |
| Choose any feed or community as homepage | Local | 3 | |
| Back goes to homepage, then confirms quitting; Forward undoes it | Local | 3 | Each part is optional |
| Star communities to pin them; remove from list; remember visited | Local | 3 | |
| Multireddits: view, create, edit, copy, public/private | v4 | 4 | |
| Two panes on tablets, optional in portrait | Local | 4 | |
| Toolbar hides on scroll | Local | 3 | Auto / always show / hide |
| Long-press title bar to copy the title | Local | 3 | |
| Opens site links from other apps | Adapt | 3 | Any domain can be a Lemmy server, so list known ones |
| Wiki viewer | Drop | | Lemmy has no wikis |

## Post list

| RIF behaviour | Lemmy | Stage | Notes |
|---|---|---|---|
| Dense row: vote arrows, title and details, thumbnail | Yes | 1 | Core of the look |
| Details: NSFW, comment count, community, age, author, mod/admin mark | Yes | 1 | Show the author's server too |
| Row expands to share, save, hide, more, comments | Yes | 1-2 | Save and hide wait for accounts |
| Endless scrolling, optional page dividers, pull to refresh | Yes | 1 | |
| Visited links change colour | Local | 1 | Sync via Lemmy's read state in stage 2 |
| Pinned posts styled differently; locked indicator | Yes | 1 | |
| Swap arrows and thumbnail for left-handed use | Local | 3 | |
| Cards: image, text preview | Yes | 1 | Built. Preview length is adjustable |
| Cards: album/video marks, pinch to change columns | Yes | 3 | |
| Switch to cards automatically when many posts are images | Local | 3 | Always / Wi-Fi / never. Rule below |
| Hide a post, with undo | Yes | 2 | |
| Link flair, colours, emoji | v4 | 4 | Post tags are the nearest match |
| Spoiler posts | Adapt | 3 | No post flag; only spoiler blocks in text |
| Awards | Drop | | |

### Post sorting

| RIF | Lemmy v3 |
|---|---|
| Best | Active or Scaled |
| Hot, New, Controversial | Same names |
| Rising | None; Active is closest |
| Top: hour, day, week, month, year, all | Same, plus 6h, 12h, 3, 6 and 9 months |
| Saved | Saved-only filter |
| Comments (newest comments in a community) | Comment list for that community |
| Modqueue | Open reports |
| Gilded | Drop |

Lemmy also has Old, Most Comments and New Comments.

## Comments

| RIF behaviour | Lemmy | Stage | Notes |
|---|---|---|---|
| Nested, with optional indent guide lines | Yes | 1 | |
| Selecting a comment shows its actions | Yes | 1 | Vote, more, permalink, reply, context |
| Navigation strip: done, hide, previous, next, root, parent, full thread | Local | 1 | Signature feature |
| Collapse a thread, showing the hidden count | Local | 1 | |
| Start with all replies collapsed | Local | 3 | |
| Load more, and continue deep threads on a new page | Yes | 1 | |
| Find in comments with previous/next | Local | 3 | |
| Sort: best, top, new, controversial, old, Q&A | Adapt | 1 | Hot replaces best; no Q&A or suggested sort |
| Remember the chosen sort | Local | 1 | |
| Highlight the linked comment | Local | 1 | |
| Mark author, mods, admins and edits | Yes | 1 | |
| Reveal spoilers one at a time or all together | Local | 3 | |
| Collapse the post text | Local | 1 | |
| Step through links in a comment: share, copy, open | Local | 3 | |
| Select text to copy or quote; view Markdown source | Local | 3 | |
| Save, edit, delete, report | Yes | 2 | |
| User flair | Drop | | |

## Writing

| RIF behaviour | Lemmy | Stage | Notes |
|---|---|---|---|
| Submit link, image or text | Yes | 3 | Built as one form, because Lemmy posts can combine all three. Other apps can share links, text and pictures into it |
| Suggest a title from the URL | Yes | 3 | Built |
| Upload an image with preview and progress | Yes | 3 | Built. To the user's server, not Imgur. Offers to shrink pictures over 4 MB |
| Show community rules while submitting | Adapt | 3 | Built: a button opens the sidebar |
| Formatting bar: bold, italic, strike, spoiler, link | Local | 2 | Use Lemmy's spoiler syntax |
| Quote the parent when replying | Local | 2 | |
| Drafts for posts, comments and messages; saved when sending fails | Local | 3 | Never lose text, so autosave from stage 2 |
| Crosspost | Adapt | 3 | Built: a new post naming the original and quoting its text |
| Per-post inbox reply toggle | Drop | | |

## Media and links

| RIF behaviour | Lemmy | Stage | Notes |
|---|---|---|---|
| Zoomable image viewer that handles very large images | Local | 1 | |
| Fit to width, fullscreen, rotate button | Local | 1-3 | |
| Save or share an image; choose the folder | Local | 1-3 | |
| Video player with speed (0.5x to 2x) and autoplay choices | Local | 1-3 | |
| Album viewer | Adapt | 4 | External hosts only |
| In-app browser, custom tabs or external browser | Local | 1 | Built. A tab names its browser, because the default "browser" may be a link checker that passes links on |
| Per-domain "always open externally" rules | Local | 3 | |
| Thumbnails and preloading: always / Wi-Fi / never | Local | 3 | |

## Accounts, profiles and inbox

| RIF behaviour | Lemmy | Stage | Notes |
|---|---|---|---|
| Multiple accounts with quick switching | Yes | 2 | Accounts can be on different servers |
| Browse without logging in | Yes | 1 | Keep a list of servers in Settings and pick one |
| Profile: overview, comments, posts | Yes | 3 | Built |
| Own profile: saved, upvoted, downvoted, hidden | Yes | 3 | Built, except the hidden list, which needs filtering in the app |
| Karma and trophies | Drop | | |
| Inbox: all, unread, replies, mentions, messages, sent | Yes | 2 | Lemmy has separate lists; merge them |
| Mark read, mark unread, mark all read | Yes | 2 | |
| Send messages | Yes | 2 | |
| Block users and communities | Yes | 2 | Unblock from the profile or the community sidebar. A list of blocks and server blocking still to add |
| Account web preferences | Adapt | 3 | Lemmy has its own user settings |

## Search and filters

| RIF behaviour | Lemmy | Stage | Notes |
|---|---|---|---|
| Search posts, in one community or everywhere, with sort and time | Yes | 1 | Lemmy also finds comments, communities and users |
| Filters by title, community and domain, optionally per community | Local | 3 | Built, for feeds but not search results. Flair filters need v4 tags |
| Filters ignored when visiting that community directly | Local | 3 | Built: community filters only. Title and website filters still work there |
| Hide NSFW | Yes | 1 | |

## Moderation

All stage 4 unless pulled forward.

| RIF behaviour | Lemmy | Notes |
|---|---|---|
| Remove and restore posts and comments | Yes | |
| Approve, ignore reports | Adapt | Resolve the report |
| Lock and pin posts | Yes | |
| Lock or pin a comment | Drop | v3 has neither |
| Distinguish a comment | Yes | |
| Ban with length and reason | Yes | |
| Mark another user's post NSFW, contest mode, spam | Drop | No v3 equivalent found |
| Modmail | Drop | Lemmy has none |
| Modlog | Yes | New; RIF lacked it |

## Notifications and system

| RIF behaviour | Lemmy | Stage | Notes |
|---|---|---|---|
| Inbox checks: off, 5 or 30 min, 1, 6 or 24 h | Adapt | 3 | Built, and off by default. Android's minimum is 15 min. One notification for each account, opening its unread mail |
| New post alerts per community | Adapt | 4 | Must poll; no push in v3 |
| Post list and picture home screen widgets | Local | 4 | |
| Export and import settings and history; Android backup | Local | 4 | |
| History sync between devices | Yes | 2 | Lemmy's read state replaces synccit |
| Settings search | Local | 4 | |
| Tasker action to toggle the NSFW filter | Local | 4 | |

## Appearance

| RIF behaviour | Stage | Notes |
|---|---|---|
| Light and dark; follow the system; true black | 1 | Black covers bars, drawer and menus too |
| Five text sizes | 1 | |
| Keep screen on, lock rotation, disable list animations, fast scrollbar | 3 | |
| Downloadable theme shop | Drop | Built-in colour choices instead |

## Not carried over

Ads, ad consent, Pro unlocks, analytics, Google services, and anything tied to Reddit, Imgur or Gfycat accounts. Features RIF kept behind ads or Pro (cards, two panes, mod tools, custom colours) are simply available.

## How RIF behaves

Read from the code. "Same" means LIF does this now.

| Action | RIF | LIF |
|---|---|---|
| Tap a post row | Opens the action strip under it: share, save, hide, more, comments. Tapping again closes it | **Differs by choice:** opens the comments, as the user asked. A setting brings back RIF's way |
| Tap a thumbnail | Opens the link, or the comments for a text post | Same |
| Long-press a post row | Nothing found | Shows the action strip |
| Tap a card | Opens the link; tapping its text opens the comments | **Differs by choice:** only the picture opens the link |
| Tap a comment | Selects it: navigation strip above, actions below | Same |
| Prev and next | Previous or next **top-level** comment, from any depth | Same |
| Parent | One level up. From the top level of a linked comment, loads its parent | One level up only |
| Child | Doesn't exist | Added at the user's request: goes to the first reply |
| Root | Top of the current thread | Left out: prev does the same from a reply |
| Tap the title in comments | Opens the post's menu | Same |
| Logging out | Happens at once; the account stays saved | Same |
| Switching or removing an account | Asks first | Same |
| Unread inbox item | First tap only clears the red, the second shows the buttons | One tap does both |
| Reply editor | A dialog without the parent's text | A full screen showing the parent, with one autosaved draft for each thing answered |
| Hide on a card | A button | In the `⋯` menu, because the row is full |
| Text on cards | 5 lines, adjustable, 0 hides it | Same |
| Visited colour | Set by opening the link, or the comments of a text post | Also set by opening a link post's comments |
| Black background | Off by default, for dark themes | Same, and also covers the bars, drawer and menus |

**Automatic cards for images.** On by default over Wi-Fi. It never runs on All or Popular. Leaving out pinned posts, at least 15% must be direct images, and at least 80% must be media of any kind (images included).

## Open questions

1. Row spacing, font sizes and colours. No screenshots were found online: the sites that had the app's listing block automated access. The user is happy with the current look.
