# Google Play Console checklist

Everything that has to be decided, built or filled in before Handover can be published on Google
Play. Work through it top to bottom before the first upload; revisit the marked sections whenever a
release changes permissions, data collection or monetization. The release mechanics (keys, tags,
tracks, rollback) are in [RELEASING.md](RELEASING.md).

> Play policies and thresholds change. Every number below (API levels, tester counts, durations,
> image sizes) was correct when written; confirm it in Play Console and the
> [Play Console Help Center](https://support.google.com/googleplay/android-developer) before relying
> on it.

Legend: **BLOCKER** must be done before the first production release; **GAP** is product work that
does not exist yet.

| # | Item | Status |
|---|---|---|
| 1 | [Application ID](#1-application-id) | **BLOCKER**: placeholder `com.handover.app` |
| 2 | [Target API level](#2-target-api-level) | OK (targets 37) |
| 3 | [Developer account and app entry](#3-developer-account-and-app-entry) | To do |
| 4 | [Privacy policy](#4-privacy-policy) | Draft ready, needs placeholders, review and hosting |
| 5 | [Account deletion](#5-account-deletion) | **BLOCKER / GAP**: being built |
| 6 | [Data safety form](#6-data-safety-form) | Answers drafted |
| 7 | [Google Sign-In and the OAuth consent screen](#7-google-sign-in-and-the-oauth-consent-screen) | To do |
| 8 | [Permissions: camera](#8-permissions-camera) | Arrives with M2 / M4 |
| 9 | [Content rating](#9-content-rating) | To do |
| 10 | [Target audience and other declarations](#10-target-audience-and-other-declarations) | To do |
| 11 | [Store listing and assets](#11-store-listing-and-assets) | Text drafted; graphics missing |
| 12 | [App access for review](#12-app-access-for-review) | To do |
| 13 | [Testing requirement for new personal developer accounts](#13-testing-requirement-for-new-personal-developer-accounts) | To do |
| 14 | [Play Billing](#14-play-billing-phase-3) | Phase 3 only |

## 1. Application ID

`android/app/build.gradle.kts` uses the placeholder `applicationId = "com.handover.app"` (also the
`namespace`). **Once an app is uploaded to Play, its application ID can never change**; a new ID
means a new store listing with no users, reviews or history.

- [ ] Choose the final ID, based on a domain the owner controls, for example
      `com.[yourcompany].handover` (see proposal open question 3).
- [ ] Change `applicationId` (and ideally `namespace` and the Kotlin package) in the app module.
- [ ] Choose the domain for QR codes and deep links (`https://<domain>/a/{token}`) at the same time,
      because App Links need `/.well-known/assetlinks.json` on that domain with the **app signing
      key** SHA-256 from Play Console.
- [ ] Do this before the first upload to **any** track, including internal testing.

## 2. Target API level

Play requires new apps and updates to target a recent Android API level (historically, within one
year of the latest major release, with the deadline each year around 31 August). Handover targets
API 37 (`targetSdk` in `android/gradle/libs.versions.toml`), above any current requirement.

- [ ] Before each release, check the current requirement in Play Console (**Policy and programs >
      App content** and the dashboard warnings) and keep `targetSdk` at or above it.

## 3. Developer account and app entry

- [ ] Developer account type decided: **organization** (needs a D-U-N-S number; avoids the
      personal-account testing requirement in section 13; shows the company as developer) or
      **personal**. A business tool like Handover usually fits an organization account.
- [ ] Developer identity verified, public developer name, contact email `[CONTACT EMAIL]` and
      website `[WEBSITE URL]`.
- [ ] App created: default language English (United States), type *App*, *Free* (a free app can
      never be switched to paid; subscriptions in Phase 3 are in-app purchases, which is fine).
- [ ] Category: **Business** (alternative: Productivity). Tags chosen in the listing.
- [ ] Play App Signing enrolled on first upload ([RELEASING.md](RELEASING.md#1-keys-upload-key-and-play-app-signing)).

## 4. Privacy policy

Required for every app that handles personal data. Draft: [PRIVACY_POLICY.md](../legal/PRIVACY_POLICY.md).

- [ ] Fill every placeholder (`[COMPANY LEGAL NAME]`, `[CONTACT EMAIL]`, `[DATA REGION]`,
      `[EFFECTIVE DATE]`, ...).
- [ ] Have it reviewed by a qualified person.
- [ ] Publish it at a public, stable HTTPS URL that is not a PDF and not behind a sign-in
      (for example `https://[domain]/privacy`) and enter it in **App content > Privacy policy**
      and the store listing.
- [ ] Link it inside the app as well (sign-up screen and Profile > Settings). **GAP:** no such link
      exists yet.
- [ ] Publish the [Terms of Service](../legal/TERMS_OF_SERVICE.md) at a stable URL and link them at
      sign-up (not a Play requirement, but expected for an account-based service).

## 5. Account deletion

**BLOCKER and GAP.** Play requires every app that lets users create an account to let them
**request deletion of the account and its associated data both inside the app and from a web
page** that works without the app installed. The web link is entered in the Data safety form.
Handover lets users create accounts (email and Google sign-in, M1), so this is mandatory before
production. The owner has approved the design below; it is **being built** and none of it exists in
the app or backend yet.

### What is being built

**In the app:** Profile > **Delete account**. The screen explains what is deleted and what is kept
(below), and the user confirms by typing `DELETE`. Deletion runs on the server (it needs the service
role, so it is an Edge Function such as `delete-account` that calls an RPC in one transaction);
the app then signs out and clears local data (Room, DataStore, cached files).

**On the web:** a public page (for example `https://[domain]/delete-account`) for people who no
longer have the app, explaining how to request deletion by email to `[CONTACT EMAIL]`, from the
address registered on the account, what is deleted and kept, and the response time. Requests are
verified (reply from the registered address) and processed with the same server function.

### What deletion does

1. **Checks first, and refuses with a clear reason if either applies:**
   - the person still **holds assigned assets**: they must return them first (a return is a normal
     handover, so the organization's record stays complete);
   - the person is the **sole owner of an organization that has other active members**: they must
     transfer ownership first.
   - A sole owner of an organization with **no other members**: the organization is archived as part
     of the deletion.
2. **Supabase Auth user soft-deleted:** email and phone anonymised, sign-in disabled, so the person
   can no longer log in and the identity cannot be reused.
3. **Profile anonymised:** `full_name` becomes "Deleted user"; email, phone and avatar (including
   the stored avatar image) removed.
4. **All memberships** set to `removed`.
5. **Pending handovers:** the ones they started are cancelled; the ones addressed to them are
   rejected automatically.
6. **Device tokens** (push, when it ships) deleted.

### What is kept, and why

Completed handover records, acknowledgements, condition notes, photos, drawn signatures and
receipts are the **organization's business records** (the whole point of the product is that
nothing changes hands without a record, and those tables are append-only by design). They remain,
and show the person as **"Deleted user"**. Receipts already generated are fixed documents with a
SHA-256 hash and keep the name printed at the time they were issued.

Draft legal basis, to be reviewed: the organization's legitimate interest in keeping an accurate
record of who held its property, and any record-keeping obligations it has; the organization, not
Handover, decides how long it keeps its records (see the privacy policy). The deletion screen, the
web page, the privacy policy and the Data safety form must all describe this the same way.

### Points to settle while building it

- [ ] The audit trail (`audit_logs`, append-only) stores before/after copies of
      `organization_members` and `organization_invitations` rows. Invitation rows contain the
      invitee's **email address**, and member rows contain job title and employee code. Decide
      whether to redact these columns in `private.audit_redact` (preferred) or document that they
      are kept as part of the organization's record.
- [ ] Data held by an organization **about** a person who never had an account (invitation email)
      is the organization's to delete; make sure revoked/expired invitations can be purged.
- [ ] pgTAP tests: deletion is refused while holding assets or as sole owner with members; a
      completed handover survives deletion and shows "Deleted user"; the deleted user cannot sign
      in; RLS still isolates tenants afterwards.
- [ ] Response time for email requests stated on the web page (for example 30 days).

Done when:

- [ ] In-app deletion shipped.
- [ ] Web page published.
- [ ] Web URL entered in **App content > Data safety** (data deletion question).

## 6. Data safety form

Answers, item by item, with what changes when features ship: [DATA_SAFETY.md](../legal/DATA_SAFETY.md).

- [ ] Fill **App content > Data safety** from that file.
- [ ] Re-check it in every release that adds an SDK, a permission or a data flow (push / FCM,
      crash reporting, billing). The form must be accurate *before* the release reaches users.

## 7. Google Sign-In and the OAuth consent screen

Google sign-in uses Credential Manager and a Google ID token that Supabase verifies
(`signInWithIdToken`), with the OAuth **Web** client ID baked in as `GOOGLE_WEB_CLIENT_ID`.

- [ ] Google Cloud project owned by the company account (not a personal one).
- [ ] **OAuth consent screen**: user type *External*; app name "Handover"; support email
      `[CONTACT EMAIL]`; logo; app home page, privacy policy and terms URLs on the verified domain;
      authorized domain `[domain]`; scopes limited to `openid`, `email`, `profile` (non-sensitive,
      so no security assessment is needed). Publish it to **In production**; while in *Testing*
      only listed test users can sign in.
- [ ] Brand verification of the consent screen if Google asks for it (logo and name shown).
- [ ] An **Android** OAuth client for the final application ID with the **Play app signing key**
      SHA-1, plus one with the **upload key** SHA-1 (for side-loaded CI builds) and one for the
      debug key (development). Without the app signing key entry, Google sign-in fails only in the
      Play-installed app.
- [ ] Supabase Auth > Providers > Google: the Web client ID (and authorized client IDs) set.

## 8. Permissions: camera

The manifest currently requests only `INTERNET` and `ACCESS_NETWORK_STATE`. CameraX (asset photos
and QR scanning, M2; handover photos, M4) adds `android.permission.CAMERA`.

- [ ] Request it at the moment of use (Scan, Add photo), never at start-up, with a rationale:
      *"Handover uses the camera to scan asset QR codes and to photograph items when they change
      hands. Photos are only taken when you press the shutter."*
- [ ] Everything works without it: asset search instead of scanning, handovers without photos
      unless the organization requires them.
- [ ] Declare `<uses-feature android:name="android.hardware.camera" android:required="false" />`
      so devices without a camera can still install the app.
- [ ] Do **not** add storage or media permissions: picking existing photos uses the system photo
      picker, which needs no permission.
- [ ] No location permission. Photos have EXIF location removed on the device before upload.
- [ ] Camera is not a "sensitive permission" with a declaration form on Play, but the Data safety
      form must declare photos (section 6).
- [ ] Push notifications (Phase 2) add `POST_NOTIFICATIONS`, requested in context on Android 13+.

## 9. Content rating

**App content > Content rating**: IARC questionnaire. Category: *All other app types* (utility /
productivity, not a game).

Guidance for the answers, based on the MVP:

| Question area | Answer | Note |
|---|---|---|
| Violence, sexuality, language, drugs, gambling | No | |
| User-generated content shared with other users | **Yes, review carefully** | Users share photos and free-text notes with other members **of their own organization** only. There is no public content, profiles or discovery. Answer the interaction questions truthfully; it typically does not raise the rating. |
| Users can interact or communicate with each other | Within an organization (handover requests, notes) | No chat, no contact with strangers. |
| Shares the user's location with other users | No | |
| Allows purchases of digital goods | No for MVP; **Yes** once Play Billing ships (Phase 3), then redo the questionnaire | |
| Unrestricted internet access (browser) | No | |

Expected outcome: the lowest rating in most regions. Redo the questionnaire whenever the answers
change.

## 10. Target audience and other declarations

- [ ] **Target audience**: 18 and over (a workplace tool). Not designed for children; do not tick
      younger age groups, which would pull the app into the Families policy. Store listing must not
      appeal to children.
- [ ] **Ads**: "No, my app does not contain ads".
- [ ] **News app**: No. **Government app**: No. **Financial features**: none. **Health**: none.
- [ ] **COVID-19 contact tracing / status**: No.
- [ ] **Data deletion** URL (section 5).
- [ ] **Advertising ID**: the app does not use it. If a dependency adds the `AD_ID` permission,
      remove it with a manifest `tools:node="remove"` entry and declare "No".

## 11. Store listing and assets

Text: [`store/listing/en-US/`](../../store/listing/en-US/) (title, short and full description,
release notes template; limits checked by script). **Check the text against what the release
actually does** before publishing.

Graphics (none exist yet; the launcher icon is a placeholder vector):

- [ ] **App icon**: 512 x 512 px, 32-bit PNG with alpha, up to 1 MB, following the Play icon
      design specs (full square, Play applies the mask).
- [ ] **Feature graphic**: 1024 x 500 px, JPEG or 24-bit PNG (no alpha). Keep text minimal; it may
      be cropped or covered.
- [ ] **Phone screenshots**: at least 2 (up to 8), 16:9 or 9:16, each side between 320 and
      3840 px. Recommended at least 4 at 1080 x 1920 or larger: Assets list, Asset details with QR,
      Handover inspection, Receive / accept, Receipt. Use a demo organization with realistic but
      fictional data (no real names, emails or serial numbers).
- [ ] **Tablet screenshots** (7" and 10"): optional, needed only to be featured for tablets.
- [ ] Optional promo video (YouTube URL).
- [ ] Contact details: email `[CONTACT EMAIL]` (required), website `[WEBSITE URL]`, phone optional.
- [ ] The listing must not claim features that are not in the build (no offline submission, push,
      reports, external recipients or subscriptions until they ship).

## 12. App access for review

Every screen is behind sign-in, so Play reviewers need credentials.

- [ ] **App content > App access**: "All or some functionality is restricted", with a reviewer
      account (email + password, no 2FA), in a dedicated demo organization that has sample assets
      and at least one pending handover addressed to the reviewer account, plus a second account
      for the other party. Include short instructions.
- [ ] The same credentials are used for the pre-launch report
      ([RELEASING.md](RELEASING.md#7-pre-launch-report-checklist)).

## 13. Testing requirement for new personal developer accounts

Personal developer accounts created after November 2023 cannot publish to production straight
away. They must first run a **closed test** with a minimum number of testers who stay opted in for
a minimum continuous period, then apply for production access, answering questions about the test.
At the time of writing the threshold was **12 testers for 14 consecutive days** (it was 20 earlier);
**verify the current numbers in Play Console**, as they change. Organization accounts are not
subject to this.

- [ ] Recruit more testers than the minimum (people drop out), with Google accounts on Android
      devices, ideally from pilot organizations.
- [ ] Create a closed testing track and a Google Group or email list of testers; share the opt-in
      link.
- [ ] Ship at least one update during the test and collect feedback; Play asks about it.
- [ ] After the period, apply for production access from the Dashboard.

## 14. Play Billing (Phase 3)

Not part of the MVP; the MVP is free with plan limits enforced on the server.

When subscriptions ship (proposal Phase 3):

- [ ] Merchant account and payments profile linked to the developer account.
- [ ] Subscription products and base plans created (product IDs fixed forever).
- [ ] Play Billing Library integrated; purchases verified on the server
      (`verify-play-purchase` Edge Function with the Play Developer API service account) and
      **acknowledged within 3 days** or Play refunds them.
- [ ] Real-time developer notifications (Pub/Sub to `play-rtdn`).
- [ ] Data safety (purchase history), content rating (digital purchases) and privacy policy updated.
- [ ] Subscriptions must be cancellable as Play requires; account deletion must explain that
      deleting the account does not cancel a Play subscription.
- [ ] Owner-only billing screen; members never see payment UI.
