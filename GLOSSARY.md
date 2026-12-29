# joobjoob

joobjoob (줍줍) gathers a user's RSS feeds and newsletters into one feed, and the user decides about each article one at a time.

Terms are in English. Where the UI shows a term, its Korean label is given as _UI_.

## Language

### Sources and articles

**Source**:
Anything that produces articles for a user. A source is either an RSS feed or a newsletter.
_Avoid_: Channel, publisher, provider

**Newsletter**:
A publication that sends letters by email.
_Avoid_: Mailing list

**Mail**:
Any email received at a personal address, whether or not it comes from a newsletter.
_Avoid_: Message, inbox item

**Letter**:
A content email from a catalog newsletter. A letter becomes zero or more articles. Confirmations, and mail from newsletters outside the catalog, are just Mail.
_Avoid_: Issue, edition

**Article**:
The unit a user decides about. It is either one RSS entry or one piece extracted from a letter.
_UI_: 소식
_Avoid_: Story, item, post

**Ad**:
An article extracted from a sponsor block in a letter. It is treated like any other article, except that it carries a label.
_UI_: 광고
_Avoid_: Sponsored item, promo

**Card**:
How an article is shown in the swipe UI. "Card" is used only in the UI, never in the domain.

**Deck**:
How the Feed is shown in the swipe UI: its next cards, stacked. "Deck" is used only in the UI, never in the domain.

### Deciding

**Feed**:
A user's articles that are still Received, in the order they're shown.
_UI_: 피드
_Avoid_: Inbox, queue, backlog, stack

**Received**:
The state of an article nobody has decided about yet. Every article starts here.

**Picked**:
The state of an article the user chose to keep.
_UI_: 챙기기 (action), 챙긴 글 (Library tab)
_Avoid_: Saved, stored, bookmarked

**Discarded**:
The state of an article the user deliberately let go. A discard is a valid decision.
_UI_: 버리기 (action), 버린 글 (Library tab)
_Avoid_: Skipped, deleted, dismissed

**Undo**:
Reversing the user's latest Decision in the current session. Undoing it returns the article to Received.
_UI_: 직전 선택 되돌리기

**Read**:
A mark the user sets by hand on a Picked article. Opening the original never sets it. It is independent of decisions: it doesn't change the article's state, and no decision or Undo clears it.
_UI_: none: the Library has no separate Read list; Read articles stay under 챙긴 글
_Avoid_: Opened, visited

**Library**:
Where a user reviews their decided articles. It has two tabs: Picked, Read included (챙긴 글), and Discarded (버린 글). Each tab groups its articles by the local day they were decided (오늘, 어제, then the date and weekday), most recently decided first; the Feed's order setting doesn't apply, and marking an article Read doesn't move it.
_UI_: 보관함
_Avoid_: Archive, bookmarks

### Measuring

**Inflow**:
The articles that became available to a user in a week, including any imported backlog.
_Avoid_: Unique items, incoming

**Consumption**:
Decisions that move an article from Received to Picked or Discarded. Undoing a Pick or a Discard takes that decision back out.
_Avoid_: Processed, handled, cleared

**CIR**:
Consumption divided by inflow, for one user over one week.
_Avoid_: Clear rate, completion rate

**WCBU**:
Weekly consumption-balanced users, the North Star metric.

### People

**User**:
Any person using joobjoob.
_Avoid_: Reader, customer, member

**Guest User**:
A user identified only by a guest token.
_Avoid_: Anonymous user, visitor

**Account User**:
A user signed in with Google, Apple or a sign-in link.
_Avoid_: Member, registered user

**Sign-in link**:
A one-time link mailed to a user's own email address that signs them in.
_Avoid_: Magic link, passwordless, email login

**Withdrawal**:
An Account User leaving joobjoob: the user and all their data are deleted on the server, irreversibly. Deleting a Guest User's data is the same deletion. Only weekly consumption totals and the retired handle outlive the user.
_UI_: 회원 탈퇴 (Account User), 내 데이터 삭제 (Guest User)
_Avoid_: Account deletion, deactivation, unregister

**Guest merge**:
Moving a Guest User's articles and decisions into an Account User when the guest signs in. For each article, the most recent change wins, where a change is a Pick, Discard, Undo or Read.
_Avoid_: Migration, import

**Operator**:
The person who runs joobjoob: they maintain the catalog and its parsers, reprocess letters, and handle requests.
_Avoid_: Admin, manager

### Subscribing

**Catalog**:
The sources the operator offers, both newsletters and RSS feeds. A newsletter can only be subscribed to if it's in the catalog. An RSS feed can be subscribed to whether or not it is.
_Avoid_: Directory, marketplace

**Subscription**:
A user's relationship with one source.
_UI_: 구독
_Avoid_: Follow, signup

**Onboarding**:
A new user's first choice of sources from the **Catalog**, before they reach the **Feed**. It happens once and needs at least one source; each source chosen becomes a **Subscription**.
_Avoid_: Tutorial, welcome screen, setup

**Manual signup**:
A subscription to a newsletter where the user fills in the newsletter's own signup form, because joobjoob can't (for example, because of a captcha).

**Stale**:
A newsletter subscription that hasn't received a letter within twice the newsletter's usual interval. It doesn't apply to RSS feeds.
_Avoid_: Dead, inactive, broken

**Historical import**:
The older articles from an RSS feed that are brought in when a subscription starts. They count as inflow in the week they're imported.
_Avoid_: Backfill, sync

**Historical import count**:
The number of **Articles** the user chooses to receive through a **Historical import** when subscribing. It defaults to zero and includes only **Articles** the user has never received from that feed.
_Avoid_: Lookback period, import range, history window

**Personal address**:
An Account User's own mail address at joobjoob. A newly issued Personal address has a unique positive **Address number** and the chosen **Handle**, formatted as `<address-number>-<handle>@joobjoob.seheon.kr`. Personal addresses issued before numbering was introduced may retain their prior form and have no Address number. An address never changes once issued.
_Avoid_: Inbox address, alias, forwarding address

**Address number**:
The positive decimal number assigned to a newly issued Personal address. It is globally unique, and a retired number is never reused. Personal addresses issued before numbering was introduced may have no Address number.
_Avoid_: ID

**Handle**:
The 3–20 lowercase ASCII letters and digits the user chooses for a Personal address. Handles may repeat across Accounts and never change once issued.
_Avoid_: Username, local part

**Display name**:
An optional name that is passed to newsletters that ask for one. It is separate from the handle.
_Avoid_: Username, nickname

**Newsletter request**:
A user asking the operator to add a newsletter that isn't in the catalog. It applies to newsletters only.
_Avoid_: Source request, suggestion

**Reprocessing**:
The operator running letters through their parser again. It may only rewrite articles that are still Received.
_Avoid_: Retry, re-ingest
