# Play Console Data safety answers

> **Draft — have it reviewed by a qualified person before submitting.** Answers describe the MVP
> (milestones M1 to M5) plus the approved account deletion flow, which is **being built**. Items
> marked *(planned)* do not exist yet: do **not** declare them until the release that adds them,
> and update the form **before** that release reaches users.

Where: Play Console > **Policy and programs > App content > Data safety**. Keep these answers in
step with the [privacy policy](PRIVACY_POLICY.md) and with what the build actually does.

## How to read "collected" and "shared"

- **Collected** = sent off the device (to our Supabase backend). Data that stays on the device
  (Room cache, drafts) is not "collected".
- **Shared** = transferred to a third party. Per Play's definitions, the following are **not**
  sharing: transfers to service providers processing data on our behalf (Supabase, the email
  provider, Google FCM), and transfers the user initiates and reasonably expects (a handover record
  being visible to the other party and to managers of the same organization). With the current
  design, **nothing is shared**. Reconsider if the app ever sends data to a third party for its
  own use (analytics, ads) or adds external recipients (Phase 2: a receipt emailed to a person
  outside the organization at the user's request is user-initiated, but review it then).
- **Optional** = the user can use the app without providing it.

## Section 1: Data collection and security

| Question | Answer | Note |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | All traffic to Supabase is HTTPS. No cleartext traffic. |
| Which account creation methods does your app support? | Username/email and password; OAuth (Sign in with Google) | |
| Do you provide a way for users to request that their data is deleted? | **Yes**, once the deletion flow ships | **BLOCKER:** in-app *Delete account* and the web route are being built ([PLAY_CHECKLIST.md](../release/PLAY_CHECKLIST.md#5-account-deletion)). Enter the web URL `[ACCOUNT DELETION URL]`. Do not answer *Yes* before it exists. |
| Has your app been independently validated against a global security standard (MASA)? | No | Optional. |
| Is your app's target audience children (Families policy)? | No | |

### Deletion mechanism (applies to every data type below)

In-app: Profile > **Delete account** (confirm by typing `DELETE`). Web: [ACCOUNT DELETION URL],
request by email to hassan@shsoftwaresolution.com. Effect: auth user soft-deleted (email and phone anonymised,
sign-in disabled); profile anonymised to "Deleted user" (email, phone, avatar removed); memberships
removed; pending handovers cancelled or rejected; device tokens deleted. **Completed handover
records, acknowledgements, photos, signatures and receipts are retained** as the organization's
business records, attributed to "Deleted user". A typed or drawn name in a signature image stays
readable. Play allows retaining data for legitimate reasons
such as record-keeping if disclosed; the deletion web page and privacy policy must say so.

## Section 2: Data types

Legend for purposes: **AF** App functionality, **AM** Account management, **SEC** Fraud prevention,
security and compliance. No data is used for Analytics, Developer communications (marketing),
Advertising or marketing, or Personalization.

### Personal info

| Data type | Collected | Shared | Purposes | Optional? | Ephemeral? | Notes |
|---|---|---|---|---|---|---|
| Name | Yes | No | AF, AM | **Required** | No | Profile `full_name`; shown to organization members and on receipts. Anonymised on deletion; printed on receipts already issued. Also contained in signature images when a person types their name as their signature; these are kept with completed handover records after account deletion. |
| Email address | Yes | No | AF, AM | **Required** | No | Sign-in, invitations, service emails. Also the invitee email on invitations. |
| User IDs | Yes | No | AF, AM, SEC | **Required** | No | Supabase user UUID, organization member IDs, Google account ID for Google sign-in. |
| Phone number | Yes | No | AF | Optional | No | Profile field, never required. |
| Address | No | | | | | Organization *locations* are names typed by users (for example "Warehouse B"), not a user's address. If customers start entering street addresses for people, revisit. |
| Race, political, religious, sexual orientation | No | | | | | |
| Other info | Yes | No | AF | Optional (set by the organization) | No | Organization role, department, job title, employee code. |

### Financial info

| Data type | Collected | Notes |
|---|---|---|
| Purchase history | No | *(Phase 3)* Becomes **Yes** (AF, AM) when Play Billing ships: subscription purchase token and status per organization. |
| Credit card, other financial info | No | Payments, when they exist, are handled by Google Play. |

### Health and fitness, Messages, Audio, Calendar, Contacts, Web browsing

Not collected. (Handover notes and condition notes are declared under App activity, not as
messages: they are part of a record, not communication. Revisit if a chat feature is ever added.)

### Location

| Data type | Collected | Notes |
|---|---|---|
| Approximate location | No | No location permission. IP addresses in server logs are not used to derive location. |
| Precise location | No | EXIF GPS tags are stripped from photos **on the device** before upload (M4 camera module). Verify this in each release that touches the camera code; if it ever regresses, photos would carry precise location. |

### Photos and videos

| Data type | Collected | Shared | Purposes | Optional? | Notes |
|---|---|---|---|---|---|
| Photos | Yes | No | AF | Optional (an organization may require photos for its handovers) | Asset photos, handover condition photos, profile avatar. Compressed on device, EXIF location removed. Visible to authorised organization members. Kept as organization records after account deletion (avatar removed). |
| Videos | No | | | | |

### Files and docs

| Data type | Collected | Shared | Purposes | Optional? | Notes |
|---|---|---|---|---|---|
| Files and docs | Yes | No | AF | Optional | Signature images, drawn or typed name (optional, or required by organization setting) and PDF receipts generated on the server (M5). Receipts are generated server-side from collected data; declare conservatively. |

### App activity

| Data type | Collected | Shared | Purposes | Optional? | Notes |
|---|---|---|---|---|---|
| App interactions | Yes | No | AF, SEC | **Required** | Handover actions (issue, transfer, return, accept, reject, cancel) with timestamps, and the audit trail of changes. This is the product's core data, not usage analytics. |
| In-app search history | No | | | | Searches run against the local database or as transient queries; not stored. |
| Installed apps | No | | | | |
| Other user-generated content | Yes | No | AF | Optional | Asset records (name, serial number, description), handover notes, condition notes, discrepancy reports, accessory lists. |
| Other actions | No | | | | Covered by App interactions. |

### App info and performance

| Data type | Collected | Shared | Purposes | Optional? | Notes |
|---|---|---|---|---|---|
| Crash logs | **No** | | | | No crash reporter in the app. Becomes **Yes** (AF/analytics) if Firebase Crashlytics, Sentry or similar is added. |
| Diagnostics | No | | | | |
| Other app performance data | Yes | No | AF, SEC | **Required** with each confirmation | Device model, Android version and app version stored with each handover acknowledgement (`device_info`) to make the record trustworthy. Not strictly "performance" data, but this is the closest Play category; reviewer to confirm. |

### Device or other IDs

| Data type | Collected | Shared | Purposes | Optional? | Notes |
|---|---|---|---|---|---|
| Device or other IDs | **No (today)** | | | | *(planned, Phase 2)* Becomes **Yes** (AF), optional (user can deny notifications), when push notifications ship: Firebase Cloud Messaging registration token in `device_tokens`. Deleted on sign-out and account deletion. No advertising ID, Android ID, IMEI or similar is collected. |

## Changes that require updating this form

| Change | Update |
|---|---|
| Account deletion ships | Answer *Yes* to the deletion question, add the web URL. |
| Push notifications (FCM) ship | Device or other IDs: Yes. Privacy policy section 2.5. |
| Crash reporting or analytics SDK added | App info and performance; possibly Shared if the vendor uses the data for its own purposes. |
| Play Billing ships | Financial info > Purchase history. |
| External recipients (Phase 2) | Name and email of non-users entered by users; review Shared. |
| Any new permission (location, contacts, microphone) | The corresponding data type. |
| A new SDK of any kind | Check what it collects (its own Data safety guidance) before release. |
